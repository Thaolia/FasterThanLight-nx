// Platform natives for the Clearwing-transpiled engine: window / GL context, input polling,
// logging and data paths. Function names follow Clearwing's mangling convention for
// com.pocketwormhole.nx.SwitchNative (see SwitchNative.java).
//
// Switch: EGL surface over the default nwindow with a desktop OpenGL core context (mesa/nouveau),
// input through libnx hid/pad. Desktop: SDL2 window, mouse emulates one finger, keyboard emulates
// pad buttons. Both load GL entry points with glad (gladLoadGL).

#include "Clearwing.h"

#include <glad/glad.h>

#include <AL/al.h>
#include <AL/alc.h>
#include <atomic>
#include <chrono>
#include <cstdarg>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <sys/stat.h>
#include <algorithm>
#include <mutex>
#include <string>

#ifdef __SWITCH__
#include <switch.h>
#include <malloc.h>
#include <sys/iosupport.h>
#include <unistd.h>
#include <EGL/egl.h>
#include <EGL/eglext.h>
#else
#include <SDL2/SDL.h>
#include <cstdlib>
#include <vector>
#endif

// Patched into Clearwing.cpp by switch/build.gradle.kts (GC statistics and phase).
extern std::atomic<int64_t> wormholeGcCount;
extern std::atomic<int> wormholeGcPhase;
extern std::atomic<int64_t> wormholeGcWaitNanos;
extern std::atomic<int64_t> wormholeGcSplitNanos[7];

namespace {

constexpr int MAX_TOUCHES = 16;

int gWidth = 1280;
int gHeight = 720;
FILE *gLog = nullptr;
int gTouchCount = 0;
int gTouches[MAX_TOUCHES * 3];
uint64_t gButtonsDown = 0;
uint64_t gButtonsHeld = 0;

const char *dataRootPath() {
#ifdef __SWITCH__
    return "sdmc:/switch/wormhole";
#else
    return "sdmc/switch/wormhole";
#endif
}

void logLine(const char *msg) {
    fputs(msg, stdout);
    fputc('\n', stdout);
    fflush(stdout);
    if (gLog) {
        fputs(msg, gLog);
        fputc('\n', gLog);
        fflush(gLog);
    }
}

void logf(const char *fmt, ...) {
    char buf[1024];
    va_list args;
    va_start(args, fmt);
    vsnprintf(buf, sizeof(buf), fmt, args);
    va_end(args);
    logLine(buf);
}

// The process's memory in MiB: what malloc has handed out, and the heap libnx reserved for it
// (libnx maps all of the application's memory as the heap at start-up, so the system's "used
// memory" figure is always the total). -1 when unknown (desktop).
void processMemoryMiB(int64_t &used, int64_t &total) {
    used = -1;
    total = -1;
#ifdef __SWITCH__
    used = (int64_t) (mallinfo().uordblks / (1024 * 1024));
    u64 value = 0;
    if (R_SUCCEEDED(svcGetInfo(&value, InfoType_UsedMemorySize, CUR_PROCESS_HANDLE, 0))) {
        total = (int64_t) (value / (1024 * 1024));
    }
#endif
}

// Closes OpenAL (context, then device) so the audio backend's thread stops before the process
// exits: closing the device closes openal-soft's SDL audio device and joins its thread.
void shutdownAudio() {
    ALCcontext *context = alcGetCurrentContext();
    if (context) {
        ALCdevice *device = alcGetContextsDevice(context);
        alcMakeContextCurrent(nullptr);
        alcDestroyContext(context);
        if (device) {
            alcCloseDevice(device);
        }
    }
}

// The split of each collection of 300 ms or more (runGC's own timestamps, patched in).
void logLongCollections() {
    static int64_t lastCount = 0;
    int64_t count = wormholeGcCount;
    if (count == lastCount) {
        return;
    }
    lastCount = count;
    int64_t ms[7], total = 0;
    for (int i = 0; i < 7; i++) {
        ms[i] = wormholeGcSplitNanos[i] / 1000000;
        total += ms[i];
    }
    if (total >= 300) {
        logf("[INFO] gc: %lld ms = wait %lld, roots %lld, classes %lld, statics %lld, stacks %lld, deep chains %lld, collect %lld",
             (long long) total, (long long) ms[0], (long long) ms[1], (long long) ms[2], (long long) ms[3],
             (long long) ms[4], (long long) ms[5], (long long) ms[6]);
    }
}

void openLog() {
#ifdef __SWITCH__
    mkdir("sdmc:/switch", 0777);
#else
    mkdir("sdmc", 0777);
    mkdir("sdmc/switch", 0777);
#endif
    mkdir(dataRootPath(), 0777);
    char path[256];
    snprintf(path, sizeof(path), "%s/log.txt", dataRootPath());
    gLog = fopen(path, "w");
}

#ifdef __SWITCH__

EGLDisplay gDisplay = EGL_NO_DISPLAY;
EGLContext gContext = EGL_NO_CONTEXT;
EGLSurface gSurface = EGL_NO_SURFACE;
PadState gPad;

bool initGraphics() {
    gDisplay = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if (gDisplay == EGL_NO_DISPLAY) {
        logf("eglGetDisplay failed: 0x%x", eglGetError());
        return false;
    }
    if (!eglInitialize(gDisplay, nullptr, nullptr)) {
        logf("eglInitialize failed: 0x%x", eglGetError());
        return false;
    }
    if (eglBindAPI(EGL_OPENGL_API) == EGL_FALSE) {
        logf("eglBindAPI(EGL_OPENGL_API) failed: 0x%x", eglGetError());
        return false;
    }
    const EGLint configAttrs[] = {
        EGL_RENDERABLE_TYPE, EGL_OPENGL_BIT,
        EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
        EGL_DEPTH_SIZE, 24, EGL_STENCIL_SIZE, 8,
        EGL_NONE
    };
    EGLConfig config;
    EGLint numConfigs = 0;
    eglChooseConfig(gDisplay, configAttrs, &config, 1, &numConfigs);
    if (numConfigs == 0) {
        logf("eglChooseConfig found no config: 0x%x", eglGetError());
        return false;
    }
    gSurface = eglCreateWindowSurface(gDisplay, config, nwindowGetDefault(), nullptr);
    if (gSurface == EGL_NO_SURFACE) {
        logf("eglCreateWindowSurface failed: 0x%x", eglGetError());
        return false;
    }
    // The engine renders with GL 3.0 core semantics and GLSL 330; ask for the newest core
    // profile mesa/nouveau offers on the Tegra X1 and fall back to 3.3.
    const int versions[][2] = {{4, 3}, {3, 3}};
    for (const auto &v : versions) {
        const EGLint contextAttrs[] = {
            EGL_CONTEXT_OPENGL_PROFILE_MASK_KHR, EGL_CONTEXT_OPENGL_CORE_PROFILE_BIT_KHR,
            EGL_CONTEXT_MAJOR_VERSION_KHR, v[0],
            EGL_CONTEXT_MINOR_VERSION_KHR, v[1],
            EGL_NONE
        };
        gContext = eglCreateContext(gDisplay, config, EGL_NO_CONTEXT, contextAttrs);
        if (gContext != EGL_NO_CONTEXT) {
            logf("EGL context created for GL %d.%d core", v[0], v[1]);
            break;
        }
        logf("eglCreateContext %d.%d failed: 0x%x", v[0], v[1], eglGetError());
    }
    if (gContext == EGL_NO_CONTEXT) {
        return false;
    }
    eglMakeCurrent(gDisplay, gSurface, gSurface, gContext);
    if (!gladLoadGL()) {
        logLine("gladLoadGL failed");
        return false;
    }
    return true;
}

void shutdownGraphics() {
    if (gDisplay != EGL_NO_DISPLAY) {
        eglMakeCurrent(gDisplay, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        if (gContext != EGL_NO_CONTEXT) {
            eglDestroyContext(gDisplay, gContext);
        }
        if (gSurface != EGL_NO_SURFACE) {
            eglDestroySurface(gDisplay, gSurface);
        }
        eglTerminate(gDisplay);
    }
    gDisplay = EGL_NO_DISPLAY;
    gContext = EGL_NO_CONTEXT;
    gSurface = EGL_NO_SURFACE;
}

void initInput() {
    padConfigureInput(1, HidNpadStyleSet_NpadStandard);
    padInitializeDefault(&gPad);
    hidInitializeTouchScreen();
}

// Controller diagnostics in log.txt (rare events only): which controllers libnx reports and their
// changes, fingers resting on the screen (a held touch keeps the engine's left button down and
// hides the pad cursor), and pad presses made while a finger is down.
static void logPadChanges() {
    static u32 lastStyles = ~0u, lastAttrs = ~0u, lastActive = ~0u;
    static int lastHandheld = -1;
    u32 styles = padGetStyleSet(&gPad);
    u32 attrs = padGetAttributes(&gPad);
    u32 active = gPad.active_id_mask;
    int handheld = padIsHandheld(&gPad) ? 1 : 0;
    if (styles == lastStyles && attrs == lastAttrs && active == lastActive && handheld == lastHandheld) {
        return;
    }
    lastStyles = styles;
    lastAttrs = attrs;
    lastActive = active;
    lastHandheld = handheld;
    char line[160];
    snprintf(line, sizeof line, "[INFO] pad: connected=%d handheld=%d styles=0x%x attributes=0x%x active ids=0x%x",
             padIsConnected(&gPad) ? 1 : 0, handheld, (unsigned) styles, (unsigned) attrs, (unsigned) active);
    logLine(line);
}

static void logTouchAndPad() {
    static uint64_t touchSince = 0;
    static bool reported = false;
    uint64_t now = armTicksToNs(armGetSystemTick());
    char line[160];
    if (gTouchCount > 0) {
        if (touchSince == 0) {
            touchSince = now;
        } else if (!reported && now - touchSince > 3000000000ull) {
            reported = true;
            snprintf(line, sizeof line, "[INFO] touch: %d finger(s) held on the screen for 3 s, first at %d,%d",
                     gTouchCount, gTouches[1], gTouches[2]);
            logLine(line);
        }
        if (gButtonsDown) {
            snprintf(line, sizeof line, "[INFO] pad: buttons 0x%llx pressed while %d finger(s) touch the screen",
                     (unsigned long long) gButtonsDown, gTouchCount);
            logLine(line);
        }
    } else if (touchSince != 0) {
        if (reported) {
            snprintf(line, sizeof line, "[INFO] touch: released after %llu s",
                     (unsigned long long) ((now - touchSince) / 1000000000ull));
            logLine(line);
        }
        touchSince = 0;
        reported = false;
    }
}

void pollInput() {
    padUpdate(&gPad);
    gButtonsDown = padGetButtonsDown(&gPad);
    gButtonsHeld = padGetButtons(&gPad);
    logPadChanges();

    HidTouchScreenState state = {};
    gTouchCount = 0;
    if (hidGetTouchScreenStates(&state, 1) > 0) {
        int count = state.count > MAX_TOUCHES ? MAX_TOUCHES : (int) state.count;
        for (int i = 0; i < count; i++) {
            gTouches[i * 3] = (int) state.touches[i].finger_id;
            gTouches[i * 3 + 1] = (int) state.touches[i].x;
            gTouches[i * 3 + 2] = (int) state.touches[i].y;
        }
        gTouchCount = count;
    }
    logTouchAndPad();
}

// The applet loop has to keep running while the game thread is stuck in one long step: with big
// mods, a 3.3 s collection during the hangar load (no file read, so no serviceSystem call) made
// the console disconnect the attached Joy-Cons and show its airplane-mode dialog. The game thread
// runs the loop every frame and between files of a load; a watchdog thread runs it whenever the
// game thread has not for 250 ms. A mutex keeps the two from running it at the same time.
static Mutex gAppletLock;
static std::atomic<uint64_t> gLastAppletTick{0};
static std::atomic<bool> gExitDuringLoad{false};
static std::atomic<bool> gWatchdogStop{false};
static std::atomic<int> gWatchdogServices{0};
static Thread gWatchdog;
static bool gWatchdogStarted = false;

// Once one call has seen the exit request, none may run again: the application is then in the
// background, and appletMainLoop() would wait forever for a focus that never comes, so the game
// never reached its shutdown and the system killed the process (controllers left disconnected).
static void runAppletLoop() {
    mutexLock(&gAppletLock);
    if (!gExitDuringLoad && !appletMainLoop()) {
        gExitDuringLoad = true;
    }
    gLastAppletTick = armGetSystemTick();
    mutexUnlock(&gAppletLock);
}

// Controller timeline (diagnostics): the watchdog samples the attached / player-1 controller
// every 100 ms from the HID shared memory and records each connect / disconnect with what the
// game was doing at that moment. The game thread logs the events after its next frame.
static std::atomic<int> gLoadPhase{0};
static std::atomic<uint64_t> gFrameStartTick{0};
static uint64_t gStartTick = 0;

// kind 0: controller (value 1 connected, 0 not); kind 1: applet focus (AppletFocusState).
struct HidEvent {
    int kind;
    int value;
    uint64_t tick;
    uint64_t frameTick;
    int gcPhase;
    int loadPhase;
    int64_t usedMiB;
    int64_t totalMiB;
};
static HidEvent gHidEvents[16];
static std::atomic<uint32_t> gHidEventsWritten{0};

static bool controllerConnected() {
    return hidGetNpadStyleSet(HidNpadIdType_Handheld) != 0 || hidGetNpadStyleSet(HidNpadIdType_No1) != 0;
}

static void recordEvent(int kind, int value) {
    uint32_t n = gHidEventsWritten.load(std::memory_order_relaxed);
    HidEvent &e = gHidEvents[n % 16];
    e.kind = kind;
    e.value = value;
    e.tick = armGetSystemTick();
    e.frameTick = gFrameStartTick;
    e.gcPhase = wormholeGcPhase;
    e.loadPhase = gLoadPhase;
    processMemoryMiB(e.usedMiB, e.totalMiB);
    gHidEventsWritten.store(n + 1, std::memory_order_release);
}

// The controller and the applet focus, in the order they change: does the system's controller
// dialog take the focus before the controllers drop, or after? The focus is libnx's copy, updated
// whenever an appletMainLoop() call processes a focus message.
static void sampleController() {
    static int lastConnected = -1, lastFocus = -1;
    int connected = controllerConnected() ? 1 : 0;
    if (connected != lastConnected) {
        if (lastConnected != -1) {
            recordEvent(0, connected);
        }
        lastConnected = connected;
    }
    int focus = (int) appletGetFocusState();
    if (focus != lastFocus) {
        if (lastFocus != -1) {
            recordEvent(1, focus);
        }
        lastFocus = focus;
    }
}

static void logHidEvents() {
    static const char *gcNames[] = {"no collection", "collection waiting for the other threads", "collection marking/sweeping"};
    static const char *loadNames[] = {"no load step", "image decode", "image upload", "XML parse", "music start"};
    static uint32_t logged = 0;
    uint32_t written = gHidEventsWritten.load(std::memory_order_acquire);
    for (; logged < written; logged++) {
        const HidEvent &e = gHidEvents[logged % 16];
        int gc = e.gcPhase >= 0 && e.gcPhase <= 2 ? e.gcPhase : 0;
        int load = e.loadPhase >= 0 && e.loadPhase <= 4 ? e.loadPhase : 0;
        const char *what;
        if (e.kind == 0) {
            what = e.value ? "hid: controller reconnected" : "hid: controller DISCONNECTED";
        } else {
            what = e.value == AppletFocusState_InFocus ? "applet: focus regained"
                 : e.value == AppletFocusState_OutOfFocus ? "applet: FOCUS LOST (a system dialog or library applet is open)"
                 : "applet: FOCUS LOST (HOME menu or sleep)";
        }
        logf("[INFO] %s at t=%.2f s, %.2f s into the frame, during %s, %s, memory %lld / %lld MiB",
             what, armTicksToNs(e.tick - gStartTick) / 1e9, armTicksToNs(e.tick - e.frameTick) / 1e9,
             gcNames[gc], loadNames[load], (long long) e.usedMiB, (long long) e.totalMiB);
    }
}

// Slow-frame profile: while a frame runs past 200 ms, the watchdog samples the game thread's Java
// stack every 100 ms (Clearwing keeps each frame's static FrameInfo, whose `method` is the qualified
// name) and counts the samples per top-three-frames signature. After a frame of 1 s or more the
// game thread logs the ranking, with the six top frames of each signature's first sample.
static Context *gGameCtx = nullptr;
static Mutex gProfileLock;
struct ProfileEntry {
    const char *frames[6]; // method names (string literals in the program image), innermost first
    int count;
};
static ProfileEntry gProfile[24];
static int gProfileEntries = 0;
static int gProfileSamples = 0;

// Clearwing's generated code keeps every FrameInfo on the native stack (a local of each method);
// only its method name is a string literal. The other thread's top frames can return while we
// read them, so: read a FrameInfo only where the memory is mapped and readable, and keep its
// method name only if it points into the program image (the literal). Dereferencing the
// FrameInfo pointers later, as the first version did, crashed (null access on Ryujinx).
static const char kUnknownFrame[] = "?";
static uint64_t gImageStart = 0, gImageEnd = 0;

static void findProgramImage() {
    const void *probes[] = {(const void *) &findProgramImage, (const void *) "probe", (const void *) kUnknownFrame,
                            (const void *) &gImageStart};
    uint64_t start = UINT64_MAX, end = 0;
    for (const void *probe : probes) {
        MemoryInfo info;
        u32 page;
        if (R_SUCCEEDED(svcQueryMemory(&info, &page, (u64) probe))) {
            start = std::min<uint64_t>(start, info.addr);
            end = std::max<uint64_t>(end, info.addr + info.size);
        }
    }
    if (end > start) {
        gImageStart = start;
        gImageEnd = end;
    }
    logf("[INFO] profile: program image 0x%llx-0x%llx (%llu MiB)", (unsigned long long) gImageStart,
         (unsigned long long) gImageEnd, (unsigned long long) ((gImageEnd - gImageStart) >> 20));
}

static bool inProgramImage(const void *p) {
    uint64_t a = (uint64_t) p;
    return a >= gImageStart && a < gImageEnd;
}

static bool readable(const void *p, size_t size) {
    MemoryInfo info;
    u32 page;
    if (!p || R_FAILED(svcQueryMemory(&info, &page, (u64) p))) {
        return false;
    }
    return (info.perm & Perm_R) && (u64) p + size <= info.addr + info.size;
}

static const char *frameName(const FrameInfo *info) {
    if (!info) {
        return nullptr;
    }
    if (!readable(info, sizeof(FrameInfo))) {
        return kUnknownFrame;
    }
    const char *name = info->method;
    return inProgramImage(name) ? name : kUnknownFrame;
}

static void sampleGameStack() {
    Context *ctx = gGameCtx;
    if (!ctx || armTicksToNs(armGetSystemTick() - gFrameStartTick) < 200000000ull) {
        return;
    }
    // Racy read of the other thread's stack: FrameInfo objects are static, so a frame changing
    // under us gives at worst a mislabelled sample.
    int depth = ctx->stackDepth;
    if (depth <= 0 || depth > MAX_STACK_DEPTH) {
        return;
    }
    const char *top[6] = {};
    for (int i = 0; i < 6 && depth - 1 - i >= 0; i++) {
        top[i] = frameName(ctx->frames[depth - 1 - i].info);
    }
    mutexLock(&gProfileLock);
    gProfileSamples++;
    int found = -1;
    for (int i = 0; i < gProfileEntries; i++) {
        if (gProfile[i].frames[0] == top[0] && gProfile[i].frames[1] == top[1] && gProfile[i].frames[2] == top[2]) {
            found = i;
            break;
        }
    }
    if (found < 0 && gProfileEntries < 24) {
        found = gProfileEntries++;
        memcpy(gProfile[found].frames, top, sizeof top);
        gProfile[found].count = 0;
    }
    if (found >= 0) {
        gProfile[found].count++;
    }
    mutexUnlock(&gProfileLock);
}

static void logFrameProfile(double frameSeconds) {
    mutexLock(&gProfileLock);
    if (frameSeconds >= 1.0 && gProfileSamples > 0) {
        logf("[INFO] profile: %d samples over a %.1f s frame (100 ms apart; top frames, innermost first):",
             gProfileSamples, frameSeconds);
        for (int shown = 0; shown < 8; shown++) {
            int best = -1;
            for (int i = 0; i < gProfileEntries; i++) {
                if (gProfile[i].count > 0 && (best < 0 || gProfile[i].count > gProfile[best].count)) {
                    best = i;
                }
            }
            if (best < 0) {
                break;
            }
            char line[900];
            int len = snprintf(line, sizeof line, "[INFO] profile:   %3d x", gProfile[best].count);
            for (int f = 0; f < 6 && gProfile[best].frames[f] && len < (int) sizeof line - 2; f++) {
                len += snprintf(line + len, sizeof line - len, "%s %.120s", f ? " <" : "", gProfile[best].frames[f]);
            }
            logLine(line);
            gProfile[best].count = 0;
        }
    }
    gProfileEntries = 0;
    gProfileSamples = 0;
    mutexUnlock(&gProfileLock);
}

// The watchdog never waits for the mutex: while the game thread sits in appletMainLoop() (out of
// focus), the watchdog keeps sampling instead of queueing behind it.
// A frame that never ends (a hang) never reaches the game thread's profile line: past 10 s, and
// then every 30 s, the watchdog logs the game thread's Java stack itself.
static void reportStall() {
    static uint64_t frame = 0;
    static int nextSeconds = 10;
    Context *ctx = gGameCtx;
    uint64_t frameTick = gFrameStartTick;
    if (frameTick != frame) {
        frame = frameTick;
        nextSeconds = 10;
    }
    uint64_t seconds = armTicksToNs(armGetSystemTick() - frameTick) / 1000000000ull;
    if (!ctx || seconds < (uint64_t) nextSeconds) {
        return;
    }
    nextSeconds = (int) seconds + 30;
    char line[900];
    int len = snprintf(line, sizeof line, "[WARN] stall: frame running for %llu s, game thread at:",
                       (unsigned long long) seconds);
    int depth = ctx->stackDepth;
    for (int i = 0; i < 10 && depth - 1 - i >= 0 && depth <= MAX_STACK_DEPTH && len < (int) sizeof line - 2; i++) {
        const char *name = frameName(ctx->frames[depth - 1 - i].info);
        len += snprintf(line + len, sizeof line - len, "%s %.90s", i ? " <" : "", name ? name : "?");
    }
    logLine(line);
}

static void watchdogMain(void *) {
    while (!gWatchdogStop && !gExitDuringLoad) {
        svcSleepThread(100000000ll);
        sampleController();
        sampleGameStack();
        reportStall();
        if (armTicksToNs(armGetSystemTick() - gLastAppletTick) < 250000000ull) {
            continue;
        }
        if (!mutexTryLock(&gAppletLock)) {
            continue;
        }
        if (!gExitDuringLoad && !appletMainLoop()) {
            gExitDuringLoad = true;
        }
        gLastAppletTick = armGetSystemTick();
        mutexUnlock(&gAppletLock);
        gWatchdogServices++;
    }
}

void setLoadPhase(int phase) {
    gLoadPhase = phase;
}

static bool gPsmReady = false;

void initBattery() {
    Result rc = psmInitialize();
    gPsmReady = R_SUCCEEDED(rc);
    if (!gPsmReady) {
        logf("[WARN] psm unavailable (0x%x): no battery level in the status overlay", rc);
    }
}

void exitBattery() {
    if (gPsmReady) {
        psmExit();
        gPsmReady = false;
    }
}

int batteryPercent() {
    u32 percent = 0;
    if (!gPsmReady || R_FAILED(psmGetBatteryChargePercentage(&percent))) {
        return -1;
    }
    return (int) percent;
}

bool batteryCharging() {
    PsmChargerType type = PsmChargerType_Unconnected;
    return gPsmReady && R_SUCCEEDED(psmGetChargerType(&type)) && type != PsmChargerType_Unconnected;
}

bool showStatusOverlay() {
    return true;
}

// Crash and exit diagnostics in log.txt. libnx calls __libnx_exception_handler on the faulting
// thread (on this stack) for a crash, then svcBreak, so Atmosphere still writes its crash report.
// The exit markers show how far the process got after "Shutdown complete": the atexit handler
// runs after every handler registered later (newlib then closes all FILEs, gLog included), and
// userAppExit (below) right before libnx closes its own services, with the SD card still mounted.
extern "C" {
alignas(16) u8 __nx_exception_stack[0x8000];
u64 __nx_exception_stack_size = sizeof(__nx_exception_stack);

static const char *exceptionName(u32 desc) {
    switch (desc) {
        case ThreadExceptionDesc_InstructionAbort: return "instruction abort";
        case ThreadExceptionDesc_MisalignedPC: return "misaligned PC";
        case ThreadExceptionDesc_MisalignedSP: return "misaligned SP";
        case ThreadExceptionDesc_SError: return "SError";
        case ThreadExceptionDesc_BadSVC: return "bad SVC";
        case ThreadExceptionDesc_Trap: return "trap";
        case ThreadExceptionDesc_Other: return "data abort or other";
        default: return "unknown";
    }
}

void __libnx_exception_handler(ThreadExceptionDump *ctx) {
    u64 pc = ctx->pc.x, lr = ctx->lr.x;
    logf("[ERROR] crash: %s (0x%x) at pc=0x%lx (image+0x%lx), lr=0x%lx (image+0x%lx), fault address 0x%lx, "
         "sp=0x%lx, esr=0x%x, thread 0x%x", exceptionName(ctx->error_desc), ctx->error_desc,
         pc, pc - gImageStart, lr, lr - gImageStart, ctx->far.x, ctx->sp.x, ctx->esr,
         (unsigned) threadGetCurHandle());
    // Native return addresses from the frame-pointer chain (ELF offsets: addr2line -e WormholeNX.elf).
    char line[512];
    int len = snprintf(line, sizeof line, "[ERROR] crash: native stack:");
    u64 fp = ctx->fp.x;
    for (int i = 0; i < 16 && fp && readable((const void *) fp, 16) && len < (int) sizeof line - 24; i++) {
        u64 ret = ((const u64 *) fp)[1];
        len += snprintf(line + len, sizeof line - len, " image+0x%lx", ret - gImageStart);
        u64 next = ((const u64 *) fp)[0];
        if (next <= fp) {
            break;
        }
        fp = next;
    }
    logLine(line);
    // The Java frames of this thread, when it is a Clearwing thread (innermost first).
    Context *java = getThreadContext();
    if (java) {
        len = snprintf(line, sizeof line, "[ERROR] crash: java stack:");
        int depth = java->stackDepth;
        for (int i = 0; i < 6 && depth - 1 - i >= 0 && len < (int) sizeof line - 2; i++) {
            const char *name = frameName(java->frames[depth - 1 - i].info);
            len += snprintf(line + len, sizeof line - len, "%s %.100s", i ? " <" : "", name ? name : "?");
        }
        logLine(line);
    }
}
}

static void logProcessExit() {
    logLine("[INFO] exit: process exit handlers running");
}

static void readQuitAfter();

void startAppletWatchdog() {
    atexit(logProcessExit);
    findProgramImage();
    gStartTick = armGetSystemTick();
    gFrameStartTick = gStartTick;
    gLastAppletTick = gStartTick;
    readQuitAfter();
    // Core 1, just above the game thread's priority: it sleeps nearly all the time.
    Result rc = threadCreate(&gWatchdog, watchdogMain, nullptr, nullptr, 0x4000, 0x2B, 1);
    if (R_SUCCEEDED(rc)) {
        rc = threadStart(&gWatchdog);
        if (R_SUCCEEDED(rc)) {
            gWatchdogStarted = true;
            return;
        }
        threadClose(&gWatchdog);
    }
    logf("[ERROR] applet watchdog not started (0x%x): long freezes may disconnect the controllers", rc);
}

void stopAppletWatchdog() {
    if (!gWatchdogStarted) {
        return;
    }
    gWatchdogStop = true;
    threadWaitForExit(&gWatchdog);
    threadClose(&gWatchdog);
    gWatchdogStarted = false;
}

// Logged by the game thread after a freeze the watchdog covered; the many 250-400 ms frames of a
// heavily modded game (one or two answers each) are only counted.
static void logWatchdogServices() {
    static int logged = 0;
    int count = gWatchdogServices;
    if (count - logged >= 3) {
        logf("[INFO] applet: the watchdog answered the system %d time(s) during a freeze (%d in total)",
             count - logged, count);
    }
    logged = count;
}

// Exit test (Ryujinx cannot click QUIT): sdmc:/switch/wormhole/quit-after.txt holding a number of
// seconds makes the main loop end that long after start-up, through the normal shutdown path.
static uint64_t gQuitAfterTicks = 0;

static void readQuitAfter() {
    FILE *f = fopen("sdmc:/switch/wormhole/quit-after.txt", "r");
    if (!f) {
        return;
    }
    int seconds = 0;
    if (fscanf(f, "%d", &seconds) == 1 && seconds > 0) {
        gQuitAfterTicks = gStartTick + armNsToTicks((uint64_t) seconds * 1000000000ull);
        logf("[INFO] test: quit-after.txt found, leaving the game after %d s", seconds);
    }
    fclose(f);
}

bool presentAndContinue() {
    eglSwapBuffers(gDisplay, gSurface);
    runAppletLoop();
    logWatchdogServices();
    logHidEvents();
    logLongCollections();
    uint64_t now = armGetSystemTick();
    logFrameProfile(armTicksToNs(now - gFrameStartTick) / 1e9);
    gFrameStartTick = now;
    // Sticky: a loading screen may ignore one false, so every later frame returns false too.
    if (gQuitAfterTicks && now >= gQuitAfterTicks) {
        static bool logged = false;
        if (!logged) {
            logLine("[INFO] test: quit-after time reached, leaving the main loop");
            logged = true;
        }
        return false;
    }
    return !gExitDuringLoad;
}

// Between the files of a long load (PlatformSpecific.loadingTick, throttled to 100 ms).
void serviceSystem() {
    runAppletLoop();
}

void presentOnly() {
    eglSwapBuffers(gDisplay, gSurface);
}

#else // desktop (SDL2)

SDL_Window *gWindow = nullptr;
SDL_GLContext gGlContext = nullptr;
bool gMouseDown = false;
int gMouseX = 0;
int gMouseY = 0;

// libnx HidNpadButton bit positions, so the Java side sees the same masks on both platforms.
uint64_t keyToButton(SDL_Keycode key) {
    switch (key) {
        case SDLK_RETURN: return 1ull << 0;   // A
        case SDLK_BACKSPACE: return 1ull << 1; // B
        case SDLK_SPACE: return 1ull << 2;    // X
        case SDLK_TAB: return 1ull << 3;      // Y
        case SDLK_ESCAPE: return 1ull << 10;  // Plus
        case SDLK_MINUS: return 1ull << 11;   // Minus
        case SDLK_LEFT: return 1ull << 12;
        case SDLK_UP: return 1ull << 13;
        case SDLK_RIGHT: return 1ull << 14;
        case SDLK_DOWN: return 1ull << 15;
        default: return 0;
    }
}

bool initGraphics() {
    if (SDL_Init(SDL_INIT_VIDEO | SDL_INIT_GAMECONTROLLER) != 0) {
        logf("SDL_Init failed: %s", SDL_GetError());
        return false;
    }
    SDL_GL_SetAttribute(SDL_GL_CONTEXT_PROFILE_MASK, SDL_GL_CONTEXT_PROFILE_CORE);
    SDL_GL_SetAttribute(SDL_GL_DEPTH_SIZE, 24);
    SDL_GL_SetAttribute(SDL_GL_STENCIL_SIZE, 8);
    SDL_GL_SetAttribute(SDL_GL_DOUBLEBUFFER, 1);
    const int versions[][2] = {{4, 3}, {3, 3}};
    for (const auto &v : versions) {
        SDL_GL_SetAttribute(SDL_GL_CONTEXT_MAJOR_VERSION, v[0]);
        SDL_GL_SetAttribute(SDL_GL_CONTEXT_MINOR_VERSION, v[1]);
        gWindow = SDL_CreateWindow("FasterThanLight NX", SDL_WINDOWPOS_CENTERED, SDL_WINDOWPOS_CENTERED,
                                   gWidth, gHeight, SDL_WINDOW_OPENGL);
        if (!gWindow) {
            logf("SDL_CreateWindow failed: %s", SDL_GetError());
            return false;
        }
        gGlContext = SDL_GL_CreateContext(gWindow);
        if (gGlContext) {
            logf("SDL GL context created for GL %d.%d core", v[0], v[1]);
            break;
        }
        logf("SDL_GL_CreateContext %d.%d failed: %s", v[0], v[1], SDL_GetError());
        SDL_DestroyWindow(gWindow);
        gWindow = nullptr;
    }
    if (!gGlContext) {
        return false;
    }
    SDL_GL_SetSwapInterval(1);
    if (!gladLoadGLLoader((GLADloadproc) SDL_GL_GetProcAddress)) {
        logLine("gladLoadGLLoader failed");
        return false;
    }
    return true;
}

static long gFrame = 0;
static Uint32 gFirstFrameTicks = 0;

void shutdownGraphics() {
    if (gFrame > 1) {
        double seconds = (SDL_GetTicks() - gFirstFrameTicks) / 1000.0;
        printf("desktop: %ld frames in %.1f s (%.1f fps)\n", gFrame, seconds, gFrame / seconds);
    }
    if (gGlContext) {
        SDL_GL_DeleteContext(gGlContext);
    }
    if (gWindow) {
        SDL_DestroyWindow(gWindow);
    }
    gGlContext = nullptr;
    gWindow = nullptr;
    SDL_Quit();
}

void initInput() {
}

bool gQuitRequested = false;
static uint64_t gScriptButtonsHeld = 0;
extern uint64_t gScriptButtons;
static float gScriptStickX = 0.0f;
static float gScriptStickY = 0.0f;

void pollInput() {
    gButtonsDown = 0;
    gButtonsHeld &= ~gScriptButtonsHeld;
    gScriptButtonsHeld = 0;
    SDL_Event event;
    while (SDL_PollEvent(&event)) {
        switch (event.type) {
            case SDL_QUIT:
                gQuitRequested = true;
                break;
            case SDL_KEYDOWN:
                if (!event.key.repeat) {
                    uint64_t b = keyToButton(event.key.keysym.sym);
                    gButtonsDown |= b;
                    gButtonsHeld |= b;
                }
                break;
            case SDL_KEYUP:
                gButtonsHeld &= ~keyToButton(event.key.keysym.sym);
                break;
            case SDL_MOUSEBUTTONDOWN:
                if (event.button.button == SDL_BUTTON_LEFT) {
                    gMouseDown = true;
                    gMouseX = event.button.x;
                    gMouseY = event.button.y;
                }
                break;
            case SDL_MOUSEBUTTONUP:
                if (event.button.button == SDL_BUTTON_LEFT) {
                    gMouseDown = false;
                }
                break;
            case SDL_MOUSEMOTION:
                gMouseX = event.motion.x;
                gMouseY = event.motion.y;
                break;
            default:
                break;
        }
    }
    if (gScriptButtons) {
        gButtonsDown |= gScriptButtons;
        gButtonsHeld |= gScriptButtons;
        gScriptButtonsHeld = gScriptButtons;
        gScriptButtons = 0;
    }
    gTouchCount = 0;
    if (gMouseDown) {
        gTouches[0] = 0;
        gTouches[1] = gMouseX;
        gTouches[2] = gMouseY;
        gTouchCount = 1;
    }
}

// Headless verification aid: WORMHOLE_DUMP_DIR=<dir> receives binary PPM dumps of the back buffer.
static void dumpFrame(const char *name) {
    static const char *dir = getenv("WORMHOLE_DUMP_DIR");
    if (!dir) {
        return;
    }
    std::vector<unsigned char> pixels((size_t) gWidth * gHeight * 3);
    glPixelStorei(GL_PACK_ALIGNMENT, 1);
    glReadBuffer(GL_BACK);
    glReadPixels(0, 0, gWidth, gHeight, GL_RGB, GL_UNSIGNED_BYTE, pixels.data());
    char path[1024];
    snprintf(path, sizeof path, "%s/frame_%s.ppm", dir, name);
    FILE *f = fopen(path, "wb");
    if (!f) {
        return;
    }
    fprintf(f, "P6\n%d %d\n255\n", gWidth, gHeight);
    for (int y = gHeight - 1; y >= 0; y--) {
        fwrite(pixels.data() + (size_t) y * gWidth * 3, 1, (size_t) gWidth * 3, f);
    }
    fclose(f);
    printf("frame %ld dumped to %s\n", gFrame, path);
}

static void dumpFrameIfRequested() {
    static const long wanted[] = {10, 60, 180, 420, 900, 1800, 3600};
    for (long f : wanted) {
        if (f == gFrame) {
            char name[16];
            snprintf(name, sizeof name, "%04ld", gFrame);
            dumpFrame(name);
        }
    }
}

// Scripted input (headless verification): WORMHOLE_SCRIPT=<file>, one event per line,
// "<ms> <command> [args]" with ms counted from the first frame. Commands: down x y, up, move x y,
// click x y (down, then up 120 ms later), key <glfw code> [char|space], type <text> (one
// character per frame, letters/digits/punctuation of the US layout), button <libnx bit>,
// dump <name>, log <text>, quit. '#' starts a comment.
struct ScriptEvent {
    long at;
    std::string cmd;
    std::string args;
};
static std::vector<ScriptEvent> gScript;
static size_t gScriptNext = 0;
static std::vector<int> gScriptKeys;   // (glfw key, char) pairs waiting for the Java side
uint64_t gScriptButtons = 0;           // pad buttons pressed by the script for one frame

static int glfwKeyForChar(char c) {
    if (c >= 'a' && c <= 'z') return c - 'a' + 'A';
    if (c == '_') return '-';
    if (c == '~') return '`';
    return (unsigned char) c;
}

static void loadScript() {
    const char *path = getenv("WORMHOLE_SCRIPT");
    if (!path) {
        return;
    }
    FILE *f = fopen(path, "r");
    if (!f) {
        printf("script: cannot open %s\n", path);
        return;
    }
    char line[1024];
    while (fgets(line, sizeof line, f)) {
        char *hash = strchr(line, '#');
        if (hash) {
            *hash = 0;
        }
        long at;
        char cmd[32];
        int consumed = 0;
        if (sscanf(line, "%ld %31s %n", &at, cmd, &consumed) < 2) {
            continue;
        }
        std::string args = line + consumed;
        while (!args.empty() && (args.back() == '\n' || args.back() == '\r' || args.back() == ' ')) {
            args.pop_back();
        }
        std::string command = cmd;
        if (command == "click") {
            gScript.push_back({at, "down", args});
            gScript.push_back({at + 120, "up", ""});
        } else if (command == "type") {
            long t = at;
            for (char c : args) {
                char key[32];
                snprintf(key, sizeof key, "%d %c", glfwKeyForChar(c), c == ' ' ? '_' : c);
                if (c == ' ') {
                    snprintf(key, sizeof key, "32 space");
                }
                gScript.push_back({t, "key", key});
                t += 20;
            }
        } else {
            gScript.push_back({at, command, args});
        }
    }
    fclose(f);
    std::stable_sort(gScript.begin(), gScript.end(), [](const ScriptEvent &a, const ScriptEvent &b) { return a.at < b.at; });
    printf("script: %zu events from %s\n", gScript.size(), path);
}

static void runScript() {
    long now = (long) (SDL_GetTicks() - gFirstFrameTicks);
    while (gScriptNext < gScript.size() && gScript[gScriptNext].at <= now) {
        const ScriptEvent &ev = gScript[gScriptNext++];
        const char *a = ev.args.c_str();
        if (ev.cmd == "down") {
            sscanf(a, "%d %d", &gMouseX, &gMouseY);
            gMouseDown = true;
        } else if (ev.cmd == "up") {
            gMouseDown = false;
        } else if (ev.cmd == "move") {
            sscanf(a, "%d %d", &gMouseX, &gMouseY);
        } else if (ev.cmd == "key") {
            int key = 0;
            char ch[16] = {0};
            sscanf(a, "%d %15s", &key, ch);
            int c = ch[0] == 0 ? 0 : (strcmp(ch, "space") == 0 ? ' ' : (unsigned char) ch[0]);
            gScriptKeys.push_back(key);
            gScriptKeys.push_back(c);
        } else if (ev.cmd == "button") {
            int bit = 0;
            sscanf(a, "%d", &bit);
            gScriptButtons |= 1ull << bit;
        } else if (ev.cmd == "stick") {
            // Left stick position (-1..1, y up) held until the next stick command
            sscanf(a, "%f %f", &gScriptStickX, &gScriptStickY);
        } else if (ev.cmd == "dump") {
            dumpFrame(a);
        } else if (ev.cmd == "log") {
            printf("script @%ld: %s\n", now, a);
        } else if (ev.cmd == "quit") {
            gQuitRequested = true;
        }
        printf("script @%ld ms (frame %ld): %s %s\n", now, gFrame, ev.cmd.c_str(), a);
    }
}

bool presentAndContinue() {
    if (gFrame == 0) {
        gFirstFrameTicks = SDL_GetTicks();
        loadScript();
    }
    runScript();
    dumpFrameIfRequested();
    gFrame++;
    SDL_GL_SwapWindow(gWindow);
    logLongCollections();
    return !gQuitRequested;
}

// Nothing to answer mid-load on the desktop; the SDL events wait for the next frame.
void serviceSystem() {
}

void startAppletWatchdog() {
}

void stopAppletWatchdog() {
}

void setLoadPhase(int phase) {
}

void initBattery() {
}

void exitBattery() {
}

int batteryPercent() {
    int percent = -1;
    SDL_GetPowerInfo(nullptr, &percent);
    return percent;
}

bool batteryCharging() {
    SDL_PowerState state = SDL_GetPowerInfo(nullptr, nullptr);
    return state == SDL_POWERSTATE_CHARGING || state == SDL_POWERSTATE_CHARGED;
}

bool showStatusOverlay() {
    return getenv("WORMHOLE_STATUS_OVERLAY") != nullptr;
}

// A frame presented outside the game loop (the loading screen): no script step, no frame count.
// WORMHOLE_DUMP_LOADING=1 dumps each one as frame_loading_NNN.ppm for the headless checks.
void presentOnly() {
    static const bool dumpLoading = getenv("WORMHOLE_DUMP_LOADING") != nullptr;
    static int loadingFrames = 0;
    if (dumpLoading) {
        char name[32];
        snprintf(name, sizeof name, "loading_%03d", loadingFrames++);
        dumpFrame(name);
    }
    SDL_GL_SwapWindow(gWindow);
}

#endif

GLuint compileShader(GLenum type, const char *source) {
    GLuint shader = glCreateShader(type);
    glShaderSource(shader, 1, &source, nullptr);
    glCompileShader(shader);
    GLint ok = GL_FALSE;
    glGetShaderiv(shader, GL_COMPILE_STATUS, &ok);
    if (!ok) {
        char info[1024];
        glGetShaderInfoLog(shader, sizeof(info), nullptr, info);
        logf("shader compile failed: %s", info);
        glDeleteShader(shader);
        return 0;
    }
    return shader;
}

} // namespace

#ifdef __SWITCH__
extern "C" void userAppInit(void) {
    romfsInit();
    socketInitializeDefault();
    nxlinkStdio();
}

// newlib's exit() has closed every FILE (gLog included) before this runs: reopen the log to append.
static void appendLog(const char *msg) {
    char path[256];
    snprintf(path, sizeof(path), "%s/log.txt", dataRootPath());
    FILE *f = fopen(path, "a");
    if (f) {
        fputs(msg, f);
        fputc('\n', f);
        fclose(f);
    }
}

extern "C" void userAppExit(void) {
    gLog = nullptr;
    appendLog("[INFO] exit: closing sockets and romfs");
    socketExit();
    romfsExit();
}

// Every thread the process creates (libnx threadCreate, and pthread / std::thread / C11 thrd, which
// go through libnx's __syscall_thread_create) is recorded through the linker's --wrap
// (CMakeLists.txt): handle and entry function. At exit the ones still running are logged; a thread
// alive when the NRO returns to hbloader keeps running code that is no longer mapped.
struct TrackedThread {
    Thread *thread;
    Handle handle;
    uintptr_t entry;
    bool pthread;
};
static TrackedThread gTracked[128];
static std::atomic<int> gTrackedCount{0};
static std::mutex gTrackedLock;

static void trackThread(Thread *thread, uintptr_t entry, bool pthread) {
    std::lock_guard<std::mutex> lock(gTrackedLock);
    int count = std::min((int) gTrackedCount, 128);
    for (int i = 0; i < count; i++) {
        if (gTracked[i].handle == thread->handle) {
            gTracked[i].entry = entry;
            gTracked[i].pthread = pthread;
            return;
        }
    }
    int i = gTrackedCount++;
    if (i < 128) {
        gTracked[i] = {thread, thread->handle, entry, pthread};
    }
}

struct __pthread_t;
extern "C" Result __real_threadCreate(Thread *t, ThreadFunc entry, void *arg, void *stack, size_t size, int prio, int cpuid);
extern "C" Result __wrap_threadCreate(Thread *t, ThreadFunc entry, void *arg, void *stack, size_t size, int prio, int cpuid) {
    Result rc = __real_threadCreate(t, entry, arg, stack, size, prio, cpuid);
    if (R_SUCCEEDED(rc)) {
        trackThread(t, (uintptr_t) entry, false);
    }
    return rc;
}

// libnx's struct __pthread_t starts with its Thread (runtime/newlib.c).
extern "C" int __real___syscall_thread_create(struct __pthread_t **thread, void *(*func)(void *), void *arg, void *stack, size_t size);
extern "C" int __wrap___syscall_thread_create(struct __pthread_t **thread, void *(*func)(void *), void *arg, void *stack, size_t size) {
    int result = __real___syscall_thread_create(thread, func, arg, stack, size);
    if (result == 0 && *thread) {
        trackThread((Thread *) *thread, (uintptr_t) func, true);
    }
    return result;
}

// A thread that has exited but was never closed (joined) keeps its stack mapped as a mirror, and
// the heap pages behind it stay inaccessible: hbmenu, reloaded into that heap, then crashed on its
// first write there (nx-hbmenu + 0x23afc, 2168-0002, every exit). Clearwing's GC thread is never
// joined; close every such thread here. A thread still running is only logged.
static void closeFinishedThreads() {
    int count = std::min((int) gTrackedCount, 128);
    int alive = 0, closed = 0;
    char line[700];
    int len = 0;
    for (int i = 0; i < count; i++) {
        Result rc = svcWaitSynchronizationSingle(gTracked[i].handle, 0);
        bool exited = R_SUCCEEDED(rc);
        bool running = !exited && R_DESCRIPTION(rc) == KernelError_TimedOut;
        if (!exited && !running) {
            continue; // handle already closed: the thread was joined
        }
        if (exited) {
            // The Thread lives in the creator's memory (a pthread's struct, a static): close it only if
            // it still describes this handle.
            if (gTracked[i].thread->handle != gTracked[i].handle) {
                continue;
            }
            threadClose(gTracked[i].thread);
            closed++;
        } else {
            alive++;
        }
        if (len < (int) sizeof line - 64) {
            len += snprintf(line + len, sizeof line - len, " image+0x%lx%s %s", gTracked[i].entry - gImageStart,
                            gTracked[i].pthread ? " (pthread)" : "", exited ? "closed" : "RUNNING");
        }
    }
    char head[128];
    snprintf(head, sizeof head, "[INFO] exit: %d threads created, %d exited unjoined (closed now), %d still running:",
             (int) gTrackedCount, closed, alive);
    std::string msg = std::string(head) + (closed + alive ? line : " none");
    appendLog(msg.c_str());
}

// Files still open on the SD card when libnx unmounts it (ftl.dat and the mod zips are never
// closed by the engine): logged with their device, then the sdmc ones are closed first.
static void closeOpenSdFiles() {
    int open = 0, closed = 0;
    char line[600];
    int len = 0;
    for (int fd = 3; fd < 1024; fd++) {
        __handle *handle = __get_handle(fd);
        if (!handle) {
            continue;
        }
        const devoptab_t *device = devoptab_list[handle->device];
        const char *name = device && device->name ? device->name : "?";
        open++;
        if (len < (int) sizeof line - 24) {
            len += snprintf(line + len, sizeof line - len, " %d:%s", fd, name);
        }
        if (strcmp(name, "sdmc") == 0 && close(fd) == 0) {
            closed++;
        }
    }
    char head[128];
    snprintf(head, sizeof head, "[INFO] exit: %d file descriptors open, %d sdmc ones closed:", open, closed);
    std::string msg = std::string(head) + (open ? line : " none");
    appendLog(msg.c_str());
}

// hbloader unmaps the NRO's .text, .rodata and .data+.bss when it returns (its error 2347-0024 to
// -0026 if that fails, which closes the whole application). A region with a memory attribute set
// (locked, device shared, uncached...) cannot be unmapped: log every region of the image.
static void logImageMemory() {
    char line[600];
    int len = snprintf(line, sizeof line, "[INFO] exit: image regions (offset+size type perm attr):");
    int flagged = 0;
    uint64_t addr = gImageStart;
    while (addr < gImageEnd && len < (int) sizeof line - 48) {
        MemoryInfo info;
        u32 page;
        if (R_FAILED(svcQueryMemory(&info, &page, addr)) || info.size == 0) {
            break;
        }
        if (info.attr) {
            flagged++;
        }
        len += snprintf(line + len, sizeof line - len, " 0x%lx+0x%lx t%x p%x a%x%s", info.addr - gImageStart, info.size,
                        info.type, info.perm, info.attr, info.attr ? "!" : "");
        addr = info.addr + info.size;
    }
    appendLog(line);
    if (flagged) {
        appendLog("[INFO] exit: regions marked ! have a memory attribute (0x10 = libnx's locked RELRO, expected)");
    }
    // hbloader loads the next NRO at the start of this heap: pages still lent to the GPU, audio or
    // a service (IPC / device mapped, borrowed) are listed.
    if (!envHasHeapOverride()) {
        return;
    }
    uint64_t heapStart = (uint64_t) envGetHeapOverrideAddr();
    uint64_t heapEnd = heapStart + envGetHeapOverrideSize();
    len = snprintf(line, sizeof line, "[INFO] exit: heap 0x%lx+0x%lx, regions with an attribute:", heapStart,
                   heapEnd - heapStart);
    int regions = 0;
    flagged = 0;
    addr = heapStart;
    while (addr < heapEnd) {
        MemoryInfo info;
        u32 page;
        if (R_FAILED(svcQueryMemory(&info, &page, addr)) || info.size == 0) {
            break;
        }
        regions++;
        if (info.attr && len < (int) sizeof line - 48) {
            flagged++;
            len += snprintf(line + len, sizeof line - len, " +0x%lx+0x%lx t%x p%x a%x", info.addr - heapStart, info.size,
                            info.type, info.perm, info.attr);
        }
        addr = info.addr + info.size;
    }
    snprintf(line + len, sizeof line - len, "%s (%d regions)", flagged ? "" : " none", regions);
    appendLog(line);
}

// libnx's own __appExit (runtime/init.c, libnx 4.12), same calls in the same order, with markers
// around the default window teardown; nothing can be logged once the SD card is unmounted.
extern "C" void __nx_win_exit(void);
extern "C" void __appExit(void) {
    userAppExit();
    appendLog("[INFO] exit: closing the default window (vi)");
    __nx_win_exit();
    closeFinishedThreads();
    closeOpenSdFiles();
    // hid, time and applet do not use the SD card: close them while it can still take a marker
    // (libnx's order is fs, time, hid, applet, sm), so a failing step shows in log.txt.
    appendLog("[INFO] exit: window closed; closing hid");
    hidExit();
    appendLog("[INFO] exit: hid closed; closing time");
    timeExit();
    appendLog("[INFO] exit: time closed; closing applet");
    appletExit();
    logImageMemory();
    appendLog("[INFO] exit: applet closed; unmounting the SD card, then fs and sm");
    fsdevUnmountAll();
    fsExit();
    smExit();
}
#endif

// ---- Frame and GC statistics: one `perf:` line per period in the log ---------------------------
// The GC symbols are added to Clearwing.cpp by patchClearwingRuntime (switch/build.gradle.kts).
extern std::atomic<int64_t> wormholeGcCount, wormholeGcNanos, wormholeGcMaxNanos, wormholeGcAllocations;
extern std::atomic_int64_t allocationsSinceCollection;
extern "C" int64_t wormholeObjectCount();
// RandomAccessFile (jdk-extras) read statistics and the GL shims' draw / upload counters.
extern std::atomic<int64_t> wormholeIoReads, wormholeIoBytes, wormholeIoNanos;
extern int64_t wormholeDrawCalls, wormholeGlBufferBytes, wormholeGlNanos;
// Collected objects awaiting deletion (runtime patch): swept by the game thread, a slice per frame.
extern "C" int64_t wormholePendingCount();
extern "C" void wormholeSweepPending(int64_t budgetNanos);
extern std::atomic<int64_t> wormholeSweepEraseNanos, wormholeSweepFreeNanos, wormholeSweptObjects;
static const int64_t SWEEP_BUDGET_NANOS = 3000000;
// Per-frame split reported by the game loop (SwitchNative.perfFrameParts) and measured around the swap.
static int64_t gUpdateNanos = 0, gRenderNanos = 0, gSwapNanos = 0, gSweepNanos = 0;

static const double PERF_PERIOD_SECONDS = 5.0;

// Called once per frame; the interval between calls is the whole frame (update, render, swap).
static void recordFrame() {
    using clock = std::chrono::steady_clock;
    static clock::time_point firstFrame, lastFrame, periodStart;
    static bool started = false;
    static int frames = 0;
    static double sumMs = 0.0, maxMs = 0.0;
    static int64_t gcCount0 = 0, gcNanos0 = 0, allocs0 = 0;
    static int64_t ioReads0 = 0, ioBytes0 = 0, ioNanos0 = 0, draws0 = 0, glBytes0 = 0, glNanos0 = 0;
    static int64_t update0 = 0, render0 = 0, swap0 = 0, sweep0 = 0;
    static int64_t sweepErase0 = 0, sweepFree0 = 0, swept0 = 0;

    auto now = clock::now();
    if (!started) {
        started = true;
        firstFrame = lastFrame = periodStart = now;
        gcCount0 = wormholeGcCount;
        gcNanos0 = wormholeGcNanos;
        allocs0 = wormholeGcAllocations + allocationsSinceCollection;
        wormholeGcMaxNanos = 0; // collections before the first frame (startup) are not reported
        ioReads0 = wormholeIoReads;
        ioBytes0 = wormholeIoBytes;
        ioNanos0 = wormholeIoNanos;
        draws0 = wormholeDrawCalls;
        glBytes0 = wormholeGlBufferBytes;
        glNanos0 = wormholeGlNanos;
        update0 = gUpdateNanos;
        render0 = gRenderNanos;
        swap0 = gSwapNanos;
        sweep0 = gSweepNanos;
        sweepErase0 = wormholeSweepEraseNanos;
        sweepFree0 = wormholeSweepFreeNanos;
        swept0 = wormholeSweptObjects;
        logf("perf: startup io %lld reads %lld KB %lld ms", (long long) ioReads0, (long long) (ioBytes0 / 1024), (long long) (ioNanos0 / 1000000));
        return;
    }
    double ms = std::chrono::duration<double, std::milli>(now - lastFrame).count();
    lastFrame = now;
    frames++;
    sumMs += ms;
    if (ms > maxMs) {
        maxMs = ms;
    }
    double period = std::chrono::duration<double>(now - periodStart).count();
    if (period < PERF_PERIOD_SECONDS) {
        return;
    }
    int64_t gcCount = wormholeGcCount;
    int64_t gcNanos = wormholeGcNanos;
    int64_t allocs = wormholeGcAllocations + allocationsSinceCollection;
    int64_t gcMaxNanos = wormholeGcMaxNanos.exchange(0);
    int64_t ioReads = wormholeIoReads, ioBytes = wormholeIoBytes, ioNanos = wormholeIoNanos;
    int64_t draws = wormholeDrawCalls, glBytes = wormholeGlBufferBytes, glNanos = wormholeGlNanos;
    int64_t update = gUpdateNanos, render = gRenderNanos, swap = gSwapNanos, sweep = gSweepNanos;
    int64_t memUsed, memTotal;
    processMemoryMiB(memUsed, memTotal);
    int64_t sweepErase = wormholeSweepEraseNanos, sweepFree = wormholeSweepFreeNanos, swept = wormholeSweptObjects;
    logf("perf: t=%.0f s, %d frames in %.1f s (%.1f fps), frame avg %.1f ms max %.0f ms | update %.1f render %.1f swap %.1f sweep %.1f ms/frame (%lld swept: erase %.1f free %.1f us each) | gc %lld runs %lld ms (max %lld ms), %lld pending | heap %lld MB, %lld objects, %lld allocs | %lld draws/frame, gl %lld KB/frame in %.1f ms | io %lld reads %lld KB %lld ms | mem %lld / %lld MiB",
         std::chrono::duration<double>(now - firstFrame).count(), frames, period, frames / period, sumMs / frames, maxMs,
         (update - update0) / 1e6 / frames, (render - render0) / 1e6 / frames, (swap - swap0) / 1e6 / frames, (sweep - sweep0) / 1e6 / frames,
         (long long) (swept - swept0), swept > swept0 ? (sweepErase - sweepErase0) / 1e3 / (swept - swept0) : 0.0, swept > swept0 ? (sweepFree - sweepFree0) / 1e3 / (swept - swept0) : 0.0,
         (long long) (gcCount - gcCount0), (long long) ((gcNanos - gcNanos0) / 1000000), (long long) (gcMaxNanos / 1000000), (long long) wormholePendingCount(),
         (long long) (getHeapUsage() / (1024 * 1024)), (long long) wormholeObjectCount(), (long long) (allocs - allocs0),
         (long long) ((draws - draws0) / frames), (long long) ((glBytes - glBytes0) / 1024 / frames), (glNanos - glNanos0) / 1e6 / frames,
         (long long) (ioReads - ioReads0), (long long) ((ioBytes - ioBytes0) / 1024), (long long) ((ioNanos - ioNanos0) / 1000000),
         (long long) memUsed, (long long) memTotal);
    frames = 0;
    sumMs = 0.0;
    maxMs = 0.0;
    periodStart = now;
    gcCount0 = gcCount;
    gcNanos0 = gcNanos;
    allocs0 = allocs;
    ioReads0 = ioReads;
    ioBytes0 = ioBytes;
    ioNanos0 = ioNanos;
    draws0 = draws;
    glBytes0 = glBytes;
    glNanos0 = glNanos;
    update0 = update;
    render0 = render;
    swap0 = swap;
    sweep0 = sweep;
    sweepErase0 = sweepErase;
    sweepFree0 = sweepFree;
    swept0 = swept;
}

extern "C" {

jbool SM_com_pocketwormhole_nx_SwitchNative_init_int_int_R_boolean(jcontext ctx, jint width, jint height) {
    gWidth = width;
    gHeight = height;
    openLog();
    if (!initGraphics()) {
        return false;
    }
    initInput();
    initBattery();
#ifdef __SWITCH__
    // The game thread's Clearwing context, for the slow-frame profile; set before the watchdog
    // starts so game.init (the first "frame") is profiled too.
    gGameCtx = ctx;
#endif
    startAppletWatchdog();
    glViewport(0, 0, gWidth, gHeight);
    return true;
}

jbool SM_com_pocketwormhole_nx_SwitchNative_update_R_boolean(jcontext ctx) {
    recordFrame();
    auto sweepStart = std::chrono::steady_clock::now();
    wormholeSweepPending(SWEEP_BUDGET_NANOS);
    auto swapStart = std::chrono::steady_clock::now();
    gSweepNanos += std::chrono::duration_cast<std::chrono::nanoseconds>(swapStart - sweepStart).count();
    bool keepRunning = presentAndContinue();
    gSwapNanos += std::chrono::duration_cast<std::chrono::nanoseconds>(std::chrono::steady_clock::now() - swapStart).count();
    pollInput();
    return keepRunning;
}

void SM_com_pocketwormhole_nx_SwitchNative_present(jcontext ctx) {
    presentOnly();
}

void SM_com_pocketwormhole_nx_SwitchNative_serviceSystem(jcontext ctx) {
    serviceSystem();
}

void SM_com_pocketwormhole_nx_SwitchNative_setLoadPhase_int(jcontext ctx, jint phase) {
    setLoadPhase(phase);
}

jint SM_com_pocketwormhole_nx_SwitchNative_batteryPercent_R_int(jcontext ctx) {
    return batteryPercent();
}

jbool SM_com_pocketwormhole_nx_SwitchNative_batteryCharging_R_boolean(jcontext ctx) {
    return batteryCharging();
}

jbool SM_com_pocketwormhole_nx_SwitchNative_showStatusOverlay_R_boolean(jcontext ctx) {
    return showStatusOverlay();
}

void SM_com_pocketwormhole_nx_SwitchNative_perfFrameParts_long_long(jcontext ctx, jlong updateNanos, jlong renderNanos) {
    gUpdateNanos += updateNanos;
    gRenderNanos += renderNanos;
}

void SM_com_pocketwormhole_nx_SwitchNative_shutdown(jcontext ctx) {
    stopAppletWatchdog();
    shutdownAudio();
    exitBattery();
    shutdownGraphics();
    logLine("[INFO] Shutdown complete");
#ifndef __SWITCH__
    if (gLog) {
        fclose(gLog);
        gLog = nullptr;
    }
#endif
}

jobject SM_com_pocketwormhole_nx_SwitchNative_glVersion_R_java_lang_String(jcontext ctx) {
    const char *version = (const char *) glGetString(GL_VERSION);
    return (jobject) stringFromNative(ctx, version ? version : "unknown");
}

jint SM_com_pocketwormhole_nx_SwitchNative_testShader330_R_int(jcontext ctx) {
    const char *vertexSrc =
        "#version 330 core\n"
        "layout(location = 0) in vec2 position;\n"
        "void main() { gl_Position = vec4(position, 0.0, 1.0); }\n";
    const char *fragmentSrc =
        "#version 330 core\n"
        "out vec4 colour;\n"
        "void main() { colour = vec4(1.0, 0.5, 0.25, 1.0); }\n";
    GLuint vs = compileShader(GL_VERTEX_SHADER, vertexSrc);
    GLuint fs = compileShader(GL_FRAGMENT_SHADER, fragmentSrc);
    if (!vs || !fs) {
        return 0;
    }
    GLuint program = glCreateProgram();
    glAttachShader(program, vs);
    glAttachShader(program, fs);
    glLinkProgram(program);
    GLint ok = GL_FALSE;
    glGetProgramiv(program, GL_LINK_STATUS, &ok);
    if (!ok) {
        char info[1024];
        glGetProgramInfoLog(program, sizeof(info), nullptr, info);
        logf("program link failed: %s", info);
    }
    glDeleteShader(vs);
    glDeleteShader(fs);
    glDeleteProgram(program);
    return ok ? 1 : 0;
}

jbool SM_com_pocketwormhole_nx_SwitchNative_isAppletMode_R_boolean(jcontext ctx) {
#ifdef __SWITCH__
    AppletType type = appletGetAppletType();
    return !(type == AppletType_Application || type == AppletType_SystemApplication);
#else
    return false;
#endif
}

jobject SM_com_pocketwormhole_nx_SwitchNative_dataRoot_R_java_lang_String(jcontext ctx) {
    return (jobject) stringFromNative(ctx, dataRootPath());
}

void SM_com_pocketwormhole_nx_SwitchNative_log_java_lang_String(jcontext ctx, jobject message) {
    logLine(message ? stringToNative(ctx, (jstring) message) : "(null)");
}

void SM_com_pocketwormhole_nx_SwitchNative_clearColor_float_float_float(jcontext ctx, jfloat r, jfloat g, jfloat b) {
    glClearColor(r, g, b, 1.0f);
    glClear(GL_COLOR_BUFFER_BIT);
}

jint SM_com_pocketwormhole_nx_SwitchNative_touchCount_R_int(jcontext ctx) {
    return gTouchCount;
}

jint SM_com_pocketwormhole_nx_SwitchNative_scriptKeyCount_R_int(jcontext ctx) {
#ifdef __SWITCH__
    return 0;
#else
    return (jint) (gScriptKeys.size() / 2);
#endif
}

void SM_com_pocketwormhole_nx_SwitchNative_scriptKeyData_Array1_int(jcontext ctx, jobject out) {
#ifndef __SWITCH__
    jarray array = (jarray) out;
    int n = (int) gScriptKeys.size();
    if (n > array->length) {
        n = array->length;
    }
    memcpy(array->data, gScriptKeys.data(), (size_t) n * sizeof(jint));
    gScriptKeys.clear();
#endif
}

void SM_com_pocketwormhole_nx_SwitchNative_touchData_Array1_int(jcontext ctx, jobject out) {
    jarray array = (jarray) out;
    int n = gTouchCount * 3;
    if (n > array->length) {
        n = array->length;
    }
    memcpy(array->data, gTouches, (size_t) n * sizeof(jint));
}

jlong SM_com_pocketwormhole_nx_SwitchNative_padButtonsDown_R_long(jcontext ctx) {
    return (jlong) gButtonsDown;
}

jlong SM_com_pocketwormhole_nx_SwitchNative_padButtonsHeld_R_long(jcontext ctx) {
    return (jlong) gButtonsHeld;
}

jfloat SM_com_pocketwormhole_nx_SwitchNative_padLeftStickX_R_float(jcontext ctx) {
#ifdef __SWITCH__
    return padGetStickPos(&gPad, 0).x / 32767.0f;
#else
    return gScriptStickX;
#endif
}

jfloat SM_com_pocketwormhole_nx_SwitchNative_padLeftStickY_R_float(jcontext ctx) {
#ifdef __SWITCH__
    return padGetStickPos(&gPad, 0).y / 32767.0f;
#else
    return gScriptStickY;
#endif
}

jfloat SM_com_pocketwormhole_nx_SwitchNative_padRightStickY_R_float(jcontext ctx) {
#ifdef __SWITCH__
    return padGetStickPos(&gPad, 1).y / 32767.0f;
#else
    return 0.0f;
#endif
}

jobject SM_com_pocketwormhole_nx_SwitchNative_romfsRoot_R_java_lang_String(jcontext ctx) {
#ifdef __SWITCH__
    return (jobject) stringFromNative(ctx, "romfs:");
#else
    return (jobject) stringFromNative(ctx, "romfs");
#endif
}

} // extern "C"

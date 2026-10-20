// Platform natives for the Clearwing-transpiled engine: window / GL context, input polling,
// logging and data paths. Function names follow Clearwing's mangling convention for
// com.pocketwormhole.nx.SwitchNative (see SwitchNative.java).
//
// Switch: EGL surface over the default nwindow with a desktop OpenGL core context (mesa/nouveau),
// input through libnx hid/pad. Desktop: SDL2 window, mouse emulates one finger, keyboard emulates
// pad buttons. Both load GL entry points with glad (gladLoadGL).

#include "Clearwing.h"

#include <glad/glad.h>

#include <cstdarg>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <sys/stat.h>

#ifdef __SWITCH__
#include <switch.h>
#include <EGL/egl.h>
#include <EGL/eglext.h>
#else
#include <SDL2/SDL.h>
#include <cstdlib>
#include <vector>
#endif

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

void pollInput() {
    padUpdate(&gPad);
    gButtonsDown = padGetButtonsDown(&gPad);
    gButtonsHeld = padGetButtons(&gPad);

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
}

bool presentAndContinue() {
    eglSwapBuffers(gDisplay, gSurface);
    return appletMainLoop();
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
        gWindow = SDL_CreateWindow("Wormhole NX", SDL_WINDOWPOS_CENTERED, SDL_WINDOWPOS_CENTERED,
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

void pollInput() {
    gButtonsDown = 0;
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
    gTouchCount = 0;
    if (gMouseDown) {
        gTouches[0] = 0;
        gTouches[1] = gMouseX;
        gTouches[2] = gMouseY;
        gTouchCount = 1;
    }
}

// Headless verification aid: WORMHOLE_DUMP_DIR=<dir> writes a few frames as binary PPM files.
static void dumpFrameIfRequested() {
    static const char *dir = getenv("WORMHOLE_DUMP_DIR");
    if (!dir) {
        return;
    }
    static const long wanted[] = {10, 60, 180, 420, 900, 1800, 3600};
    bool dump = false;
    for (long f : wanted) {
        dump |= f == gFrame;
    }
    if (!dump) {
        return;
    }
    std::vector<unsigned char> pixels((size_t) gWidth * gHeight * 3);
    glPixelStorei(GL_PACK_ALIGNMENT, 1);
    glReadBuffer(GL_BACK);
    glReadPixels(0, 0, gWidth, gHeight, GL_RGB, GL_UNSIGNED_BYTE, pixels.data());
    char path[1024];
    snprintf(path, sizeof path, "%s/frame_%04ld.ppm", dir, gFrame);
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

bool presentAndContinue() {
    if (gFrame == 0) {
        gFirstFrameTicks = SDL_GetTicks();
    }
    dumpFrameIfRequested();
    gFrame++;
    SDL_GL_SwapWindow(gWindow);
    return !gQuitRequested;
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

extern "C" void userAppExit(void) {
    socketExit();
    romfsExit();
}
#endif

extern "C" {

jbool SM_com_pocketwormhole_nx_SwitchNative_init_int_int_R_boolean(jcontext ctx, jint width, jint height) {
    gWidth = width;
    gHeight = height;
    openLog();
    if (!initGraphics()) {
        return false;
    }
    initInput();
    glViewport(0, 0, gWidth, gHeight);
    return true;
}

jbool SM_com_pocketwormhole_nx_SwitchNative_update_R_boolean(jcontext ctx) {
    bool keepRunning = presentAndContinue();
    pollInput();
    return keepRunning;
}

void SM_com_pocketwormhole_nx_SwitchNative_shutdown(jcontext ctx) {
    shutdownGraphics();
    if (gLog) {
        fclose(gLog);
        gLog = nullptr;
    }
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
    return 0.0f;
#endif
}

jfloat SM_com_pocketwormhole_nx_SwitchNative_padLeftStickY_R_float(jcontext ctx) {
#ifdef __SWITCH__
    return padGetStickPos(&gPad, 0).y / 32767.0f;
#else
    return 0.0f;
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

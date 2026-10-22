package com.pocketwormhole.nx;

/**
 * Platform entry points implemented in C++ (src/main/cpp/SwitchNative.cpp) with Clearwing's
 * mangled free-function convention: SM_com_pocketwormhole_nx_SwitchNative_<method>_<param types>[_R_<return>].
 *
 * On the Switch the window is an EGL surface over nwindowGetDefault() with a desktop OpenGL core
 * context (mesa/nouveau); on the desktop build it is an SDL2 window. Both load GL through glad.
 */
public final class SwitchNative {
    private SwitchNative() {
    }

    /** Creates the window / EGL surface and a GL core context. Returns false on failure. */
    public static native boolean init(int width, int height);

    /** Polls input, swaps buffers and returns false when the OS or the user asked to exit. */
    public static native boolean update();

    /** Time spent in game.update and game.render this frame, for the `perf:` log line. */
    public static native void perfFrameParts(long updateNanos, long renderNanos);

    /**
     * Swaps the buffers without polling input or stepping the desktop script: the loading
     * screen drawn inside a frame (SwitchGameContainer.showLoadingScreen).
     */
    public static native void present();

    /**
     * Answers the OS in the middle of a long load (applet messages: focus, sleep, HOME, exit
     * requests) without presenting a frame or polling input. An exit request is remembered and
     * returned by the next update(). No-op on the desktop.
     */
    public static native void serviceSystem();

    /** The current load step (LoadStats.PHASE_*), sampled by the controller diagnostics. */
    public static native void setLoadPhase(int phase);

    /** Battery charge in percent, or -1 when unknown (desktop without a battery, psm unavailable). */
    public static native int batteryPercent();

    /** True while a charger is connected. */
    public static native boolean batteryCharging();

    /**
     * Whether to draw the battery / FPS overlay: always on the Switch; on the desktop only with
     * WORMHOLE_STATUS_OVERLAY set, so the replays' reference frames stay comparable.
     */
    public static native boolean showStatusOverlay();

    public static native void shutdown();

    public static native String glVersion();

    /** Compiles a trivial "#version 330 core" program; 1 on success, 0 otherwise (details in the log). */
    public static native int testShader330();

    /** True when launched from the album (applet mode): memory is too limited to run the game. */
    public static native boolean isAppletMode();

    /** Writable data root: "sdmc:/switch/wormhole" on the Switch, "./sdmc/switch/wormhole" on desktop. */
    public static native String dataRoot();

    public static native void log(String message);

    public static native void clearColor(float r, float g, float b);

    public static native int touchCount();

    /** Desktop scripted input (WORMHOLE_SCRIPT): queued (GLFW key, char) pairs; always 0 on the Switch. */
    public static native int scriptKeyCount();

    /** Copies the queued pairs into {@code out} (2 ints per key) and clears the queue. */
    public static native void scriptKeyData(int[] out);

    /** Fills (id, x, y) triples for touchCount() fingers; coordinates are in 1280x720 space. */
    public static native void touchData(int[] out);

    /** libnx HidNpadButton bit mask of buttons pressed this frame. */
    public static native long padButtonsDown();

    /** libnx HidNpadButton bit mask of buttons currently held. */
    public static native long padButtonsHeld();

    /** Left stick axes in -1..1 (desktop: 0). */
    public static native float padLeftStickX();

    public static native float padLeftStickY();

    /** Right stick vertical axis in -1..1, used for wheel scrolling (desktop: 0). */
    public static native float padRightStickY();

    /** "romfs:" on the Switch, "romfs" (directory next to the executable) on desktop. */
    public static native String romfsRoot();
}

package com.pocketwormhole.nx

import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter

/**
 * Phase 1 "Hello Switch": exercises the whole toolchain (Kotlin -> Clearwing -> C++ -> NRO) and the
 * platform pieces the engine needs: a GL 3.3+ core context, a GLSL 330 shader, touch and pad input,
 * sdmc file I/O and logging. Replaced by the real game launcher in later phases.
 */
object SwitchLauncher {
    private const val BUTTON_PLUS = 1L shl 10

    @JvmStatic
    fun main(args: Array<String>) {
        SwitchNative.log("Wormhole NX hello: starting")
        if (!SwitchNative.init(1280, 720)) {
            SwitchNative.log("GL init failed, exiting")
            return
        }
        SwitchNative.log("GL_VERSION=" + SwitchNative.glVersion())
        SwitchNative.log("shader330=" + SwitchNative.testShader330())
        SwitchNative.log("appletMode=" + SwitchNative.isAppletMode())

        val dir = File(SwitchNative.dataRoot())
        dir.mkdirs()
        val hello = File(dir, "hello.txt")
        // Explicit OutputStreamWriter(OutputStream, Charset): the constructor the transpiler failed to
        // resolve inside unused kotlin-stdlib code before the ProGuard shrink pass was added.
        OutputStreamWriter(FileOutputStream(hello), Charsets.UTF_8).use {
            it.write("hello from Kotlin at " + System.currentTimeMillis() + "\n")
        }
        SwitchNative.log("read back: " + hello.readText().trim())

        val touches = IntArray(16 * 3)
        var frame = 0
        while (SwitchNative.update()) {
            val t = (frame % 180) / 180f
            SwitchNative.clearColor(t, 0.2f, 1f - t)
            val fingers = SwitchNative.touchCount()
            if (fingers > 0) {
                SwitchNative.touchData(touches)
                SwitchNative.log("touch id=" + touches[0] + " x=" + touches[1] + " y=" + touches[2] + " fingers=" + fingers)
            }
            val down = SwitchNative.padButtonsDown()
            if (down != 0L) {
                SwitchNative.log("buttons down=0x" + java.lang.Long.toHexString(down))
            }
            if (down and BUTTON_PLUS != 0L) {
                break
            }
            frame++
        }
        SwitchNative.log("exiting after " + frame + " frames")
        SwitchNative.shutdown()
    }
}

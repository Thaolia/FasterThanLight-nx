package com.pocketwormhole.nx

import com.pocketwormhole.nx.xml.KXmlReaderFactory
import org.newdawn.slick.util.Log
import xyz.znix.xftl.game.MainGame
import xyz.znix.xftl.sys.PlatformSpecific
import xyz.znix.xftl.sys.XftlResources
import xyz.znix.xftl.sys.XmlParsers
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.file.Files

/**
 * Wormhole NX entry point (Clearwing main class): initialises the window / GL context, installs
 * the platform hooks, points the engine at sdmc:/switch/wormhole and runs the game loop.
 */
object SwitchLauncher {
    @JvmStatic
    fun main(args: Array<String>) {
        Log.setSink(NativeLogSink)
        Log.info("FasterThanLight NX starting")

        if (!SwitchNative.init(SwitchGameContainer.GAME_W, SwitchGameContainer.GAME_H)) {
            Log.error("Could not create the OpenGL context, exiting")
            return
        }
        Log.info("GL_VERSION=" + SwitchNative.glVersion())
        logBuild()

        if (SwitchNative.isAppletMode()) {
            // Homebrew launched from the album runs with a fraction of the memory: refuse early
            // rather than crash while loading ftl.dat. Flash the screen red for a few seconds.
            Log.error("Launched in applet mode: start FasterThanLight NX with title override (hold R while launching a game)")
            var frames = 0
            while (frames < 240 && SwitchNative.update()) {
                SwitchNative.clearColor(0.6f, 0f, 0f)
                frames++
            }
            SwitchNative.shutdown()
            return
        }

        installPlatform()

        val game = MainGame(MainGame.CommandLineArgs())
        val input = SwitchInput(ControlsConfig.loadOrCreate(SwitchPlatform.dataRoot.resolve(ControlsConfig.FILE_NAME)))
        val container = SwitchGameContainer(game, input)
        // No finally on this try: Clearwing v3.1.3 unwinds to the finally handler before the catch
        // when both cover the same range (see docs/RUNTIME_GAPS.md), so the catch would never run.
        var failure: Throwable? = null
        try {
            container.run()
        } catch (e: Throwable) {
            failure = e
        }
        if (failure != null) {
            Log.error("Fatal error, exiting", failure)
        }
        SwitchNative.shutdown()
    }

    private fun installPlatform() {
        PlatformSpecific.install(SwitchPlatform)
        XmlParsers.readerFactory = KXmlReaderFactory.INSTANCE
        org.newdawn.slick.opengl.ImageDataFactory.setProvider { NativePngImageData() }
        xyz.znix.xftl.rendering.BulkRenderer.floatWriter = NativeFloatWriter

        val romfs = SwitchNative.romfsRoot()
        XftlResources.opener = { path: String -> openResource(romfs, path) }

        Files.createDirectories(SwitchPlatform.saveGamePath)
        Files.createDirectories(SwitchPlatform.modsDirectory)

        // First run: point the engine at sdmc:/switch/wormhole/ftl.dat when the player copied it
        // there; otherwise the engine shows its "ftl.dat not found" screen and the path file
        // placeholder it writes explains where to put it.
        val pathFile = SwitchPlatform.ftlDatPathFile
        if (!Files.isRegularFile(pathFile) && Files.isRegularFile(SwitchPlatform.defaultFtlDat)) {
            Files.write(pathFile, SwitchPlatform.defaultFtlDat.toString().toByteArray(Charsets.UTF_8))
            Log.info("Using " + SwitchPlatform.defaultFtlDat)
        }
    }

    /**
     * romfs:/version.txt, written by the transpile task: which build wrote this log.txt. Read
     * with FileInputStream like the other romfs resources (java.nio's Path parsing rejects the
     * "romfs:" device prefix).
     */
    private fun logBuild() {
        val file = File(SwitchNative.romfsRoot() + "/version.txt")
        if (!file.exists()) {
            Log.warn("Build: romfs version.txt missing")
            return
        }
        val text = FileInputStream(file).use { String(it.readBytes(), Charsets.UTF_8) }
        Log.info("Build: " + text.trim())
    }

    private fun openResource(romfs: String, path: String): InputStream? {
        val file = File(romfs + "/resources/" + path.removePrefix("/"))
        return if (file.exists()) FileInputStream(file) else null
    }
}

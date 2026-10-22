package com.pocketwormhole.nx

import org.newdawn.slick.util.Log
import xyz.znix.xftl.sys.PlatformSpecific
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * Switch platform support: everything lives under sdmc:/switch/wormhole (the desktop build uses
 * ./sdmc/switch/wormhole). Save transfer uses a fixed continue.sav next to the game data, since
 * there is no file picker on the console.
 */
object SwitchPlatform : PlatformSpecific() {
    val dataRoot: Path get() = Paths.get(SwitchNative.dataRoot())

    /** Where the player is expected to copy the game data. */
    val defaultFtlDat: Path get() = dataRoot.resolve("ftl.dat")

    val transferFile: Path get() = dataRoot.resolve("continue.sav")

    override val saveGamePath: Path
        get() = dataRoot.resolve("ProjectWormhole")

    override val isTouchUi: Boolean get() = true

    override fun findRunningInstanceDat(): Path? = null

    /** Installed by SwitchGameContainer: draws and presents the loading screen. */
    var loadingScreen: (() -> Unit)? = null

    override fun showLoading() {
        loadingScreen?.invoke()
    }

    private var lastServiceNanos = 0L

    override fun loadingTick() {
        val now = System.nanoTime()
        if (now - lastServiceNanos < SERVICE_INTERVAL_NANOS) return
        lastServiceNanos = now
        SwitchNative.serviceSystem()
    }

    override fun loadPhase(phase: Int) {
        SwitchNative.setLoadPhase(phase)
    }

    /** The game loop answers the OS every frame; loads do it at most this often. */
    private const val SERVICE_INTERVAL_NANOS = 100_000_000L

    override val saveTransfer: SaveTransfer = object : SaveTransfer {
        override fun exportSave(bytes: ByteArray) {
            Files.write(transferFile, bytes)
            Log.info("Exported the run to $transferFile")
        }

        override fun importSave(onResult: (ByteArray?) -> Unit) {
            if (Files.isRegularFile(transferFile)) {
                Log.info("Importing the run from $transferFile")
                onResult(Files.readAllBytes(transferFile))
            } else {
                Log.warn("No $transferFile to import")
                onResult(null)
            }
        }
    }
}

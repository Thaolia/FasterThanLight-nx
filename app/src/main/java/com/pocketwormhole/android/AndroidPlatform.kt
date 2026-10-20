package com.pocketwormhole.android

import xyz.znix.xftl.sys.PlatformSpecific
import java.nio.file.Path
import java.nio.file.Paths

/**
 * Android platform support. All data (saves, ftl.dat, mods) lives inside the
 * app's private storage, provided by the launcher activity.
 */
object AndroidPlatform : PlatformSpecific() {
    var baseDir: Path = Paths.get(".")

    override val isTouchUi: Boolean get() = true

    /** Wired up by [MainActivity] at startup. */
    override var saveTransfer: PlatformSpecific.SaveTransfer? = null

    override val saveGamePath: Path
        get() = baseDir.resolve("ProjectWormhole")

    override fun findRunningInstanceDat(): Path? = null
}

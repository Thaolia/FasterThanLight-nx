package xyz.znix.xftl.sys

import xyz.znix.xftl.game.SaveProfile
import java.nio.file.Path

/**
 * Per-platform paths and capabilities. The launcher of each platform (Android activity, Switch
 * launcher, desktop main) installs its implementation with [install] before the game starts.
 */
abstract class PlatformSpecific {
    /**
     * The directory the user's saves should be stored in.
     */
    abstract val saveGamePath: Path

    open val saveProfilePath: Path get() = saveGamePath.resolve(SaveProfile.PROFILE_NAME)
    open val modsDirectory: Path get() = saveGamePath.resolve("mods")

    /**
     * The path to a text file, containing the path of the ftl.dat file.
     */
    open val ftlDatPathFile: Path get() = saveGamePath.resolve("ftl-path.txt")

    /**
     * The path to a directory, where the cache for modded XML files is stored.
     */
    open val xmlCacheDirectory: Path get() = saveGamePath.resolve("mod-xml-cache")

    /**
     * Look through the OS's running processes, to find FTL.
     *
     * If it's running, find the path to it's ftl.dat file.
     */
    abstract fun findRunningInstanceDat(): Path?

    /**
     * True when the game is driven by a touch screen, so the UI should
     * offer touch-friendly affordances (eg the iPad port's auto-pause +
     * room-selection mode when crew are selected).
     */
    open val isTouchUi: Boolean get() = false

    /**
     * Called right before a long synchronous load (the hangar, a run starting
     * or resuming, a beacon jump): a platform without a loading thread can
     * draw a loading screen and present it, so the player sees that instead
     * of a frozen frame (Switch port). Default: nothing.
     */
    open fun showLoading() {}

    /**
     * Called for every file a load reads or parses (see [xyz.znix.xftl.Datafile]):
     * a platform whose OS expects the app to keep answering it during a long
     * synchronous load (the Switch's applet loop) services it here, throttled.
     * Default: nothing.
     */
    open fun loadingTick() {}

    /** The current step of a load, one of the LoadStats.PHASE_ constants. Default: nothing. */
    open fun loadPhase(phase: Int) {}

    /**
     * Hooks for moving saves in and out of the game on platforms where the
     * save directory isn't directly user-accessible (Android's SAF). Null on
     * platforms that expose the save directory directly (desktop), in which
     * case UIs should hide their transfer affordances.
     */
    open val saveTransfer: SaveTransfer? get() = null

    /**
     * Transfer a vanilla-format continue.sav between the app and a
     * user-chosen location.
     */
    interface SaveTransfer {
        /** Ask the user for a destination and write [bytes] (a continue.sav). */
        fun exportSave(bytes: ByteArray)

        /** Ask the user to pick a continue.sav; [onResult] receives its
         * bytes, or null if the user cancelled. May be invoked on any
         * thread. */
        fun importSave(onResult: (ByteArray?) -> Unit)
    }

    companion object {
        /** The installed platform; a static field for the Java callers (`PlatformSpecific.INSTANCE`). */
        @JvmStatic
        lateinit var INSTANCE: PlatformSpecific

        @JvmStatic
        fun install(platform: PlatformSpecific) {
            INSTANCE = platform
        }
    }
}

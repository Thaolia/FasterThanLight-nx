package xyz.znix.xftl.sys

/**
 * What the current frame spent loading (Switch port): images decoded and
 * uploaded, XML files parsed, music streams started. The game container
 * prints them when a frame is slow and resets them after every frame, so a
 * hitch can be read from the log instead of guessed at.
 */
object LoadStats {
    @JvmField
    var images = 0

    @JvmField
    var imageNanos = 0L

    @JvmField
    var xmlFiles = 0

    @JvmField
    var xmlNanos = 0L

    @JvmField
    var musicStarts = 0

    @JvmField
    var musicNanos = 0L

    val any: Boolean get() = images != 0 || xmlFiles != 0 || musicStarts != 0

    // What a load is doing right now, for the platform's diagnostics (PlatformSpecific.loadPhase).
    const val PHASE_NONE = 0
    const val PHASE_IMAGE_DECODE = 1
    const val PHASE_IMAGE_UPLOAD = 2
    const val PHASE_XML = 3
    const val PHASE_MUSIC = 4

    @JvmStatic
    fun phase(phase: Int) {
        PlatformSpecific.INSTANCE.loadPhase(phase)
    }

    fun reset() {
        images = 0
        imageNanos = 0L
        xmlFiles = 0
        xmlNanos = 0L
        musicStarts = 0
        musicNanos = 0L
    }

    fun describe(): String {
        if (!any) return "no loads"
        val parts = ArrayList<String>(3)
        if (images != 0) parts.add("images $images in ${imageNanos / 1_000_000} ms")
        if (xmlFiles != 0) parts.add("xml $xmlFiles in ${xmlNanos / 1_000_000} ms")
        if (musicStarts != 0) parts.add("music $musicStarts in ${musicNanos / 1_000_000} ms")
        return parts.joinToString(", ")
    }
}

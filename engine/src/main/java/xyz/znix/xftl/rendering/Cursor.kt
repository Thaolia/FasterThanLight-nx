package xyz.znix.xftl.rendering

import xyz.znix.xftl.Datafile
import xyz.znix.xftl.FTLFile
import xyz.znix.xftl.sys.INativeResource
import xyz.znix.xftl.sys.ResourceContext

/**
 * Represents a mouse cursor.
 *
 * There is no OS cursor on Android (touch only) or on the Switch, so unlike
 * the desktop build this creates no GLFW cursor. A platform that draws a
 * software cursor (the Switch's controller cursor) reads [image] and
 * [overlayImage] instead: they are loaded on first use into the owning
 * [ResourceContext], which frees their textures with the rest of the game
 * content. The hotspot is the image's top-left corner, as with upstream's
 * GLFW cursor.
 */
class Cursor(
    private val context: ResourceContext,
    private val df: Datafile,
    val mainFile: FTLFile,
    private val overlayFile: FTLFile?
) : INativeResource {
    override var freed: Boolean = false
        private set

    private var loadedImage: Image? = null
    private var loadedOverlay: Image? = null

    /** The cursor's main image, loaded on first use. */
    val image: Image
        get() {
            check(!freed) { "Cursor '${mainFile.name}' has been freed" }
            return loadedImage ?: df.readImage(context, mainFile).also { loadedImage = it }
        }

    /** The image overlaid on [image] (the weapon cursors), if any; loaded on first use. */
    val overlayImage: Image?
        get() {
            val file = overlayFile ?: return null
            check(!freed) { "Cursor '${mainFile.name}' has been freed" }
            return loadedOverlay ?: df.readImage(context, file).also { loadedOverlay = it }
        }

    init {
        context.register(this)
    }

    fun setActive(glfwWindow: Long) {
        // No OS cursors on Android or the Switch
    }

    override fun free() {
        check(!freed) { "Cannot double-free cursor '${mainFile.name}'" }
        freed = true
    }
}

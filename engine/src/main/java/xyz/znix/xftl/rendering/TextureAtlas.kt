package xyz.znix.xftl.rendering

import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL12
import org.newdawn.slick.opengl.AtlasableImageData
import xyz.znix.xftl.sys.INativeResource
import xyz.znix.xftl.sys.ResourceContext
import java.nio.ByteBuffer
import kotlin.math.min

/**
 * Shelf packer for [TextureAtlas]: rows ("shelves") of cells filled left to right, a new
 * shelf opened below the last one when no existing shelf takes the cell. Pure arithmetic so
 * it can be tested without GL.
 */
class ShelfPacker(val size: Int) {
    private class Shelf(val y: Int, val height: Int) {
        var x = 0
    }

    private val shelves = ArrayList<Shelf>()
    private var nextY = 0

    /**
     * Reserves a [width] x [height] cell. Returns its top-left corner packed as
     * `(y shl 16) or x`, or -1 when nothing of that size fits any more.
     */
    fun allocate(width: Int, height: Int): Int {
        if (width > size || height > size) return -1

        var best: Shelf? = null
        for (shelf in shelves) {
            if (shelf.height >= height && shelf.x + width <= size && (best == null || shelf.height < best.height)) {
                best = shelf
            }
        }

        // A shelf much taller than the cell wastes the strip above it: open a new
        // shelf instead while there is room for one, settle for it otherwise.
        if (best != null && best.height > height + height / 2 && nextY + height <= size) {
            best = null
        }

        if (best == null) {
            if (nextY + height > size) return -1
            best = Shelf(nextY, height)
            shelves.add(best)
            nextY += height
        }

        val x = best.x
        best.x += width
        return (best.y shl 16) or x
    }
}

/**
 * One shared GL texture holding many small images, each surrounded by a one-pixel copy of
 * its own edge (Switch port). [Graphics] batches image draws per texture, so sprites packed
 * together draw in one call, and the gutter keeps linear filtering from sampling a neighbour.
 */
class TextureAtlas(context: ResourceContext, val size: Int) {
    private val glName = GL11.glGenTextures()
    val texture: Texture
    private val packer = ShelfPacker(size)

    init {
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, glName)
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE)
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE)

        // Storage only: the texels between images are never sampled.
        GL11.glTexImage2D(
            GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, size, size, 0,
            GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, null as ByteBuffer?
        )

        texture = Texture(size, size, size, size, glName)
        context.register(texture)

        // A 2x2 opaque white image (4x4 with its gutter) for the colour fills
        // of Graphics; sampled at its centre, so any filtering reads white.
        val cell = packer.allocate(4, 4)
        val x = cell and 0xFFFF
        val y = cell ushr 16
        val white = ByteBuffer.allocateDirect(4 * 4 * 4)
        for (i in 0 until 4 * 4 * 4)
            white.put(-1)
        white.position(0)
        GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, x, y, 4, 4, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, white)
        texture.solidU = x + 2f
        texture.solidV = y + 2f

        val fallback = solidTexture
        if (fallback == null || fallback.freed)
            solidTexture = texture
    }

    /**
     * Uploads [guttered] - (width + 2) x (height + 2) premultiplied RGBA - and returns
     * the image of its interior, or null when the atlas has no room left for it.
     */
    fun add(width: Int, height: Int, guttered: ByteBuffer): Image? {
        val cell = packer.allocate(width + 2, height + 2)
        if (cell < 0) return null
        val x = cell and 0xFFFF
        val y = cell ushr 16

        GL11.glBindTexture(GL11.GL_TEXTURE_2D, glName)
        GL11.glTexSubImage2D(
            GL11.GL_TEXTURE_2D, 0, x, y, width + 2, height + 2,
            GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, guttered
        )

        return Image(x + 1, y + 1, width, height, texture, 0, 0)
    }

    companion object {
        /**
         * An atlas for the colour fills of [Graphics] when its pending batch
         * has no white texel (a standalone texture, or nothing yet); the
         * first live one created. Null until an image has been loaded.
         */
        var solidTexture: Texture? = null
            private set
    }
}

/**
 * The atlases of one [ResourceContext]: images go into the first atlas with room, a new
 * one is opened when none has. Freed with the context (the textures are registered in it).
 */
class TextureAtlasSet private constructor(
    private val context: ResourceContext,
    private val size: Int
) : INativeResource {
    private val atlases = ArrayList<TextureAtlas>()

    override var freed: Boolean = false
        private set

    fun add(width: Int, height: Int, guttered: ByteBuffer): Image {
        if (width + 2 > size || height + 2 > size) {
            return standalone(width, height, guttered)
        }

        for (atlas in atlases) {
            val image = atlas.add(width, height, guttered)
            if (image != null) return image
        }

        val atlas = TextureAtlas(context, size)
        atlases.add(atlas)
        return atlas.add(width, height, guttered)
            ?: error("Image ${width}x$height does not fit an empty $size px atlas")
    }

    /**
     * The guttered buffer as its own texture, for the images too big for this GL's atlases.
     */
    private fun standalone(width: Int, height: Int, guttered: ByteBuffer): Image {
        val glName = GL11.glGenTextures()
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, glName)
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE)
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE)
        GL11.glTexImage2D(
            GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, width + 2, height + 2, 0,
            GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, guttered
        )

        val texture = Texture(width + 2, height + 2, width, height, glName)
        context.register(texture)
        return Image(1, 1, width, height, texture, 0, 0)
    }

    override fun free() {
        require(!freed)
        freed = true
        sets.remove(context)
    }

    companion object {
        private val sets = HashMap<ResourceContext, TextureAtlasSet>()

        fun forContext(context: ResourceContext): TextureAtlasSet {
            var set = sets[context]
            if (set == null) {
                val max = GL11.glGetInteger(GL11.GL_MAX_TEXTURE_SIZE)
                set = TextureAtlasSet(context, min(AtlasableImageData.ATLAS_SIZE, max))
                context.register(set)
                sets[context] = set
            }
            return set
        }
    }
}

package xyz.znix.xftl.rendering

import org.lwjgl.opengl.GL11
import xyz.znix.xftl.f
import xyz.znix.xftl.math.Matrix3f
import kotlin.math.*

/**
 * A custom graphics class, whose functions generally match that of [org.newdawn.slick.Graphics].
 *
 * See it's JavaDoc for descriptions of these methods.
 */
class Graphics {
    var lineWidth: Float = 1f

    var colour: Colour = Colour.white

    /**
     * The tooltip provider for whatever is currently moused over.
     *
     * It's a bit of a hack to put this in here, but every other option is worse.
     *
     * This isn't actually read by this class, instead whatever state (eg the
     * in-game or menu state) should read and render from it.
     */
    var tooltip: ITooltipProvider? = null

    // The stack of transforms from pushTransform/popTransform calls.
    private val transformStack = ArrayList<Matrix3f>()

    // The 'live' transform that we're currently rendering with.
    // This is NOT on transformStack until pushTransform is called.
    private var transform = Matrix3f()

    // These must be lazy-initialised, as the Graphics instance
    // is created before the OpenGL context is set.
    private val quadRenderer by lazy { BulkColourRenderer(GL11.GL_QUADS) }
    private val triangleRenderer by lazy { BulkColourRenderer(GL11.GL_TRIANGLES) }
    private val lineRenderer by lazy { BulkColourRenderer(GL11.GL_LINES) }
    private val imageRenderer by lazy { BulkImageRenderer() }

    // Image draws are batched until the texture or the filtering changes, or
    // until anything else is drawn or the GL state changes (flushImages):
    // the engine draws hundreds of images per frame and each flush is a
    // draw call, which the Switch's driver charges ~20 us for.
    private var batchTexture: Texture? = null
    private var batchFiltering: Int = 0

    // When non-zero, the renderers shouldn't be flushed if possible
    private var flushSuppression: Int = 0

    // drawCustomQuads' vertices when they ride the image batch (see fillRect).
    private val solidQuads = SolidQuadSink()

    /**
     * Makes [image]'s texture (with the current filtering) the pending
     * image batch, flushing the previous batch if it differs.
     */
    private fun beginImageBatch(image: Image) {
        beginImageBatch(image.texture, currentImageFiltering())
    }

    private fun beginImageBatch(texture: Texture, filtering: Int) {
        if (batchTexture !== texture || batchFiltering != filtering) {
            flushImages()
            batchTexture = texture
            batchFiltering = filtering
            imageRenderer.imageFiltering = filtering
        }
    }

    /**
     * The renderer to push quads of [image]'s texture into, with UVs in
     * texture pixels (text, window tiles): starts or continues the image
     * batch, so they land in draw order with everything else and share its
     * draw call.
     */
    fun imageBatch(image: Image): BulkImageRenderer {
        beginImageBatch(image)
        return imageRenderer
    }

    /**
     * A texture with an opaque white texel for colour fills: the pending
     * batch's when it has one, else the atlases' (see [TextureAtlas]), else
     * null and the fills go through the colour renderers.
     */
    private fun solidTexture(): Texture? {
        val current = batchTexture
        if (current != null && current.solidU >= 0f) return current
        val fallback = TextureAtlas.solidTexture
        return if (fallback != null && !fallback.freed) fallback else null
    }

    private fun beginSolidBatch(texture: Texture) {
        // Point-sampled white looks the same under any filtering: keep the
        // batch's own setting rather than flushing for a different one.
        if (batchTexture !== texture)
            beginImageBatch(texture, currentImageFiltering())
    }

    /**
     * Four vertices per quad, clockwise like [BulkColourRenderer] with
     * GL_QUADS, emitted as two triangles of the white texel so they share
     * the image batch.
     */
    private inner class SolidQuadSink : QuadVertexSink {
        private val xs = FloatArray(4)
        private val ys = FloatArray(4)
        private val rs = FloatArray(4)
        private val gs = FloatArray(4)
        private val bs = FloatArray(4)
        private val alphas = FloatArray(4)
        private var count = 0
        private var u = 0f
        private var v = 0f

        fun begin(solidU: Float, solidV: Float) {
            u = solidU
            v = solidV
            count = 0
        }

        override fun pushVert(x: Float, y: Float, colour: Colour) {
            val i = count
            xs[i] = x
            ys[i] = y
            rs[i] = colour.r
            gs[i] = colour.g
            bs[i] = colour.b
            alphas[i] = colour.a
            count = i + 1
            if (count == 4) {
                count = 0
                // Same two triangles as BulkRenderer.buildQuadIndices.
                emit(0)
                emit(2)
                emit(1)
                emit(2)
                emit(0)
                emit(3)
            }
        }

        private fun emit(i: Int) {
            imageRenderer.pushVert(xs[i], ys[i], u, v, rs[i], gs[i], bs[i], alphas[i])
        }
    }

    /**
     * Draws the pending image batch, if any. Called before any other kind
     * of draw or GL state change, and by the game loop at the end of the
     * frame, so draw order is unchanged.
     */
    fun flushImages() {
        val texture = batchTexture ?: return
        batchTexture = null
        imageRenderer.flush(texture)
    }

    fun fillRect(x: Int, y: Int, width: Int, height: Int) {
        fillRect(x.f, y.f, width.f, height.f)
    }

    fun fillRect(x: Float, y: Float, width: Float, height: Float) {
        // Colour fills ride the image batch as quads of a white texel
        // (Switch port): FTL interleaves them with images and text, and each
        // one was a draw call of its own that also broke the image batch.
        val solid = solidTexture()
        if (solid != null) {
            beginSolidBatch(solid)
            imageRenderer.pushImage(
                x, y, x + width, y + height,
                solid.solidU, solid.solidV, solid.solidU, solid.solidV,
                colour.r, colour.g, colour.b, colour.a
            )
            return
        }

        quadRenderer.pushVert(x, y, colour)
        quadRenderer.pushVert(x + width, y, colour)
        quadRenderer.pushVert(x + width, y + height, colour)
        quadRenderer.pushVert(x, y + height, colour)
        if (flushSuppression == 0) {
            flushImages()
            quadRenderer.flush()
        }
    }

    fun drawRect(x: Int, y: Int, widthMinusOne: Int, heightMinusOne: Int) {
        drawRect(x.f, y.f, widthMinusOne.f, heightMinusOne.f)
    }

    fun drawRect(x: Float, y: Float, widthMinusOne: Float, heightMinusOne: Float) {
        drawBatched {
            fillRect(x, y, widthMinusOne, 1f)
            fillRect(x, y, 1f, heightMinusOne)
            fillRect(x + widthMinusOne, y, 1f, heightMinusOne)
            fillRect(x, y + heightMinusOne, widthMinusOne + 1f, 1f)
        }
    }

    fun drawLine(x1: Int, y1: Int, x2: Int, y2: Int) {
        drawLine(x1.f, y1.f, x2.f, y2.f)
    }

    fun drawLine(x1: Float, y1: Float, x2: Float, y2: Float) {
        // Use rectangles to draw straight lines, copied from Slick's graphics class.
        // This ensures that the vast majority of lines won't vary between OpenGL
        // implementations, which can vary by upto one pixel.
        // Also, it means we won't have to change all our current line-rendering
        // stuff, since this works the same.
        val rectWidth = lineWidth - 1
        if (x1 == x2) {
            val yMin = min(y1, y2)
            val height = abs(y1 - y2)
            val step = 1f
            fillRect(x1 - (rectWidth / 2f), yMin - (rectWidth / 2f), rectWidth + step, height + rectWidth + step)
            return
        } else if (y1 == y2) {
            val xMin = min(x1, x2)
            val width = abs(x1 - x2)
            val step = 1f
            fillRect(xMin - (rectWidth / 2.0f), y1 - (rectWidth / 2.0f), width + rectWidth + step, rectWidth + step)
            return
        }

        lineRenderer.pushVert(x1, y1, colour)
        lineRenderer.pushVert(x2, y2, colour)
        if (flushSuppression == 0) {
            flushImages()
            lineRenderer.flush()
        }
    }

    fun fillOval(x: Float, y: Float, width: Float, height: Float) {
        fillArc(x, y, width, height, 50, 0f, 360f)
    }

    fun drawOval(x: Float, y: Float, width: Float, height: Float) {
        drawArc(x, y, width, height, 50, 0f, 360f)
    }

    /**
     * Draw a 'pie slice' of an image, where any pixel between given angles
     * from the centre is drawn. The 'pie'-ness doesn't imply the outside
     * of the image is round, merely that the angles are set.
     *
     * This is used for rendering the system ion 'clock' (the blue ring around
     * the timer number of an ionised system), but mods can re-use it for
     * other stuff too.
     */
    fun drawImagePieSlice(image: Image, x: Float, y: Float, startAngle: Float, endAngle: Float, filter: Colour) {
        beginImageBatch(image)
        val offsetX = image.textureOffsetX.f
        val offsetY = image.textureOffsetY.f

        fun point(px: Float, py: Float) {
            imageRenderer.pushVert(
                px + x, py + y,
                px + offsetX, py + offsetY,
                filter.r, filter.g, filter.b, filter.a
            )
        }

        fun pointByAngle(angle: Float) {
            val px = (cos(angle) * 0.5f + 0.5f) * image.width
            val py = (-sin(angle) * 0.5f + 0.5f) * image.height
            point(px, py)
        }

        // Draw a bunch of triangles covering different parts of the image,
        // each one covering a specific angle.
        fun drawTriangle(offset: Int, minAngleDeg: Int, maxAngleDeg: Int) {
            val minAngle = Math.toRadians((offset + minAngleDeg).toDouble()).toFloat()
            val maxAngle = Math.toRadians((offset + maxAngleDeg).toDouble()).toFloat()

            // If this triangle doesn't intersect the desired area, skip it
            if (endAngle < minAngle || maxAngle < startAngle)
                return

            val thisStartAngle = max(minAngle, startAngle)
            val thisEndAngle = min(maxAngle, endAngle)

            point(image.width / 2f, image.height / 2f)
            pointByAngle(thisEndAngle)
            pointByAngle(thisStartAngle)
        }

        // Draw a bunch of triangles. The constraint with how
        // large they can each be is that the line between
        // their two points can't cut through the middle of the image.
        // Go around twice, to support sections that wrap almost all
        // the way around and end in their original section.
        drawTriangle(0, 0, 45)
        drawTriangle(0, 45, 135)
        drawTriangle(0, 135, 225)
        drawTriangle(0, 225, 270)
        drawTriangle(0, 270, 360)
        drawTriangle(360, 0, 45)
        drawTriangle(360, 45, 135)
        drawTriangle(360, 135, 225)
        drawTriangle(360, 225, 270)
        drawTriangle(360, 270, 360)
    }

    fun drawCustomQuads(fn: (QuadVertexSink) -> Unit) {
        val solid = solidTexture()
        if (solid != null) {
            beginSolidBatch(solid)
            solidQuads.begin(solid.solidU, solid.solidV)
            fn(solidQuads)
            return
        }

        fn(quadRenderer)
        if (flushSuppression == 0) {
            flushImages()
            quadRenderer.flush()
        }
    }

    /**
     * Run a function where the order of the draws don't matter.
     *
     * This can batch together most non-image draws into a single drawcall,
     * significantly improving efficiency.
     *
     * This function is reentrant: it can be called inside of itself, so
     * a function won't disrupt it's caller, like the following code would
     * if there was a simple on/off function:
     *
     * ```
     * enableBatching()
     *   // In subroutine
     *   enableBatching()
     *   fillRect()
     *   disableBatching()
     * // Batching is now disabled by the subroutine!
     * disableBatching()
     * ```
     *
     * This function is inlined to avoid creating a closure function.
     */
    inline fun drawBatched(fn: () -> Unit) {
        nestedEnableBatching()
        fn()
        nestedDisableBatching()
    }

    /**
     * Use [drawBatched] instead!
     *
     * This is required since that's an inline function, which can't access
     * private variables directly.
     */
    fun nestedEnableBatching() {
        flushSuppression++
    }

    /**
     * Use [drawBatched] instead!
     */
    fun nestedDisableBatching() {
        flushSuppression--

        // Fills ride the image batch, so these are usually empty; flushing the
        // images for nothing would break that batch at every drawRect.
        if (flushSuppression == 0 &&
            (quadRenderer.hasPending || triangleRenderer.hasPending || lineRenderer.hasPending)
        ) {
            flushImages()
            quadRenderer.flush()
            triangleRenderer.flush()
            lineRenderer.flush()
        }
    }

    fun pushTransform() {
        transformStack.add(Matrix3f(transform))
    }

    fun popTransform() {
        transform = transformStack.removeAt(transformStack.size - 1)
    }

    @Suppress("ReplaceWithOperatorAssignment")
    fun translate(x: Float, y: Float) {
        // Do transform = transform*translate which means we're effectively
        // using a translation matrix which is an identity matrix, aside from
        // its right-hand column. That then gets dot-product-ed into the
        // top and middle row of the transform matrix to get the new right-hand
        // column of the transform matrix.
        transform.m02 = x * transform.m00 + y * transform.m01 + transform.m02
        transform.m12 = x * transform.m10 + y * transform.m11 + transform.m12
    }

    /**
     * Rotates subsequent drawing by [degrees], around the point at [pointX],[pointY].
     */
    fun rotate(pointX: Float, pointY: Float, degrees: Float) {
        val radians = Math.toRadians(degrees.toDouble()).toFloat()
        rotateRadians(pointX, pointY, radians)
    }

    fun rotateRadians(pointX: Float, pointY: Float, angle: Float) {
        // Translate so the rotation point is at the origin
        translate(pointX, pointY)

        // Effectively, we build a 2x2 matrix to use for our rotations. We can
        // trivially expand it by assuming all but the bottom-right entries of
        // the 3rd row and column are zero, since we're not applying a translation.
        // In case you're not familiar with transform matrices, we're effectively
        // translating the x and y unit vectors in our post-rotation space
        // into the pre-rotation space.
        val m00 = cos(angle) // X part of the x unit vector
        val m10 = sin(angle) // Y part of the x unit vector
        val m01 = -sin(angle) // X part of the y unit vector
        val m11 = cos(angle) // Y part of the y unit vector

        // Do current*rotate matrix multiply, which only affects the top-left 2x2.
        // The bottom row is always 0,0,1 and for the right column, our rotation
        // matrix's right column is implicitly 0,0,1 (as stated above) so it'll
        // just be multiplying the current values by one.
        val newM00 = m00 * transform.m00 + m10 * transform.m01
        val newM10 = m00 * transform.m10 + m10 * transform.m11
        val newM01 = m01 * transform.m00 + m11 * transform.m01
        val newM11 = m01 * transform.m10 + m11 * transform.m11

        transform.m00 = newM00
        transform.m10 = newM10
        transform.m01 = newM01
        transform.m11 = newM11

        // Undo the origin point translation we did at the start
        translate(-pointX, -pointY)
    }

    fun scale(xScaling: Float, yScaling: Float) {
        // Multiplying by a scaled identity matrix (where m00 and m11
        // come from the x and y scaling factors) results in scaling the
        // first two columns.
        transform.m00 *= xScaling
        transform.m10 *= xScaling
        transform.m01 *= yScaling
        transform.m11 *= yScaling
    }

    fun clear(colour: Colour) {
        flushImages()
        GL11.glClearColor(colour.r, colour.g, colour.b, colour.a)
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT)

        // In case something went horribly wrong last frame
        flushSuppression = 0

        // We don't want the tooltip to stick around between frames.
        tooltip = null
    }

    fun checkNoPushedTransforms() {
        require(transformStack.size == 0)
    }

    /**
     * Drop any transforms left pushed by an aborted render pass: an exception
     * caught mid-render skips the matching popTransform calls, and without
     * this every subsequent frame fails checkNoPushedTransforms.
     */
    fun recoverFromAbortedRender() {
        transformStack.clear()
        loadIdentityMatrix()
        batchTexture = null
        imageRenderer.discard()
    }

    fun loadIdentityMatrix() {
        transform = Matrix3f()
    }

    /**
     * Use this instance's transform matrix for image rendering.
     */
    fun markCurrentImageTransformSource() {
        CURRENT = this
    }

    private fun drawArc(
        x1: Float, y1: Float, width: Float, height: Float,
        segments: Int, start: Float, end: Float
    ) {
        addArcVertices(x1, y1, width, height, segments, start, end) { _, _, lastX, lastY, x, y ->
            lineRenderer.pushVert(lastX, lastY, colour)
            lineRenderer.pushVert(x, y, colour)
        }

        if (flushSuppression == 0) {
            flushImages()
            lineRenderer.flush()
        }
    }

    private fun fillArc(
        x1: Float, y1: Float, width: Float, height: Float,
        segments: Int, start: Float, end: Float
    ) {
        addArcVertices(x1, y1, width, height, segments, start, end) { cx, cy, lastX, lastY, x, y ->
            triangleRenderer.pushVert(cx, cy, colour)
            triangleRenderer.pushVert(x, y, colour)
            triangleRenderer.pushVert(lastX, lastY, colour)
        }

        if (flushSuppression == 0) {
            flushImages()
            triangleRenderer.flush()
        }
    }

    private fun addArcVertices(
        x1: Float, y1: Float, width: Float, height: Float,
        segments: Int, start: Float, end: Float,
        fn: (Float, Float, Float, Float, Float, Float) -> Unit
    ) {
        // This was copied from Slick's graphics class, factored out
        // from drawing filled and non-filled arcs.

        require(end >= start)

        val cx = x1 + width / 2.0f
        val cy = y1 + height / 2.0f
        val step = 360 / segments
        var a = start.toInt()
        var lastX: Float? = null
        var lastY: Float? = null
        while (a < (end + step).toInt()) {
            var ang = a.toFloat()
            if (ang > end) {
                ang = end
            }
            val x = (cx + cos(Math.toRadians(ang.toDouble())) * width / 2.0f).toFloat()
            val y = (cy + sin(Math.toRadians(ang.toDouble())) * height / 2.0f).toFloat()
            a += step

            if (lastX != null && lastY != null) {
                fn(cx, cy, lastX, lastY, x, y)
            }

            lastX = x
            lastY = y
        }
    }

    private fun drawImage(
        image: Image,
        x: Float, y: Float,
        x2: Float, y2: Float,
        srcX1: Float, srcY1: Float,
        srcX2: Float, srcY2: Float,
        filter: Colour,
        alpha: Float
    ) {
        beginImageBatch(image)
        // UVs are absolute texture pixels, so sub-images of one texture batch together.
        val offsetX = image.textureOffsetX.f
        val offsetY = image.textureOffsetY.f
        imageRenderer.pushImage(
            x, y, x2, y2,
            srcX1 + offsetX, srcY1 + offsetY, srcX2 + offsetX, srcY2 + offsetY,
            filter.r, filter.g, filter.b, alpha
        )
    }

    companion object {
        private var CURRENT: Graphics? = null

        fun getTextureTransformMatrix(): Matrix3f {
            return CURRENT!!.transform
        }

        /** The instance the frame is drawn with (see [markCurrentImageTransformSource]). */
        fun current(): Graphics {
            return CURRENT!!
        }

        /** Draws the current Graphics' pending image batch (see [flushImages]). */
        fun flushPendingImages() {
            CURRENT?.flushImages()
        }

        /**
         * Choose the texture filtering mode for an image draw, based on the
         * current transform: draws at 1:1 (including rotated drones, whose
         * transform columns stay unit-length) keep vanilla's nearest-neighbour
         * filtering, while scaled draws use linear filtering so fractional
         * scales - like the touch UI's resized windows - come out smooth
         * instead of jagged/uneven. At exact integer scales linear and
         * nearest sample the same texels, so enlarged pixel art (eg the 2x
         * selected crew) is unaffected either way.
         */
        fun currentImageFiltering(): Int {
            val m = CURRENT!!.transform
            val sx = sqrt(m.m00 * m.m00 + m.m10 * m.m10)
            val sy = sqrt(m.m01 * m.m01 + m.m11 * m.m11)
            return if (abs(sx - 1f) > 0.001f || abs(sy - 1f) > 0.001f)
                GL11.GL_LINEAR
            else
                Image.DEFAULT_TEXTURE_FILTERING
        }

        /**
         * Called by [Image]'s draw function, should not be used elsewhere.
         */
        fun internalDrawImage(
            image: Image,
            x: Float, y: Float,
            x2: Float, y2: Float,
            srcX1: Float, srcY1: Float,
            srcX2: Float, srcY2: Float,
            filter: Colour,
            alpha: Float
        ) {
            CURRENT!!.drawImage(
                image,
                x, y, x2, y2,
                srcX1, srcY1, srcX2, srcY2,
                filter, alpha
            )
        }
    }
}

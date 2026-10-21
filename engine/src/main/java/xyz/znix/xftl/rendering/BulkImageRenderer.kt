package xyz.znix.xftl.rendering

import org.lwjgl.opengl.GL30.*
import xyz.znix.xftl.f

/**
 * Instances of this class accumulate a bunch of stuff
 * to render, and then send it to the graphics API when flushed.
 *
 * This can be used to improve rendering performance for
 * stuff like text where there's otherwise a silly number
 * of draw calls.
 */
class BulkImageRenderer : BulkRenderer() {
    var imageFiltering: Int = Image.DEFAULT_TEXTURE_FILTERING

    // The UV transform of the image being flushed, written in one batch.
    private val uvMatBytes = generateBuffer(4 * 9)
    private val uvMatFloats = uvMatBytes.asFloatBuffer()
    private val uvMat = FloatArray(9)

    init {
        getShader() // Make sure attribute locations are set up

        glBindVertexArray(getOrCreateVAO())
        glBindBuffer(GL_ARRAY_BUFFER, getOrCreateVBO())

        // Packed as position then UV then colour. The VAO records the
        // pointers (and the VBO they refer to), so flush() need not repeat
        // them: the buffer's storage may change, its name never does.
        glEnableVertexAttribArray(posAttrib)
        glVertexAttribPointer(posAttrib, 2, GL_FLOAT, false, 32, 0)
        glEnableVertexAttribArray(uvAttrib)
        glVertexAttribPointer(uvAttrib, 2, GL_FLOAT, false, 32, 8)
        glEnableVertexAttribArray(colourAttrib)
        glVertexAttribPointer(colourAttrib, 4, GL_FLOAT, false, 32, 16)

        glBindBuffer(GL_ARRAY_BUFFER, 0)
        glBindVertexArray(0)
    }

    fun pushImage(
        x1: Float, y1: Float, // Corner A on-screen
        x2: Float, y2: Float, // Corner B on-screen
        u1: Float, v1: Float, // Corner A in-texture
        u2: Float, v2: Float, // Corner B in-texture
        colour: Colour
    ) {
        pushImage(
            x1, y1, x2, y2,
            u1, v1, u2, v2,
            colour.r, colour.g, colour.b, colour.a
        )
    }

    // One image's six vertices, filled by pushImage and written in one go.
    private val quad = FloatArray(6 * 8)

    fun pushImage(
        x1: Float, y1: Float, // Corner A on-screen
        x2: Float, y2: Float, // Corner B on-screen
        u1: Float, v1: Float, // Corner A in-texture
        u2: Float, v2: Float, // Corner B in-texture
        r: Float, g: Float, b: Float, a: Float // Modulate colour
    ) {
        // Same vertices, in the same order, as six pushVert calls, but the
        // four corners are transformed once each and the 48 floats are
        // written in one batch (see BulkRenderer.putFloats).
        checkSize(6 * 8 * 4)

        val m = Graphics.getTextureTransformMatrix()
        val m00 = m.m00
        val m01 = m.m01
        val m02 = m.m02
        val m10 = m.m10
        val m11 = m.m11
        val m12 = m.m12
        val ax = x1 * m00 + y1 * m01 + m02 // (x1, y1)
        val ay = x1 * m10 + y1 * m11 + m12
        val bx = x2 * m00 + y2 * m01 + m02 // (x2, y2)
        val by = x2 * m10 + y2 * m11 + m12
        val cx = x2 * m00 + y1 * m01 + m02 // (x2, y1)
        val cy = x2 * m10 + y1 * m11 + m12
        val dx = x1 * m00 + y2 * m01 + m02 // (x1, y2)
        val dy = x1 * m10 + y2 * m11 + m12

        // Written out by hand: a local function would allocate a closure per image.
        val q = quad
        q[0] = ax; q[1] = ay; q[2] = u1; q[3] = v1; q[4] = r; q[5] = g; q[6] = b; q[7] = a
        q[8] = bx; q[9] = by; q[10] = u2; q[11] = v2; q[12] = r; q[13] = g; q[14] = b; q[15] = a
        q[16] = cx; q[17] = cy; q[18] = u2; q[19] = v1; q[20] = r; q[21] = g; q[22] = b; q[23] = a
        q[24] = ax; q[25] = ay; q[26] = u1; q[27] = v1; q[28] = r; q[29] = g; q[30] = b; q[31] = a
        q[32] = dx; q[33] = dy; q[34] = u1; q[35] = v2; q[36] = r; q[37] = g; q[38] = b; q[39] = a
        q[40] = bx; q[41] = by; q[42] = u2; q[43] = v2; q[44] = r; q[45] = g; q[46] = b; q[47] = a

        putFloats(q, 48)
        numVerts += 6
    }

    fun pushVert(x: Float, y: Float, u: Float, v: Float) {
        pushVert(x, y, u, v, 1f, 1f, 1f, 1f)
    }

    fun pushVert(
        x: Float, y: Float,
        u: Float, v: Float,
        r: Float, g: Float, b: Float, a: Float // Modulate colour
    ) {
        checkSize(8 * 4) // 8 32-bit floats

        // Transform our position to reflect the Graphics translate calls.
        // 3x3 matrix multiply, with (baseX,baseY,1)
        val m = Graphics.getTextureTransformMatrix()
        val transformedX = x * m.m00 + y * m.m01 + m.m02
        val transformedY = x * m.m10 + y * m.m11 + m.m12
        // Don't need to calculate a W value

        data.putFloat(transformedX)
        data.putFloat(transformedY)
        data.putFloat(u)
        data.putFloat(v)

        data.putFloat(r)
        data.putFloat(g)
        data.putFloat(b)
        data.putFloat(a)

        numVerts++
    }

    /**
     * Draws the pushed vertices with [texture]. UVs are texture pixels
     * (an image's offset already added), so any images of one texture can
     * share a flush.
     */
    fun flush(texture: Texture) {
        if (numVerts == 0)
            return

        val shader = getShader()

        texture.bind(imageFiltering) // Binds to GL_TEXTURE_2D

        glBindVertexArray(getOrCreateVAO())

        glBindBuffer(GL_ARRAY_BUFFER, getOrCreateVBO())
        data.flip()
        val firstVertex = streamVertexData() / 32

        glUseProgram(shader.handle)

        // Set the transform uniforms
        updateTransformMatrix(posTransformLoc, screenTransform)
        updateUvTransformMatrix(texture)

        glDrawArrays(GL_TRIANGLES, firstVertex, numVerts)

        // Cleanup
        glUseProgram(0)
        glBindBuffer(GL_ARRAY_BUFFER, 0)
        glBindVertexArray(0)

        // Clear out the buffer for subsequent renders
        data.clear()
        numVerts = 0

        return
    }

    private fun updateUvTransformMatrix(texture: Texture) {
        // UVs are 0-1 in both axes; the pushed UVs are texture pixels.
        val m = uvMat
        val w = texture.rawTextureWidth
        val h = texture.rawTextureHeight
        m[0] = 1f / w
        m[1] = 0f
        m[2] = 0f

        m[3] = 0f
        m[4] = 1f / h
        m[5] = 0f

        // Transform column, 1 is multiplied into this in the shader.
        m[6] = 0f
        m[7] = 0f
        m[8] = 0f

        uvMatBytes.clear()
        writeFloats(uvMatBytes, m, 9)
        uvMatFloats.clear()
        glUniformMatrix3fv(uvTransformLoc, false, uvMatFloats)
    }

    companion object {
        // Per-context shader cache - see BulkColourRenderer's comment.
        private var shader: ShaderProgramme? = null
        private var posAttrib = 0
        private var uvAttrib = 0
        private var colourAttrib = 0
        private var posTransformLoc = 0
        private var uvTransformLoc = 0
        private val screenTransform = ScreenTransform()

        private fun getShader(): ShaderProgramme {
            var s = shader
            if (s == null) {
                s = ShaderProgramme("shaders/image_rect_vert.glsl", "shaders/image_rect_frag.glsl")
                posAttrib = s.getAttributeLocation("pos")
                uvAttrib = s.getAttributeLocation("uv")
                colourAttrib = s.getAttributeLocation("filterColour")
                posTransformLoc = s.getUniformLocation("posTransform")
                uvTransformLoc = s.getUniformLocation("uvTransform")
                screenTransform.uploadedX = -1
                screenTransform.uploadedY = -1
                shader = s
            }
            return s
        }

        /** The GL context was (re)created; drop cached handles from the old one. */
        fun onContextRecreated() {
            shader = null
        }
    }
}

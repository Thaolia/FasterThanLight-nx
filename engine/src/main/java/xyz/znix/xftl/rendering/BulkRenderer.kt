package xyz.znix.xftl.rendering

import org.lwjgl.opengl.GL30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.max

abstract class BulkRenderer : AutoCloseable {
    private var vao: Int = 0
    private var vbo: Int = 0
    private var ebo: Int = 0

    protected var data: ByteBuffer = generateBuffer(128)
    protected var indices: ByteBuffer = generateBuffer(128)
    protected var numVerts = 0

    private var indicesAreQuads = false

    // Streaming ring in the VBO (see streamVertexData).
    private var ringSize = 0
    private var ringOffset = 0

    override fun close() {
        if (vao != 0) {
            GL30.glDeleteVertexArrays(vao)
            vao = 0
        }
        if (ebo != 0) {
            GL30.glDeleteBuffers(ebo)
            ebo = 0
        }
        if (vbo != 0) {
            GL30.glDeleteBuffers(vbo)
            vbo = 0
            ringSize = 0
            ringOffset = 0
        }
    }

    /** Whether a flush would draw anything. */
    val hasPending: Boolean get() = numVerts > 0

    /** Drops any pushed vertices without drawing them. */
    fun discard() {
        data.clear()
        numVerts = 0
    }

    /**
     * Uploads the flipped [data] into the VBO (which must be bound to
     * GL_ARRAY_BUFFER) at the next free offset of a streaming ring, and
     * returns that byte offset for the draw call's first vertex. The ring is
     * orphaned with a fresh glBufferData only when it wraps, instead of
     * allocating new storage for every flush.
     */
    protected fun streamVertexData(): Int {
        val bytes = data.remaining()
        if (ringSize == 0 || ringOffset + bytes > ringSize) {
            ringSize = max(RING_MIN_BYTES, max(ringSize, bytes * 2))
            GL30.glBufferData(GL30.GL_ARRAY_BUFFER, ringSize.toLong(), GL30.GL_STREAM_DRAW)
            ringOffset = 0
        }
        GL30.glBufferSubData(GL30.GL_ARRAY_BUFFER, ringOffset.toLong(), data)
        val offset = ringOffset
        ringOffset += bytes
        return offset
    }

    protected fun getOrCreateVBO(): Int {
        if (vbo == 0) {
            vbo = GL30.glGenBuffers()
        }

        return vbo
    }

    protected fun getOrCreateEBO(): Int {
        if (ebo == 0) {
            ebo = GL30.glGenBuffers()
        }

        return ebo
    }

    protected fun getOrCreateVAO(): Int {
        if (vao == 0) {
            vao = GL30.glGenVertexArrays()
        }

        return vao
    }

    /**
     * The pixel-to-NDC uniform's state for one shader programme. The
     * uniform lives in the programme, so every renderer instance sharing a
     * programme shares one of these (held by the subclass's companion) and
     * the upload only happens when the screen size changes.
     */
    class ScreenTransform {
        val floats: FloatBuffer = directBuffer(4 * 9).asFloatBuffer()
        var uploadedX = -1
        var uploadedY = -1
    }

    protected fun updateTransformMatrix(uniformLocation: Int, screen: ScreenTransform) {
        // We have to transform from pixel-space to NDC (normalised
        // device coordinates), which go from -1 to 1 in both x and y.
        // Also note that positive is up, instead of down, so we have
        // to flip that around.

        val size = ShaderProgramme.SHADER_SCREEN_SIZE
        if (size.x == screen.uploadedX && size.y == screen.uploadedY)
            return
        screen.uploadedX = size.x
        screen.uploadedY = size.y

        val m = screen.floats
        m.clear()

        m.put(2f / size.x)
        m.put(0f)
        m.put(0f)

        m.put(0f)
        m.put(-2f / size.y)
        m.put(0f)

        // Transform column, 1 is multiplied into this in the shader.
        m.put(-1f)
        m.put(1f)
        m.put(0f)

        m.flip()
        GL30.glUniformMatrix3fv(uniformLocation, false, m)
    }

    /**
     * Fills the indices array with indexes that render the [numVerts] quads.
     *
     * This re-uses the previous indices data if possible.
     */
    protected fun buildQuadIndices() {
        indices.clear()

        val sizePerQuad = 6 * 4
        val numQuads = numVerts / 4
        checkSizeIndices(numQuads * sizePerQuad)

        // Re-use the previous data, if possible.
        if (!indicesAreQuads) {
            indicesAreQuads = true

            // Completely fill the indices array with as many quads as we can.
            // That way we won't have to next time, unless it grows.
            val maxQuads = indices.remaining() / sizePerQuad
            for (i in 0 until maxQuads) {
                val firstVert = i * 4

                // Assume the vertices are added clockwise, as we build our CCW face.
                indices.putInt(firstVert + 0)
                indices.putInt(firstVert + 2)
                indices.putInt(firstVert + 1)

                indices.putInt(firstVert + 2)
                indices.putInt(firstVert + 0)
                indices.putInt(firstVert + 3)
            }
        }

        indices.position(numQuads * sizePerQuad)
    }

    /**
     * Ensures there's at least [required] bytes of space remaining in [data].
     */
    protected fun checkSize(required: Int) {
        data = checkSizeOf(data, required)
    }

    /**
     * Ensures there's at least [required] bytes of space remaining in [indices].
     */
    protected fun checkSizeIndices(required: Int) {
        if (required > indices.remaining()) {
            // If the indices were for quads, the end is now missing.
            indicesAreQuads = false
        }

        indices = checkSizeOf(indices, required)
    }

    private fun checkSizeOf(buf: ByteBuffer, required: Int): ByteBuffer {
        if (buf.remaining() >= required)
            return buf

        val current = buf.position() + buf.remaining()
        val newData = generateBuffer(max(required, current * 2))

        // Copy the old data into the new buffer
        buf.flip()
        newData.put(buf)
        return newData
    }

    protected fun generateBuffer(size: Int): ByteBuffer = directBuffer(size)

    /**
     * Writes [count] floats from [values] at [dst]'s position and advances
     * it, through [floatWriter] when installed (see [putFloats]).
     */
    protected fun writeFloats(dst: ByteBuffer, values: FloatArray, count: Int) {
        val writer = floatWriter
        if (writer != null) {
            writer.put(dst, values, count)
        } else {
            for (i in 0 until count)
                dst.putFloat(values[i])
        }
    }

    /**
     * Appends [count] floats from [values] to [data] (which must have room,
     * see [checkSize]). Goes through [floatWriter] when a platform installed
     * one: on the Switch port every ByteBuffer.putFloat is a transpiled call
     * chain, and an image is 48 floats.
     */
    protected fun putFloats(values: FloatArray, count: Int) {
        val writer = floatWriter
        if (writer != null) {
            writer.put(data, values, count)
        } else {
            for (i in 0 until count)
                data.putFloat(values[i])
        }
    }

    /**
     * Bulk float writer a platform may install (see [putFloats]). Must write
     * [count] floats at the buffer's position and advance it by 4 * [count].
     */
    interface FloatWriter {
        fun put(dst: ByteBuffer, values: FloatArray, count: Int)
    }

    companion object {
        @JvmStatic
        var floatWriter: FloatWriter? = null

        private const val RING_MIN_BYTES = 256 * 1024

        fun directBuffer(size: Int): ByteBuffer {
            return ByteBuffer.allocateDirect(size).apply {
                order(ByteOrder.nativeOrder())
            }
        }
    }
}

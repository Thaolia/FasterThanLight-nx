package com.pocketwormhole.nx

import org.lwjgl.NativeBuffers
import xyz.znix.xftl.rendering.BulkRenderer
import java.nio.ByteBuffer

/**
 * BulkRenderer's float writer for the Switch: one native memcpy per vertex batch instead of a
 * transpiled ByteBuffer.putFloat call chain per float (48 of them per image drawn).
 */
object NativeFloatWriter : BulkRenderer.FloatWriter {
    override fun put(dst: ByteBuffer, values: FloatArray, count: Int) {
        NativeBuffers.putFloats(dst, values, count)
    }
}

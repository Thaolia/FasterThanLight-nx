package org.lwjgl;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

/*JNI
#include "java/nio/Buffer.h"
*/

/**
 * Raw addresses of direct NIO buffers for the GL/AL bindings (LWJGL semantics: the pointer
 * passed to the native API is the buffer address plus its position). Null-safe wrappers live in
 * the callers; these natives take non-null buffers.
 */
public final class NativeBuffers {
    private NativeBuffers() {
    }

    public static long address(ByteBuffer buffer) {
        return buffer == null ? 0L : addressBytes(buffer);
    }

    public static long address(IntBuffer buffer) {
        return buffer == null ? 0L : addressInts(buffer);
    }

    public static long address(FloatBuffer buffer) {
        return buffer == null ? 0L : addressFloats(buffer);
    }

    private static native long addressBytes(ByteBuffer buffer); /*
        return (jlong) (buffer + ((java_nio_Buffer *) buffer_object)->F_position);
    */

    private static native long addressInts(IntBuffer buffer); /*
        return (jlong) (buffer + ((java_nio_Buffer *) buffer_object)->F_position);
    */

    private static native long addressFloats(FloatBuffer buffer); /*
        return (jlong) (buffer + ((java_nio_Buffer *) buffer_object)->F_position);
    */
}

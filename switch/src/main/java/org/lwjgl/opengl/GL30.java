package org.lwjgl.opengl;

import org.lwjgl.NativeBuffers;

import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

/*JNI
#include <chrono>
#include <cstdint>
#include <glad/glad.h>

extern int64_t wormholeDrawCalls;
extern int64_t wormholeGlBufferBytes;
extern int64_t wormholeGlNanos;
*/

public class GL30 extends GL20 {
    public static final int GL_VERTEX_ATTRIB_ARRAY_ENABLED = 0x8622;

    public static native int glGenBuffers(); /*
        GLuint id = 0;
        glGenBuffers(1, &id);
        return (jint) id;
    */

    public static native void glDeleteBuffers(int id); /*
        GLuint buffer = (GLuint) id;
        glDeleteBuffers(1, &buffer);
    */

    public static native int glGenVertexArrays(); /*
        GLuint id = 0;
        glGenVertexArrays(1, &id);
        return (jint) id;
    */

    public static native void glDeleteVertexArrays(int id); /*
        GLuint array = (GLuint) id;
        glDeleteVertexArrays(1, &array);
    */

    public static native void glBindBuffer(int target, int id); /*
        glBindBuffer(target, (GLuint) id);
    */

    public static native void glBindVertexArray(int id); /*
        glBindVertexArray((GLuint) id);
    */

    public static void glBufferData(int target, ByteBuffer data, int usage) {
        glBufferData0(target, data == null ? 0 : data.remaining(), NativeBuffers.address(data), usage);
    }

    private static native void glBufferData0(int target, long size, long data, int usage); /*
        wormholeGlBufferBytes += size;
        auto start = std::chrono::steady_clock::now();
        glBufferData(target, (GLsizeiptr) size, (const void *) (intptr_t) data, usage);
        wormholeGlNanos += std::chrono::duration_cast<std::chrono::nanoseconds>(std::chrono::steady_clock::now() - start).count();
    */

    public static native void glEnableVertexAttribArray(int index); /*
        glEnableVertexAttribArray((GLuint) index);
    */

    public static native void glDisableVertexAttribArray(int index); /*
        glDisableVertexAttribArray((GLuint) index);
    */

    public static void glVertexAttribPointer(int index, int size, int type, boolean normalised, int stride, int offset) {
        glVertexAttribPointer0(index, size, type, normalised, stride, offset);
    }

    public static void glVertexAttribPointer(int index, int size, int type, boolean normalised, int stride, long offset) {
        glVertexAttribPointer0(index, size, type, normalised, stride, offset);
    }

    public static void glVertexAttribPointer(int index, int size, int type, boolean normalised, int stride, Buffer buffer) {
        long address;
        if (buffer instanceof ByteBuffer) {
            address = NativeBuffers.address((ByteBuffer) buffer);
        } else if (buffer instanceof FloatBuffer) {
            address = NativeBuffers.address((FloatBuffer) buffer);
        } else if (buffer instanceof IntBuffer) {
            address = NativeBuffers.address((IntBuffer) buffer);
        } else {
            throw new IllegalArgumentException("Unsupported buffer type");
        }
        glVertexAttribPointer0(index, size, type, normalised, stride, address);
    }

    private static native void glVertexAttribPointer0(int index, int size, int type, boolean normalised, int stride, long pointer); /*
        glVertexAttribPointer((GLuint) index, size, type, normalised ? GL_TRUE : GL_FALSE, stride, (const void *) (intptr_t) pointer);
    */

    public static void glDrawElements(int mode, int count, int type, int offset) {
        glDrawElements0(mode, count, type, offset);
    }

    public static void glDrawElements(int mode, int count, int type, long offset) {
        glDrawElements0(mode, count, type, offset);
    }

    private static native void glDrawElements0(int mode, int count, int type, long offset); /*
        wormholeDrawCalls++;
        auto start = std::chrono::steady_clock::now();
        glDrawElements(mode, count, type, (const void *) (intptr_t) offset);
        wormholeGlNanos += std::chrono::duration_cast<std::chrono::nanoseconds>(std::chrono::steady_clock::now() - start).count();
    */
}

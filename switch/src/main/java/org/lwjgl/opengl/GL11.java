package org.lwjgl.opengl;

import org.lwjgl.NativeBuffers;

import java.nio.ByteBuffer;

/*JNI
#include <chrono>
#include <cstdint>
#include <glad/glad.h>

// Per-frame GL statistics for the platform's `perf:` log line (SwitchNative.cpp): draw calls,
// bytes handed to glBufferData, and the time spent inside those calls.
int64_t wormholeDrawCalls = 0;
int64_t wormholeGlBufferBytes = 0;
int64_t wormholeGlNanos = 0;
// Texture uploads (glTexImage2D with data, glTexSubImage2D): count, bytes and time inside the call,
// for the slow-frame line (an upload into a texture the GPU is still drawing with can stall).
int64_t wormholeTexUploads = 0;
int64_t wormholeTexUploadBytes = 0;
int64_t wormholeTexUploadNanos = 0;
*/

/**
 * LWJGL-compatible OpenGL bindings for the Switch / desktop builds (Clearwing inline natives over
 * glad), providing exactly the surface the Wormhole (xftl) engine uses.
 */
public class GL11 {
    public static final int GL_FALSE = 0;
    public static final int GL_TRUE = 1;
    public static final int GL_NO_ERROR = 0;
    public static final int GL_DEPTH_BUFFER_BIT = 0x00000100;
    public static final int GL_STENCIL_BUFFER_BIT = 0x00000400;
    public static final int GL_COLOR_BUFFER_BIT = 0x00004000;
    public static final int GL_BLEND = 0x0BE2;
    public static final int GL_SRC_ALPHA = 0x0302;
    public static final int GL_ONE_MINUS_SRC_ALPHA = 0x0303;
    public static final int GL_DEPTH_TEST = 0x0B71;
    public static final int GL_STENCIL_TEST = 0x0B90;
    public static final int GL_NEVER = 0x0200;
    public static final int GL_EQUAL = 0x0202;
    public static final int GL_KEEP = 0x1E00;
    public static final int GL_REPLACE = 0x1E01;
    public static final int GL_ZERO = 0;
    public static final int GL_LINES = 0x0001;
    public static final int GL_TRIANGLES = 0x0004;
    public static final int GL_QUADS = 0x0007;
    public static final int GL_UNSIGNED_BYTE = 0x1401;
    public static final int GL_UNSIGNED_SHORT = 0x1403;
    public static final int GL_UNSIGNED_INT = 0x1405;
    public static final int GL_FLOAT = 0x1406;
    public static final int GL_RGB = 0x1907;
    public static final int GL_RGBA = 0x1908;
    public static final int GL_RGBA8 = 0x8058;
    public static final int GL_TEXTURE_2D = 0x0DE1;
    public static final int GL_TEXTURE_MAG_FILTER = 0x2800;
    public static final int GL_TEXTURE_MIN_FILTER = 0x2801;
    public static final int GL_NEAREST = 0x2600;
    public static final int GL_LINEAR = 0x2601;
    public static final int GL_TEXTURE_WRAP_S = 0x2802;
    public static final int GL_TEXTURE_WRAP_T = 0x2803;
    public static final int GL_CLAMP_TO_EDGE = 0x812F;
    public static final int GL_MAX_TEXTURE_SIZE = 0x0D33;
    public static final int GL_ARRAY_BUFFER = 0x8892;
    public static final int GL_ELEMENT_ARRAY_BUFFER = 0x8893;
    public static final int GL_STREAM_DRAW = 0x88E0;
    public static final int GL_STATIC_DRAW = 0x88E4;

    public static native void glEnable(int cap); /*
        glEnable(cap);
    */

    public static native void glDisable(int cap); /*
        glDisable(cap);
    */

    public static native void glClearColor(float r, float g, float b, float a); /*
        glClearColor(r, g, b, a);
    */

    public static native void glClear(int mask); /*
        glClear(mask);
    */

    public static native void glViewport(int x, int y, int w, int h); /*
        glViewport(x, y, w, h);
    */

    public static native void glBlendFunc(int sf, int df); /*
        glBlendFunc(sf, df);
    */

    public static native int glGetError(); /*
        return (jint) glGetError();
    */

    public static native int glGetInteger(int pname); /*
        GLint value = 0;
        glGetIntegerv(pname, &value);
        return (jint) value;
    */

    public static native int glGenTextures(); /*
        GLuint id = 0;
        glGenTextures(1, &id);
        return (jint) id;
    */

    public static void glDeleteTextures(int id) {
        if (id == boundTexture2D) {
            boundTexture2D = 0; // deleting the bound texture unbinds it
        }
        glDeleteTextures0(id);
    }

    private static native void glDeleteTextures0(int id); /*
        GLuint texture = (GLuint) id;
        glDeleteTextures(1, &texture);
    */

    // GL_TEXTURE_2D binding cache: a bind of the already-bound texture or a bind of 0 is not
    // sent to the driver (nothing in the engine depends on "no texture" being bound).
    private static int boundTexture2D = 0;

    public static void glBindTexture(int target, int id) {
        if (target == GL_TEXTURE_2D) {
            if (id == 0 || id == boundTexture2D) {
                return;
            }
            boundTexture2D = id;
        }
        glBindTexture0(target, id);
    }

    private static native void glBindTexture0(int target, int id); /*
        glBindTexture(target, (GLuint) id);
    */

    public static native void glTexParameteri(int target, int pname, int param); /*
        glTexParameteri(target, pname, param);
    */

    public static void glTexImage2D(int target, int level, int internalformat, int width, int height, int border,
                                    int format, int type, ByteBuffer data) {
        long pixels = (data == null || data.remaining() == 0) ? 0L : NativeBuffers.address(data);
        glTexImage2D0(target, level, internalformat, width, height, border, format, type, pixels);
    }

    private static native void glTexImage2D0(int target, int level, int internalformat, int width, int height,
                                             int border, int format, int type, long pixels); /*
        auto start = std::chrono::steady_clock::now();
        glTexImage2D(target, level, internalformat, width, height, border, format, type, (const void *) (intptr_t) pixels);
        if (pixels) {
            wormholeTexUploads++;
            wormholeTexUploadBytes += (int64_t) width * height * 4;
            wormholeTexUploadNanos += std::chrono::duration_cast<std::chrono::nanoseconds>(std::chrono::steady_clock::now() - start).count();
        }
    */

    public static void glTexSubImage2D(int target, int level, int xoffset, int yoffset, int width, int height,
                                       int format, int type, ByteBuffer data) {
        glTexSubImage2D0(target, level, xoffset, yoffset, width, height, format, type, NativeBuffers.address(data));
    }

    private static native void glTexSubImage2D0(int target, int level, int xoffset, int yoffset, int width,
                                                int height, int format, int type, long pixels); /*
        auto start = std::chrono::steady_clock::now();
        glTexSubImage2D(target, level, xoffset, yoffset, width, height, format, type, (const void *) (intptr_t) pixels);
        wormholeTexUploads++;
        wormholeTexUploadBytes += (int64_t) width * height * 4;
        wormholeTexUploadNanos += std::chrono::duration_cast<std::chrono::nanoseconds>(std::chrono::steady_clock::now() - start).count();
    */

    /** Texture uploads since start-up: count, bytes, nanoseconds inside the calls (index 0, 1, 2). */
    public static native long wormholeTexUploadStat(int which); /*
        return which == 0 ? wormholeTexUploads : which == 1 ? wormholeTexUploadBytes : wormholeTexUploadNanos;
    */

    /** Draw calls and nanoseconds inside glBufferData / glDraw* since start-up (index 0, 1). */
    public static native long wormholeDrawStat(int which); /*
        return which == 0 ? wormholeDrawCalls : wormholeGlNanos;
    */

    public static native void glStencilFunc(int func, int ref, int mask); /*
        glStencilFunc(func, ref, (GLuint) mask);
    */

    public static native void glStencilOp(int sfail, int dpfail, int dppass); /*
        glStencilOp(sfail, dpfail, dppass);
    */

    public static native void glStencilMask(int mask); /*
        glStencilMask((GLuint) mask);
    */

    public static native void glDrawArrays(int mode, int first, int count); /*
        wormholeDrawCalls++;
        auto start = std::chrono::steady_clock::now();
        glDrawArrays(mode, first, count);
        wormholeGlNanos += std::chrono::duration_cast<std::chrono::nanoseconds>(std::chrono::steady_clock::now() - start).count();
    */
}

package org.lwjgl.opengl;

import org.lwjgl.NativeBuffers;

import java.nio.FloatBuffer;

/*JNI
#include <glad/glad.h>
#include <vector>
*/

public class GL20 extends GL15 {
    public static final int GL_VERTEX_SHADER = 0x8B31;
    public static final int GL_FRAGMENT_SHADER = 0x8B30;
    public static final int GL_COMPILE_STATUS = 0x8B81;
    public static final int GL_LINK_STATUS = 0x8B82;
    public static final int GL_INFO_LOG_LENGTH = 0x8B84;

    public static native int glCreateShader(int type); /*
        return (jint) glCreateShader(type);
    */

    public static void glShaderSource(int shader, CharSequence source) {
        glShaderSource(shader, source.toString());
    }

    public static native void glShaderSource(int shader, String source); /*
        const GLchar *sources[1] = { source };
        glShaderSource((GLuint) shader, 1, sources, NULL);
    */

    public static native void glCompileShader(int shader); /*
        glCompileShader((GLuint) shader);
    */

    public static native int glGetShaderi(int shader, int pname); /*
        GLint value = 0;
        glGetShaderiv((GLuint) shader, pname, &value);
        return (jint) value;
    */

    public static native String glGetShaderInfoLog(int shader, int maxLength); /*
        std::vector<char> buffer(maxLength > 0 ? maxLength + 1 : 1);
        GLsizei length = 0;
        glGetShaderInfoLog((GLuint) shader, (GLsizei) (buffer.size() - 1), &length, buffer.data());
        buffer[length < 0 ? 0 : length] = 0;
        return (jobject) stringFromNative(ctx, buffer.data());
    */

    public static native void glDeleteShader(int shader); /*
        glDeleteShader((GLuint) shader);
    */

    public static native int glCreateProgram(); /*
        return (jint) glCreateProgram();
    */

    public static native void glAttachShader(int program, int shader); /*
        glAttachShader((GLuint) program, (GLuint) shader);
    */

    public static native void glLinkProgram(int program); /*
        glLinkProgram((GLuint) program);
    */

    public static native int glGetProgrami(int program, int pname); /*
        GLint value = 0;
        glGetProgramiv((GLuint) program, pname, &value);
        return (jint) value;
    */

    public static native String glGetProgramInfoLog(int program, int maxLength); /*
        std::vector<char> buffer(maxLength > 0 ? maxLength + 1 : 1);
        GLsizei length = 0;
        glGetProgramInfoLog((GLuint) program, (GLsizei) (buffer.size() - 1), &length, buffer.data());
        buffer[length < 0 ? 0 : length] = 0;
        return (jobject) stringFromNative(ctx, buffer.data());
    */

    public static void glDeleteProgram(int program) {
        if (program == boundProgram) {
            boundProgram = 0;
        }
        glDeleteProgram0(program);
    }

    private static native void glDeleteProgram0(int program); /*
        glDeleteProgram((GLuint) program);
    */

    public static int glGetUniformLocation(int program, CharSequence name) {
        return glGetUniformLocation(program, name.toString());
    }

    public static native int glGetUniformLocation(int program, String name); /*
        return (jint) glGetUniformLocation((GLuint) program, name);
    */

    public static int glGetAttribLocation(int program, CharSequence name) {
        return glGetAttribLocation(program, name.toString());
    }

    public static native int glGetAttribLocation(int program, String name); /*
        return (jint) glGetAttribLocation((GLuint) program, name);
    */

    // Current programme cache: binding the current one again or binding 0 is skipped (the
    // engine always binds the programme it draws with).
    private static int boundProgram = 0;

    public static void glUseProgram(int program) {
        if (program == 0 || program == boundProgram) {
            return;
        }
        boundProgram = program;
        glUseProgram0(program);
    }

    private static native void glUseProgram0(int program); /*
        glUseProgram((GLuint) program);
    */

    public static void glUniformMatrix3fv(int location, boolean transpose, FloatBuffer matrix) {
        glUniformMatrix3fv0(location, transpose, NativeBuffers.address(matrix));
    }

    private static native void glUniformMatrix3fv0(int location, boolean transpose, long matrix); /*
        glUniformMatrix3fv(location, 1, transpose ? GL_TRUE : GL_FALSE, (const GLfloat *) (intptr_t) matrix);
    */

    public static native void glUniform1i(int location, int v); /*
        glUniform1i(location, v);
    */
}

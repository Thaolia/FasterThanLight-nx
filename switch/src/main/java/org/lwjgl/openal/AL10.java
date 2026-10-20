package org.lwjgl.openal;

import org.lwjgl.NativeBuffers;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

/*JNI
#include <AL/al.h>
*/

/** LWJGL-compatible OpenAL bindings (openal-soft) for the Switch / desktop builds. */
public class AL10 {
    public static final int AL_NO_ERROR = 0;
    public static final int AL_INVALID_NAME = 0xA001;
    public static final int AL_INVALID_ENUM = 0xA002;
    public static final int AL_INVALID_VALUE = 0xA003;
    public static final int AL_INVALID_OPERATION = 0xA004;
    public static final int AL_OUT_OF_MEMORY = 0xA005;
    public static final int AL_NONE = 0;
    public static final int AL_FALSE = 0;
    public static final int AL_TRUE = 1;
    public static final int AL_SOURCE_RELATIVE = 0x202;
    public static final int AL_CONE_INNER_ANGLE = 0x1001;
    public static final int AL_CONE_OUTER_ANGLE = 0x1002;
    public static final int AL_PITCH = 0x1003;
    public static final int AL_POSITION = 0x1004;
    public static final int AL_DIRECTION = 0x1005;
    public static final int AL_VELOCITY = 0x1006;
    public static final int AL_LOOPING = 0x1007;
    public static final int AL_BUFFER = 0x1009;
    public static final int AL_GAIN = 0x100A;
    public static final int AL_MIN_GAIN = 0x100D;
    public static final int AL_MAX_GAIN = 0x100E;
    public static final int AL_ORIENTATION = 0x100F;
    public static final int AL_SOURCE_STATE = 0x1010;
    public static final int AL_INITIAL = 0x1011;
    public static final int AL_PLAYING = 0x1012;
    public static final int AL_PAUSED = 0x1013;
    public static final int AL_STOPPED = 0x1014;
    public static final int AL_BUFFERS_QUEUED = 0x1015;
    public static final int AL_BUFFERS_PROCESSED = 0x1016;
    public static final int AL_SEC_OFFSET = 0x1024;
    public static final int AL_SIZE = 0x2004;
    public static final int AL_FREQUENCY = 0x2001;
    public static final int AL_BITS = 0x2002;
    public static final int AL_CHANNELS = 0x2003;
    public static final int AL_MONO8 = 0x1100;
    public static final int AL_MONO16 = 0x1101;
    public static final int AL_STEREO8 = 0x1102;
    public static final int AL_STEREO16 = 0x1103;
    public static final int AL_FORMAT_MONO8 = AL_MONO8;
    public static final int AL_FORMAT_MONO16 = AL_MONO16;
    public static final int AL_FORMAT_STEREO8 = AL_STEREO8;
    public static final int AL_FORMAT_STEREO16 = AL_STEREO16;

    public static native int alGetError(); /*
        return (jint) alGetError();
    */

    public static native int alGenBuffers(); /*
        ALuint buffer = 0;
        alGenBuffers(1, &buffer);
        return (jint) buffer;
    */

    public static void alGenBuffers(IntBuffer buffers) {
        alGenBuffers0(buffers.remaining(), NativeBuffers.address(buffers));
    }

    private static native void alGenBuffers0(int count, long buffers); /*
        alGenBuffers((ALsizei) count, (ALuint *) (intptr_t) buffers);
    */

    public static native void alDeleteBuffers(int buffer); /*
        ALuint name = (ALuint) buffer;
        alDeleteBuffers(1, &name);
    */

    public static void alDeleteBuffers(IntBuffer buffers) {
        alDeleteBuffers0(buffers.remaining(), NativeBuffers.address(buffers));
    }

    private static native void alDeleteBuffers0(int count, long buffers); /*
        alDeleteBuffers((ALsizei) count, (const ALuint *) (intptr_t) buffers);
    */

    public static void alBufferData(int buffer, int format, ByteBuffer data, int freq) {
        alBufferData0(buffer, format, NativeBuffers.address(data), data == null ? 0 : data.remaining(), freq);
    }

    private static native void alBufferData0(int buffer, int format, long data, int size, int freq); /*
        alBufferData((ALuint) buffer, format, (const ALvoid *) (intptr_t) data, (ALsizei) size, (ALsizei) freq);
    */

    public static native int alGetBufferi(int buffer, int pname); /*
        ALint value = 0;
        alGetBufferi((ALuint) buffer, pname, &value);
        return (jint) value;
    */

    public static native int alGenSources(); /*
        ALuint source = 0;
        alGenSources(1, &source);
        return (jint) source;
    */

    public static void alGenSources(IntBuffer sources) {
        alGenSources0(sources.remaining(), NativeBuffers.address(sources));
    }

    private static native void alGenSources0(int count, long sources); /*
        alGenSources((ALsizei) count, (ALuint *) (intptr_t) sources);
    */

    public static native void alDeleteSources(int source); /*
        ALuint name = (ALuint) source;
        alDeleteSources(1, &name);
    */

    public static native void alSourcei(int source, int pname, int value); /*
        alSourcei((ALuint) source, pname, value);
    */

    public static native void alSourcef(int source, int pname, float value); /*
        alSourcef((ALuint) source, pname, value);
    */

    public static native void alSource3f(int source, int pname, float v1, float v2, float v3); /*
        alSource3f((ALuint) source, pname, v1, v2, v3);
    */

    public static native void alSourcePlay(int source); /*
        alSourcePlay((ALuint) source);
    */

    public static native void alSourcePause(int source); /*
        alSourcePause((ALuint) source);
    */

    public static native void alSourceStop(int source); /*
        alSourceStop((ALuint) source);
    */

    public static native int alGetSourcei(int source, int pname); /*
        ALint value = 0;
        alGetSourcei((ALuint) source, pname, &value);
        return (jint) value;
    */

    public static native float alGetSourcef(int source, int pname); /*
        ALfloat value = 0;
        alGetSourcef((ALuint) source, pname, &value);
        return (jfloat) value;
    */

    public static void alSourceQueueBuffers(int source, IntBuffer buffers) {
        alSourceQueueBuffers0(source, buffers.remaining(), NativeBuffers.address(buffers));
    }

    private static native void alSourceQueueBuffers0(int source, int count, long buffers); /*
        alSourceQueueBuffers((ALuint) source, (ALsizei) count, (const ALuint *) (intptr_t) buffers);
    */

    public static void alSourceUnqueueBuffers(int source, IntBuffer buffers) {
        alSourceUnqueueBuffers0(source, buffers.remaining(), NativeBuffers.address(buffers));
    }

    private static native void alSourceUnqueueBuffers0(int source, int count, long buffers); /*
        alSourceUnqueueBuffers((ALuint) source, (ALsizei) count, (ALuint *) (intptr_t) buffers);
    */

    public static native void alListenerf(int pname, float value); /*
        alListenerf(pname, value);
    */

    public static native void alListener3f(int pname, float v1, float v2, float v3); /*
        alListener3f(pname, v1, v2, v3);
    */

    public static void alListenerfv(int pname, FloatBuffer values) {
        alListenerfv0(pname, NativeBuffers.address(values));
    }

    private static native void alListenerfv0(int pname, long values); /*
        alListenerfv(pname, (const ALfloat *) (intptr_t) values);
    */

    public static native void alListeneri(int pname, int value); /*
        alListeneri(pname, value);
    */

    public static native void alDistanceModel(int model); /*
        alDistanceModel(model);
    */

    public static native void alDopplerFactor(float factor); /*
        alDopplerFactor(factor);
    */
}

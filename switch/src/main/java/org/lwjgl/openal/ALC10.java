package org.lwjgl.openal;

import java.nio.ByteBuffer;

/*JNI
#include <AL/al.h>
#include <AL/alc.h>
*/

/** LWJGL-compatible ALC bindings (openal-soft) for the Switch / desktop builds. */
public class ALC10 {
    public static final int ALC_DEVICE_SPECIFIER = 0x1005;
    public static final int ALC_DEFAULT_DEVICE_SPECIFIER = 0x1004;

    public static long alcOpenDevice(String name) {
        return name == null ? alcOpenDefaultDevice0() : alcOpenDevice0(name);
    }

    public static long alcOpenDevice(ByteBuffer deviceName) {
        return alcOpenDefaultDevice0();
    }

    private static native long alcOpenDefaultDevice0(); /*
        return (jlong) (intptr_t) alcOpenDevice(NULL);
    */

    private static native long alcOpenDevice0(String name); /*
        return (jlong) (intptr_t) alcOpenDevice(name);
    */

    public static native boolean alcCloseDevice(long device); /*
        return alcCloseDevice((ALCdevice *) (intptr_t) device) == ALC_TRUE;
    */

    public static long alcCreateContext(long device, int[] attrList) {
        return attrList == null ? alcCreateContext0(device) : alcCreateContext1(device, attrList);
    }

    private static native long alcCreateContext0(long device); /*
        return (jlong) (intptr_t) alcCreateContext((ALCdevice *) (intptr_t) device, NULL);
    */

    private static native long alcCreateContext1(long device, int[] attrList); /*
        return (jlong) (intptr_t) alcCreateContext((ALCdevice *) (intptr_t) device, (const ALCint *) attrList);
    */

    public static native boolean alcMakeContextCurrent(long context); /*
        return alcMakeContextCurrent((ALCcontext *) (intptr_t) context) == ALC_TRUE;
    */

    public static native String alcGetString(long device, int param); /*
        const ALCchar *value = alcGetString((ALCdevice *) (intptr_t) device, param);
        return (jobject) stringFromNative(ctx, value ? value : "");
    */
}

package org.lwjgl.openal;

public class AL {
    public static ALCapabilities createCapabilities(ALCCapabilities caps) {
        // no capabilities probing: openal-soft / the software mixer support everything the engine uses
        return new ALCapabilities();
    }
}

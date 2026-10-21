package org.newdawn.slick.opengl;

import java.nio.ByteBuffer;

/**
 * Image data that can be packed into a shared texture atlas (xyz.znix.xftl.rendering.TextureAtlas,
 * Switch port). When isAtlasable() is true the decoder produced getGutteredImageData() instead of
 * the power-of-two getImageBufferData(): the image surrounded by a one-pixel copy of its own edge,
 * premultiplied like PreparedImageData, (width + 2) x (height + 2) RGBA at position 0. The gutter
 * gives linear filtering the same neighbours a standalone clamped texture would.
 */
public interface AtlasableImageData {
    /** Side of the atlas textures, in pixels. */
    int ATLAS_SIZE = 2048;

    /** Largest image area that goes into an atlas, in pixels (a sixteenth of an atlas). */
    int MAX_ATLAS_AREA = 512 * 512;

    boolean isAtlasable();

    ByteBuffer getGutteredImageData();
}

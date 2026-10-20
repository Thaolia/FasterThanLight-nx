package org.newdawn.slick.opengl;

/**
 * Marker for image data whose buffer is already premultiplied by alpha and whose power-of-two
 * padding already replicates the right column and bottom row, so TextureLoader skips those
 * per-pixel passes (a native decoder does them while writing the pixels).
 */
public interface PreparedImageData {
}

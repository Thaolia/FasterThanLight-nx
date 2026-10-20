package org.newdawn.slick.opengl;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;

/**
 * Pure-Java ImageData implementation: PNG files are decoded with the engine's modified PNGDecoder
 * (which handles FTL's indexed PNGs). Data is always produced as RGBA with power-of-two texture
 * dimensions, matching Slick's ImageIOImageData behaviour. Other formats are rejected.
 */
public class PNGImageData implements LoadableImageData {
    private int width;
    private int height;
    private int texWidth;
    private int texHeight;
    private boolean hasAlpha;
    private ByteBuffer imageData;

    @Override
    public void configureEdging(boolean edging) {
    }

    @Override
    public int getDepth() {
        return hasAlpha ? 32 : 24;
    }

    @Override
    public int getWidth() {
        return width;
    }

    @Override
    public int getHeight() {
        return height;
    }

    @Override
    public int getTexWidth() {
        return texWidth;
    }

    @Override
    public int getTexHeight() {
        return texHeight;
    }

    @Override
    public ByteBuffer getImageBufferData() {
        return imageData;
    }

    @Override
    public ByteBuffer loadImage(InputStream fis) throws IOException {
        return loadImage(fis, false, null);
    }

    @Override
    public ByteBuffer loadImage(InputStream fis, boolean flipped, int[] transparent) throws IOException {
        return loadImage(fis, flipped, false, transparent);
    }

    @Override
    public ByteBuffer loadImage(InputStream fis, boolean flipped, boolean forceAlpha, int[] transparent)
            throws IOException {
        PNGDecoder decoder = new PNGDecoder(fis);

        width = decoder.getWidth();
        height = decoder.getHeight();
        hasAlpha = decoder.hasAlpha() || decoder.decideTextureFormat(PNGDecoder.RGBA).isHasAlpha();

        // Decode into a tightly-packed RGBA buffer first
        ByteBuffer packed = ByteBuffer.allocateDirect(width * height * 4);
        decoder.decode(packed, width * 4, PNGDecoder.RGBA);
        packed.flip();

        fromPackedRgba(packed, width, height);

        if (forceAlpha && !hasAlpha) {
            hasAlpha = true;
            // Data is stored as RGBA bytes anyway; just fix up the reported depth
        }
        return imageData;
    }

    /**
     * Copies a tightly-packed width*height RGBA buffer into a power-of-two
     * padded buffer (transparent padding), as Slick does.
     */
    private void fromPackedRgba(ByteBuffer packed, int w, int h) {
        texWidth = InternalTextureLoader.get2Fold(w);
        texHeight = InternalTextureLoader.get2Fold(h);

        imageData = ByteBuffer.allocateDirect(texWidth * texHeight * 4);

        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                imageData.put(packed.get());
                imageData.put(packed.get());
                imageData.put(packed.get());
                imageData.put(packed.get());
            }
            // pad the rest of the row with transparent
            for (int x = w; x < texWidth; x++) {
                imageData.putInt(0);
            }
        }
        // remaining rows stay zero (transparent)

        imageData.flip();
    }
}

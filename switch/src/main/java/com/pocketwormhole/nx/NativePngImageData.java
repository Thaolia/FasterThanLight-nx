package com.pocketwormhole.nx;

import org.lwjgl.NativeBuffers;
import org.newdawn.slick.opengl.AtlasableImageData;
import org.newdawn.slick.opengl.InternalTextureLoader;
import org.newdawn.slick.opengl.LoadableImageData;
import org.newdawn.slick.opengl.PreparedImageData;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;

/*JNI
#include <cstdint>
#include <cstring>
#define STBI_NO_STDIO
#include "stb/stb_image.h"

// Writes w RGBA pixels with their colours premultiplied by alpha (what TextureLoader does in
// Java for other image data, same rounding).
static void premultiplyRow(uint8_t *dst, const uint8_t *src, int w) {
    for (int x = 0; x < w; x++) {
        unsigned a = src[x * 4 + 3];
        if (a == 255) {
            memcpy(dst + x * 4, src + x * 4, 4);
        } else {
            dst[x * 4] = (uint8_t) ((src[x * 4] * a + 127) / 255);
            dst[x * 4 + 1] = (uint8_t) ((src[x * 4 + 1] * a + 127) / 255);
            dst[x * 4 + 2] = (uint8_t) ((src[x * 4 + 2] * a + 127) / 255);
            dst[x * 4 + 3] = (uint8_t) a;
        }
    }
}
*/

/**
 * PNG decoding with stb_image instead of the engine's PNGDecoder. The transpiled Java decoder plus
 * the power-of-two padding copy (PNGImageData) and the premultiplication and edge-replication
 * passes (TextureLoader) ran per pixel through ByteBuffer calls and cost seconds per screen on the
 * Switch. The native decode writes the premultiplied, edge-replicated RGBA texture in one go:
 * either padded to a power of two (PreparedImageData tells TextureLoader to skip its passes) or,
 * for the images small enough for an atlas, with a one-pixel gutter (AtlasableImageData).
 */
public final class NativePngImageData implements LoadableImageData, PreparedImageData, AtlasableImageData {
    private int width;
    private int height;
    private int texWidth;
    private int texHeight;
    private boolean atlasable;
    private ByteBuffer imageData;

    @Override
    public void configureEdging(boolean edging) {
    }

    @Override
    public int getDepth() {
        return 32; // always RGBA, as PNGImageData reports after decoding to RGBA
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
        if (atlasable) {
            throw new IllegalStateException("Atlas image data: use getGutteredImageData()");
        }
        return imageData;
    }

    @Override
    public boolean isAtlasable() {
        return atlasable;
    }

    @Override
    public ByteBuffer getGutteredImageData() {
        if (!atlasable) {
            throw new IllegalStateException("Not atlas image data: use getImageBufferData()");
        }
        return imageData;
    }

    @Override
    public ByteBuffer loadImage(InputStream fis) throws IOException {
        return loadImage(fis, false, false, null);
    }

    @Override
    public ByteBuffer loadImage(InputStream fis, boolean flipped, int[] transparent) throws IOException {
        return loadImage(fis, flipped, false, transparent);
    }

    @Override
    public ByteBuffer loadImage(InputStream fis, boolean flipped, boolean forceAlpha, int[] transparent)
            throws IOException {
        // The engine never flips (TextureLoader passes false) nor uses a transparent colour key.
        if (flipped || transparent != null) {
            throw new IOException("NativePngImageData: flipped / colour-keyed loads are not supported");
        }
        byte[] png = readFully(fis);
        int[] size = new int[2];
        if (!info0(png, png.length, size)) {
            throw new IOException("Not a PNG, or unsupported: " + failure0());
        }
        width = size[0];
        height = size[1];
        texWidth = InternalTextureLoader.get2Fold(width);
        texHeight = InternalTextureLoader.get2Fold(height);
        atlasable = width + 2 <= AtlasableImageData.ATLAS_SIZE && height + 2 <= AtlasableImageData.ATLAS_SIZE
                && width * height <= AtlasableImageData.MAX_ATLAS_AREA;

        ByteBuffer buffer;
        boolean decoded;
        if (atlasable) {
            buffer = ByteBuffer.allocateDirect((width + 2) * (height + 2) * 4);
            decoded = decodeGuttered0(png, png.length, NativeBuffers.address(buffer), width, height);
        } else {
            buffer = ByteBuffer.allocateDirect(texWidth * texHeight * 4);
            decoded = decode0(png, png.length, NativeBuffers.address(buffer), width, height, texWidth, texHeight);
        }
        if (!decoded) {
            throw new IOException("PNG decode failed: " + failure0());
        }
        imageData = buffer;
        return imageData;
    }

    private static byte[] readFully(InputStream in) throws IOException {
        byte[] buf = new byte[64 * 1024];
        int len = 0;
        while (true) {
            if (len == buf.length) {
                buf = Arrays.copyOf(buf, buf.length * 2);
            }
            int n = in.read(buf, len, buf.length - len);
            if (n < 0) {
                break;
            }
            len += n;
        }
        return len == buf.length ? buf : Arrays.copyOf(buf, len);
    }

    /** Reads the dimensions without decoding. */
    private static native boolean info0(byte[] png, int len, int[] size); /*
        int w = 0, h = 0, comp = 0;
        if (!stbi_info_from_memory((const stbi_uc *) png, len, &w, &h, &comp))
            return false;
        size[0] = w;
        size[1] = h;
        return true;
    */

    /**
     * Decodes into a texWidth x texHeight RGBA buffer: colours premultiplied by alpha, the right
     * column and the bottom row replicated into the padding.
     */
    private static native boolean decode0(byte[] png, int len, long dst, int width, int height,
                                          int texWidth, int texHeight); /*
        int w = 0, h = 0, comp = 0;
        stbi_uc *pixels = stbi_load_from_memory((const stbi_uc *) png, len, &w, &h, &comp, 4);
        if (!pixels)
            return false;
        if (w != width || h != height) {
            stbi_image_free(pixels);
            return false;
        }
        auto out = (uint8_t *) (intptr_t) dst;
        for (int y = 0; y < h; y++) {
            uint8_t *row = out + (size_t) y * texWidth * 4;
            premultiplyRow(row, pixels + (size_t) y * w * 4, w);
            for (int x = w; x < texWidth; x++)
                memcpy(row + x * 4, row + (w - 1) * 4, 4);
        }
        for (int y = h; y < texHeight; y++)
            memcpy(out + (size_t) y * texWidth * 4, out + (size_t) (h - 1) * texWidth * 4, (size_t) texWidth * 4);
        stbi_image_free(pixels);
        return true;
    */

    /**
     * Decodes into a (width + 2) x (height + 2) RGBA buffer: the premultiplied image at (1, 1)
     * surrounded by a one-pixel copy of its own edge, the gutter of a texture atlas cell.
     */
    private static native boolean decodeGuttered0(byte[] png, int len, long dst, int width, int height); /*
        int w = 0, h = 0, comp = 0;
        stbi_uc *pixels = stbi_load_from_memory((const stbi_uc *) png, len, &w, &h, &comp, 4);
        if (!pixels)
            return false;
        if (w != width || h != height) {
            stbi_image_free(pixels);
            return false;
        }
        auto out = (uint8_t *) (intptr_t) dst;
        size_t stride = (size_t) (w + 2) * 4;
        for (int y = 0; y < h; y++) {
            uint8_t *row = out + (size_t) (y + 1) * stride + 4;
            premultiplyRow(row, pixels + (size_t) y * w * 4, w);
            memcpy(row - 4, row, 4);
            memcpy(row + (size_t) w * 4, row + (size_t) (w - 1) * 4, 4);
        }
        memcpy(out, out + stride, stride);
        memcpy(out + (size_t) (h + 1) * stride, out + (size_t) h * stride, stride);
        stbi_image_free(pixels);
        return true;
    */

    private static native String failure0(); /*
        const char *reason = stbi_failure_reason();
        return (jobject) stringFromNative(ctx, reason ? reason : "unknown");
    */
}

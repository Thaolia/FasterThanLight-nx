package com.pocketwormhole.nx;

import org.lwjgl.NativeBuffers;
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
*/

/**
 * PNG decoding with stb_image instead of the engine's PNGDecoder. The transpiled Java decoder plus
 * the power-of-two padding copy (PNGImageData) and the premultiplication and edge-replication
 * passes (TextureLoader) ran per pixel through ByteBuffer calls and cost seconds per screen on the
 * Switch. The native decode writes the padded, premultiplied, edge-replicated RGBA texture in one
 * go, and PreparedImageData tells TextureLoader to skip its passes.
 */
public final class NativePngImageData implements LoadableImageData, PreparedImageData {
    private int width;
    private int height;
    private int texWidth;
    private int texHeight;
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
        ByteBuffer buffer = ByteBuffer.allocateDirect(texWidth * texHeight * 4);
        if (!decode0(png, png.length, NativeBuffers.address(buffer), texWidth, texHeight)) {
            throw new IOException("PNG decode failed: " + failure0());
        }
        buffer.limit(texWidth * texHeight * 4);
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
     * column and the bottom row replicated into the padding (what TextureLoader does in Java for
     * other image data, same rounding).
     */
    private static native boolean decode0(byte[] png, int len, long dst, int texWidth, int texHeight); /*
        int w = 0, h = 0, comp = 0;
        stbi_uc *pixels = stbi_load_from_memory((const stbi_uc *) png, len, &w, &h, &comp, 4);
        if (!pixels)
            return false;
        auto out = (uint8_t *) (intptr_t) dst;
        for (int y = 0; y < h; y++) {
            const uint8_t *src = pixels + (size_t) y * w * 4;
            uint8_t *row = out + (size_t) y * texWidth * 4;
            for (int x = 0; x < w; x++) {
                unsigned a = src[x * 4 + 3];
                if (a == 255) {
                    memcpy(row + x * 4, src + x * 4, 4);
                } else {
                    row[x * 4] = (uint8_t) ((src[x * 4] * a + 127) / 255);
                    row[x * 4 + 1] = (uint8_t) ((src[x * 4 + 1] * a + 127) / 255);
                    row[x * 4 + 2] = (uint8_t) ((src[x * 4 + 2] * a + 127) / 255);
                    row[x * 4 + 3] = (uint8_t) a;
                }
            }
            for (int x = w; x < texWidth; x++)
                memcpy(row + x * 4, row + (w - 1) * 4, 4);
        }
        for (int y = h; y < texHeight; y++)
            memcpy(out + (size_t) y * texWidth * 4, out + (size_t) (h - 1) * texWidth * 4, (size_t) texWidth * 4);
        stbi_image_free(pixels);
        return true;
    */

    private static native String failure0(); /*
        const char *reason = stbi_failure_reason();
        return (jobject) stringFromNative(ctx, reason ? reason : "unknown");
    */
}

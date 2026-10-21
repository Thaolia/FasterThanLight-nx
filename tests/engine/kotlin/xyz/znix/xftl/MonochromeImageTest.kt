package xyz.znix.xftl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.newdawn.slick.opengl.AtlasableImageData
import java.nio.ByteBuffer

/**
 * The font glyph sheets (docs/PORTING_NOTES.md): small ones become atlas cells, premultiplied
 * with a replicated-edge gutter; huge ones keep the straight-alpha RGBA layout.
 */
class MonochromeImageTest {
    private fun px(buf: ByteBuffer, stride: Int, x: Int, y: Int): List<Int> =
        (0 until 4).map { buf.get((y * stride + x) * 4 + it).toInt() and 0xFF }

    @Test
    fun smallSheetIsGutteredAndPremultiplied() {
        val alpha = byteArrayOf(10, 20, 30, 40, 50, 60)
        val img = MonochromeImage(3, 2, alpha)
        assertTrue(img.isAtlasable)

        val buf = img.gutteredImageData
        assertEquals(5 * 4 * 4, buf.remaining())

        // Interior: white premultiplied by the sheet's alpha is (a, a, a, a).
        assertEquals(listOf(10, 10, 10, 10), px(buf, 5, 1, 1))
        assertEquals(listOf(60, 60, 60, 60), px(buf, 5, 3, 2))

        // Gutter: a copy of the nearest edge pixel, corners included.
        assertEquals(listOf(10, 10, 10, 10), px(buf, 5, 0, 0))
        assertEquals(listOf(20, 20, 20, 20), px(buf, 5, 2, 0))
        assertEquals(listOf(30, 30, 30, 30), px(buf, 5, 4, 1))
        assertEquals(listOf(40, 40, 40, 40), px(buf, 5, 0, 3))
        assertEquals(listOf(60, 60, 60, 60), px(buf, 5, 4, 3))
    }

    @Test
    fun hugeSheetKeepsStraightAlpha() {
        val w = AtlasableImageData.ATLAS_SIZE - 1
        val img = MonochromeImage(w, 1, ByteArray(w) { 7 })
        assertFalse(img.isAtlasable)

        val buf = img.imageBufferData
        assertEquals(w * 4, buf.remaining())
        assertEquals(listOf(255, 255, 255, 7), px(buf, w, 5, 0))
    }
}

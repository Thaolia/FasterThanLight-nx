package com.pocketwormhole.l10n

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class SmallPartsTest {
    @Test
    fun tokenCheckComparesArgumentsOnly() {
        assertTrue(TokenCheck.sameArguments("\\1 of \\2", "\\2 sur \\1"))
        assertFalse(TokenCheck.sameArguments("\\1 of \\2", "\\1"))
        assertFalse(TokenCheck.sameArguments("\\1", "\\1 \\1"))
        assertTrue(TokenCheck.sameArguments("a\\nb", "a b"))
    }

    @Test
    fun keyFilterParsesExactKeysPatternsAndSections() {
        val filters = KeyFilter.parse(listOf("# c", "[one]", "a", "re:b_.+", "", "[two]", "z"))

        assertTrue(filters.getValue("one").accepts("a"))
        assertTrue(filters.getValue("one").accepts("b_x"))
        assertFalse(filters.getValue("one").accepts("zb_x"))
        assertFalse(filters.getValue("one").accepts("z"))
        assertTrue(filters.getValue("two").accepts("z"))
    }

    @Test
    fun codepointsReadsAFontGlyphTable() {
        val glyphSize = 16
        val offset = 16
        val buf = ByteBuffer.allocate(offset + 2 * glyphSize)
        buf.put("FONT".toByteArray()).put(1).put(10).put(8).put(0)
        buf.putInt(offset).putShort(2).putShort(glyphSize.toShort())
        buf.position(offset).putInt('e'.code)
        buf.position(offset + glyphSize).putInt(0x00E9)

        assertEquals(setOf('e', 'é'), GlyphPolicy.codepoints(buf.array()))
    }

    @Test
    fun glyphPolicyKeepsLayoutCharacters() {
        val policy = GlyphPolicy(setOf('a'))
        assertTrue(policy.supports('\n'))
        assertFalse(policy.supports('b'))
    }
}

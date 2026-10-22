package com.pocketwormhole.l10n

import xyz.znix.xftl.VanillaDatafile
import java.nio.ByteBuffer

/**
 * The game draws text from the bitmap fonts of ftl.dat and shows a '?' for any character a font
 * lacks. French fits (é è à ç œ « » and the no-break space are in every font), but the usual
 * typographic punctuation (’ … – —, narrow no-break spaces) is in none of them: replace it
 * instead of shipping question marks.
 */
class GlyphPolicy(private val covered: Set<Char>) {
    fun supports(c: Char): Boolean = c in covered || c in LAYOUT_CHARS

    /** [text] with the unsupported characters replaced; what could not be replaced is counted. */
    fun apply(text: String, report: FileReport): String {
        val out = StringBuilder(text.length)
        for (c in text) {
            if (supports(c)) {
                out.append(c)
                continue
            }
            val substitute = SUBSTITUTES[c]
            if (substitute != null) {
                out.append(substitute)
                report.substituted[c] = (report.substituted[c] ?: 0) + 1
            } else {
                out.append(c)
                report.uncovered[c] = (report.uncovered[c] ?: 0) + 1
            }
        }
        return out.toString()
    }

    companion object {
        /**
         * The fonts that draw the dialogue body, the tooltips and their numbers. A string may end up
         * in any of them, so only the characters present in all of them are safe.
         */
        val FONTS = listOf("JustinFont11Bold", "JustinFont10", "HL1", "HL2")

        private val LAYOUT_CHARS = setOf('\n', '\r', '\t')

        private val SUBSTITUTES: Map<Char, String> = mapOf(
            '\u2018' to "'", '\u2019' to "'", '\u02BC' to "'",
            '\u201C' to "\"", '\u201D' to "\"",
            '\u2026' to "...",
            '\u2013' to "-", '\u2014' to "-", '\u2212' to "-",
            // Fixed-width spaces fall back to the no-break space, which every font has
            '\u202F' to "\u00A0", '\u2009' to "\u00A0", '\u200A' to "\u00A0",
            '\u2007' to "\u00A0", '\u2008' to "\u00A0",
            '\u2002' to " ", '\u2003' to " ",
        )

        private val misdecoded = Regex("[\u00C3\u00C2][\u0080-\u00BF]")

        /** UTF-8 text read as Latin-1 leaves 'Ã' or 'Â' followed by a continuation character. */
        fun looksMisdecoded(text: String): Boolean = text.contains('\uFFFD') || misdecoded.containsMatchIn(text)

        fun fromDatafile(vanilla: VanillaDatafile): GlyphPolicy {
            val sets = FONTS.map { name -> codepoints(vanilla.read(vanilla["fonts/$name.font"])) }
            return GlyphPolicy(sets.reduce { a, b -> a intersect b })
        }

        /** The glyph table of a FONT file, the way `SILFontLoader` reads it (big-endian). */
        fun codepoints(font: ByteArray): Set<Char> {
            check(font.size > HEADER_SIZE && String(font, 0, 4, Charsets.US_ASCII) == "FONT") { "Not a FONT file" }
            val buf = ByteBuffer.wrap(font)
            val offset = buf.getInt(8)
            val count = buf.getShort(12).toInt() and 0xFFFF
            val size = buf.getShort(14).toInt() and 0xFFFF
            check(size >= 4 && offset + count.toLong() * size <= font.size) { "Truncated FONT glyph table" }

            val chars = HashSet<Char>(count)
            for (i in 0 until count) {
                val code = buf.getInt(offset + i * size)
                if (code in 0..0xFFFF) chars.add(code.toChar())
            }
            return chars
        }

        private const val HEADER_SIZE = 16
    }
}

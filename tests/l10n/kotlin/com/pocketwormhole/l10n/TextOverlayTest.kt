package com.pocketwormhole.l10n

import org.jdom2.Document
import org.jdom2.input.SAXBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader

/** The text overlay on in-memory documents: no ftl.dat needed. */
class TextOverlayTest {
    private val glyphs = GlyphPolicy(('\u0020'..'\u007E').toSet() + "éèàçœ«»\u00A0".toSet())

    private fun doc(xml: String): Document = SAXBuilder().build(StringReader(xml))

    private fun Document.texts(): List<String> = rootElement.children.map { it.textTrim }

    @Test
    fun keyedTranslatesMatchingKeysAndKeepsTheRest() {
        val vanilla = doc("<FTL><text name=\"a\">Hull</text><text name=\"b\">Fuel</text><text name=\"c\">Scrap</text></FTL>")
        val source = doc("<FTL><text name=\"a\">Coque</text><text name=\"c\">Ferraille</text><text name=\"z\">Orphelin</text></FTL>")
        val report = FileReport("t")

        TextOverlay.keyed(vanilla, source, null, glyphs, report)

        assertEquals(listOf("Coque", "Fuel", "Ferraille"), vanilla.texts())
        assertEquals(2, report.translated)
        assertEquals(1, report.missing)
    }

    @Test
    fun keyedHonoursTheFilter() {
        val vanilla = doc("<FTL><text name=\"jump_button\">Jump</text><text name=\"store_tab_buy\">BUY</text></FTL>")
        val source = doc("<FTL><text name=\"jump_button\">Saut</text><text name=\"store_tab_buy\">ACHETER</text></FTL>")
        val report = FileReport("t")

        TextOverlay.keyed(vanilla, source, KeyFilter(setOf("jump_button"), emptyList()), glyphs, report)

        assertEquals(listOf("Saut", "BUY"), vanilla.texts())
        assertEquals(1, report.excluded)
    }

    @Test
    fun keyedRejectsAChangedPlaceholder() {
        val vanilla = doc("<FTL><text name=\"a\">Press \\1 to \\2</text></FTL>")
        val source = doc("<FTL><text name=\"a\">Appuyez sur \\1</text></FTL>")
        val report = FileReport("t")

        TextOverlay.keyed(vanilla, source, null, glyphs, report)

        assertEquals(listOf("Press \\1 to \\2"), vanilla.texts())
        assertEquals(listOf("a"), report.tokenMismatch)
    }

    @Test
    fun keyedAllowsReorderedPlaceholdersAndDifferentLineBreaks() {
        val vanilla = doc("<FTL><text name=\"a\">Press \\1\\nto \\2</text></FTL>")
        val source = doc("<FTL><text name=\"a\">\\2 : appuyez sur \\1</text></FTL>")
        val report = FileReport("t")

        TextOverlay.keyed(vanilla, source, null, glyphs, report)

        assertEquals(listOf("\\2 : appuyez sur \\1"), vanilla.texts())
    }

    @Test
    fun keyedComposesAccentsAndReplacesMissingGlyphs() {
        val vanilla = doc("<FTL><text name=\"a\">Hull</text></FTL>")
        // e + combining acute, a curly apostrophe, an ellipsis and a narrow no-break space
        val source = doc("<FTL><text name=\"a\">Ente\u0301 l\u2019ho\u202F!\u2026</text></FTL>")
        val report = FileReport("t")

        TextOverlay.keyed(vanilla, source, null, glyphs, report)

        assertEquals(listOf("Ent\u00E9 l'ho\u00A0!..."), vanilla.texts())
        assertEquals(3, report.substituted.values.sum())
        assertTrue(report.uncovered.isEmpty())
    }

    @Test
    fun keyedReportsAnUnreplaceableGlyph() {
        val vanilla = doc("<FTL><text name=\"a\">Hull</text></FTL>")
        val source = doc("<FTL><text name=\"a\">\u2605 Coque</text></FTL>")
        val report = FileReport("t")

        TextOverlay.keyed(vanilla, source, null, glyphs, report)

        assertEquals(1, report.uncovered['\u2605'])
    }

    @Test
    fun keyedFlagsMojibake() {
        val vanilla = doc("<FTL><text name=\"a\">Hull</text></FTL>")
        val source = doc("<FTL><text name=\"a\">Coque \u00C3\u00A9</text></FTL>")
        val report = FileReport("t")

        TextOverlay.keyed(vanilla, source, null, glyphs, report)

        assertEquals(listOf("a"), report.suspectEncoding)
    }

    @Test
    fun inlineTranslatesLiteralsOnlyWhenTheStructureMatches() {
        val vanilla = doc(
            "<FTL>" +
                    "<event name=\"A\"><text>Hello</text><choice><text>Leave</text></choice></event>" +
                    "<event name=\"B\"><text id=\"key\"/><text>Bye</text></event>" +
                    "<event name=\"C\"><text>Stay</text></event>" +
                    "</FTL>"
        )
        val source = doc(
            "<FTL>" +
                    "<event name=\"A\"><text>Bonjour</text><choice><text>Partir</text></choice></event>" +
                    "<event name=\"B\"><text id=\"key\"/><text>Au revoir</text></event>" +
                    "<event name=\"C\"><text>Rester</text><extra/></event>" +
                    "</FTL>"
        )
        val report = FileReport("t")

        TextOverlay.inline(vanilla, source, glyphs, report)

        val texts = vanilla.rootElement.getChildren("event").map { e -> e.getChildren("text").map { it.textTrim } }
        assertEquals(listOf("Bonjour"), texts[0])
        assertEquals(listOf("", "Au revoir"), texts[1])
        assertEquals(listOf("Stay"), texts[2])
        assertEquals(3, report.translated)
        assertEquals(listOf("event|C#0"), report.structureMismatch)
    }

    @Test
    fun inlineSeparatesRepeatedNames() {
        val vanilla = doc("<FTL><event name=\"A\"><text>One</text></event><event name=\"A\"><text>Two</text></event></FTL>")
        val source = doc("<FTL><event name=\"A\"><text>Un</text></event><event name=\"A\"><text>Deux</text></event></FTL>")

        TextOverlay.inline(vanilla, source, glyphs, FileReport("t"))

        assertEquals(listOf("Un", "Deux"), vanilla.rootElement.children.map { it.getChildText("text") })
    }

    @Test
    fun serializedXmlIsAsciiWithNumericReferences() {
        val document = doc("<FTL><text name=\"a\">Hull</text></FTL>")
        document.rootElement.getChild("text").text = "Coque \u00E9\u0153 \u00AB x \u00BB & <"

        val bytes = TranslationPipeline.serialize(document)

        assertTrue(bytes.all { it >= 0 })
        val back = SAXBuilder().build(bytes.inputStream())
        assertEquals("Coque \u00E9\u0153 \u00AB x \u00BB & <", back.rootElement.getChildText("text"))
    }
}

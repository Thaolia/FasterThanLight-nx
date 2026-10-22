package com.pocketwormhole.l10n

import org.jdom2.Document
import org.jdom2.input.SAXBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader

/** Event texts that the AE refers to by key, taken from French written in place. */
class EventAlignerTest {
    private val glyphs = GlyphPolicy(('\u0020'..'\u007E').toSet() + "\u00E9\u00E8\u00E0".toSet())
    private val english = mapOf("k_text" to "Hello \\1", "k_choice" to "Leave", "k_plain" to "Plain")
    private val report = FileReport("t")
    private val emitted = LinkedHashMap<String, String>()

    private fun doc(xml: String): Document = SAXBuilder().build(StringReader(xml))

    private fun align(vanilla: Document, legacy: Document) =
        EventAligner.align(vanilla, legacy, { english[it] }, glyphs, report) { key, text -> emitted[key] = text }

    @Test
    fun keysAreEmittedAndLiteralsReplacedInPlace() {
        val vanilla = doc(
            "<FTL><event name=\"A\"><text id=\"k_text\"/></event>" +
                    "<event name=\"B\"><text>Bye</text><choice><text id=\"k_choice\"/><event><text>Inner</text></event></choice></event></FTL>"
        )
        val legacy = doc(
            "<wrapper><event name=\"A\"><text>Bonjour \\1</text><choice><text>Continuer...</text><event/></choice></event>" +
                    "<event name=\"B\"><text>Au revoir</text><choice><text>Partir</text><event><text>Dedans</text></event></choice></event></wrapper>"
        )

        align(vanilla, legacy)

        assertEquals(mapOf("k_text" to "Bonjour \\1", "k_choice" to "Partir"), emitted)
        val b = vanilla.rootElement.getChildren("event")[1]
        assertEquals("Au revoir", b.getChildText("text"))
        assertEquals("Dedans", b.getChild("choice").getChild("event").getChildText("text"))
        assertEquals(2, report.translated)
        assertTrue(report.unmatched.isEmpty())
    }

    @Test
    fun aGroupOfAnotherSizeIsLeftInEnglishButTheRestIsKept() {
        val vanilla = doc("<FTL><event name=\"A\"><text id=\"k_plain\"/><choice><text>One</text></choice><choice><text>Two</text></choice></event></FTL>")
        val legacy = doc("<wrapper><event name=\"A\"><text>Simple</text><choice><text>Un</text><event><text>x</text></event></choice></event></wrapper>")

        align(vanilla, legacy)

        assertEquals(mapOf("k_plain" to "Simple"), emitted)
        assertEquals(listOf("event|A#0/choice"), report.unmatched)
        assertEquals("One", vanilla.rootElement.getChild("event").getChildren("choice")[0].getChildText("text"))
    }

    @Test
    fun aSurplusChoiceThatDoesMoreThanContinueIsNotIgnored() {
        val vanilla = doc("<FTL><event name=\"A\"><text id=\"k_plain\"/></event></FTL>")
        val legacy = doc("<wrapper><event name=\"A\"><text>Simple</text><choice><text>Fight</text><event><text>real</text></event></choice></event></wrapper>")

        align(vanilla, legacy)

        assertEquals(listOf("event|A#0/choice"), report.unmatched)
    }

    @Test
    fun placeholdersAreChecked() {
        val vanilla = doc("<FTL><event name=\"A\"><text id=\"k_text\"/></event></FTL>")
        val legacy = doc("<wrapper><event name=\"A\"><text>Bonjour</text></event></wrapper>")

        align(vanilla, legacy)

        assertTrue(emitted.isEmpty())
        assertEquals(listOf("k_text"), report.tokenMismatch)
    }

    @Test
    fun missingEventsUnknownKeysAndReferencesAreLeftAlone() {
        val vanilla = doc(
            "<FTL><event name=\"GONE\"><text id=\"k_plain\"/></event>" +
                    "<event name=\"A\"><text id=\"nowhere\"/></event>" +
                    "<event name=\"L\"><text load=\"SOME_LIST\"/></event></FTL>"
        )
        val legacy = doc("<wrapper><event name=\"A\"><text>x</text></event><event name=\"L\"><text>y</text></event></wrapper>")

        align(vanilla, legacy)

        assertTrue(emitted.isEmpty())
        assertEquals(listOf("event|GONE#0", "event|A#0[0]: unknown key nowhere"), report.unmatched)
    }

    @Test
    fun aTranslationThatDoesNotGiveALiteralIsMissing() {
        val vanilla = doc("<FTL><event name=\"A\"><text id=\"k_plain\"/></event></FTL>")
        val legacy = doc("<wrapper><event name=\"A\"><text id=\"other\"/></event></wrapper>")

        align(vanilla, legacy)

        assertTrue(emitted.isEmpty())
        assertEquals(1, report.missing)
    }

    @Test
    fun textListsAreMatchedByPosition() {
        val vanilla = doc("<FTL><textList name=\"T\"><text id=\"k_plain\"/><text>Two</text></textList></FTL>")
        val legacy = doc("<wrapper><textList name=\"T\"><text>Un</text><text>Deux</text></textList></wrapper>")

        align(vanilla, legacy)

        assertEquals(mapOf("k_plain" to "Un"), emitted)
        assertEquals("Deux", vanilla.rootElement.getChild("textList").getChildren("text")[1].text)
    }
}

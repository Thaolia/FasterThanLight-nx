package com.pocketwormhole.l10n

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reading what a translation made for the original FTL looks like: no ftl.dat needed. */
class LegacyXmlTest {
    @Test
    fun decodesWindows1252AndUtf8() {
        val latin = byteArrayOf('d'.code.toByte(), 0xE9.toByte(), 0x92.toByte(), 's'.code.toByte())
        assertEquals("dé\u2019s", LegacyXml.decode(latin))

        val utf8 = "dés".toByteArray(Charsets.UTF_8)
        assertEquals("dés", LegacyXml.decode(utf8))
        assertEquals("dés", LegacyXml.decode(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + utf8))
    }

    @Test
    fun aDeclaredEncodingWins() {
        val xml = "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?><a>é</a>".toByteArray(Charsets.ISO_8859_1)
        assertTrue(LegacyXml.decode(xml).endsWith("<a>é</a>"))
    }

    @Test
    fun tellsUtf8FromOtherCharsets() {
        assertTrue(LegacyXml.isUtf8("dés".toByteArray(Charsets.UTF_8)))
        assertFalse(LegacyXml.isUtf8("dés".toByteArray(Charsets.ISO_8859_1)))
    }

    @Test
    fun parsesTheLooseXmlOfOldMods() {
        val raw = "<?xml version=\"1.0\"?>\r\n<!-- note --->\r\n<FTL>\r\n" +
                "<event name=\"A\"><text>Rock & roll</text><choice req=\"x\" hidden=\"true\" hidden=\"true\"/></event>\r\n" +
                "<event name=\"B\"><text>Deux</text></event>\r\n</FTL>"

        val doc = LegacyXml.parse(raw, "test")

        val events = doc.rootElement.getChildren("event")
        assertEquals(2, events.size)
        assertEquals("Rock & roll", events[0].getChildText("text"))
        assertEquals("true", events[0].getChild("choice").getAttributeValue("hidden"))
    }

    @Test
    fun refusesWhatRepairsCannotFix() {
        val failure = runCatching { LegacyXml.parse("<event><text>unclosed</event>", "broken.xml") }
        assertTrue(failure.exceptionOrNull()!!.message!!.contains("broken.xml"))
    }

    @Test
    fun tooltipsBecomeKeys() {
        val doc = LegacyXml.tooltips(LegacyXml.parse("<oxygen>Oxygène: air.</oxygen><doors> Portes </doors>", "t"))

        val texts = doc.rootElement.getChildren("text").associate { it.getAttributeValue("name") to it.text }
        assertEquals(mapOf("tooltip_oxygen" to "Oxygène: air.", "tooltip_doors" to "Portes"), texts)
    }

    @Test
    fun blueprintDescriptionsBecomeKeysAndNamesAreLeftAlone() {
        val doc = LegacyXml.blueprints(
            LegacyXml.parse(
                "<weaponBlueprint name=\"LASER\"><title>Laser</title><desc>Un laser.</desc><tooltip>Info</tooltip></weaponBlueprint>" +
                        "<augBlueprint name=\"ARMOR\"><title>Blindage</title><desc>Protege.</desc></augBlueprint>" +
                        "<otherThing name=\"X\"><desc>ignored</desc></otherThing>", "b"
            )
        )

        val keys = doc.rootElement.getChildren("text").associate { it.getAttributeValue("name") to it.text }
        assertEquals(
            mapOf("weapon_LASER_desc" to "Un laser.", "weapon_LASER_tooltip" to "Info", "aug_ARMOR_desc" to "Protege."),
            keys
        )
    }

    @Test
    fun starsBecomePlaceholdersInOrder() {
        assertEquals("Raccourci: \\1", LegacyXml.starsToArguments("Hotkey: \\1", "Raccourci:*"))
        assertEquals("Vendu avec un \\1", LegacyXml.starsToArguments("Purchase comes with free \\1", "Vendu avec un*"))
        assertEquals("A \\1 et B \\2", LegacyXml.starsToArguments("a \\1 and b \\2", "A * et B *"))
    }

    @Test
    fun starsAreLeftWhenTheyDoNotMatch() {
        assertEquals("Niveau*", LegacyXml.starsToArguments("Level \\1: \\2", "Niveau*"))
        assertEquals("a * b", LegacyXml.starsToArguments("no placeholder", "a * b"))
        assertEquals("déjà \\1 *", LegacyXml.starsToArguments("x \\1", "déjà \\1 *"))
    }
}

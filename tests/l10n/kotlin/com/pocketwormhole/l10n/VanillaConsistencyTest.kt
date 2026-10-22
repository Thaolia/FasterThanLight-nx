package com.pocketwormhole.l10n

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.znix.xftl.VanillaDatafile
import java.io.File

/** The static lists of this module against the engine and the real ftl.dat. */
class VanillaConsistencyTest {
    @Test
    fun eventFilesMatchTheEngineList() {
        val source = File(System.getProperty("engine.src"), "xyz/znix/xftl/sector/EventManager.kt").readText()
        val block = source.substringAfter("private val FILE_NAMES = listOf(").substringBefore(")")
        val live = block.lines().map { it.substringBefore("//") }.joinToString("\n")
        val names = Regex("\"([^\"]+)\"").findAll(live).map { it.groupValues[1] }.toList()

        assertEquals(names, TranslationPipeline.EVENT_FILES)
    }

    @Test
    fun everyAllowlistedKeyExistsInFtlDat() {
        val vanilla = VanillaDatafile(VanillaData.datFile())
        val filters = KeyFilter.load()

        for ((section, filter) in filters) {
            val keys = VanillaData.document(vanilla, "data/$section.xml").rootElement
                .getChildren("text").mapNotNull { it.getAttributeValue("name") }.toSet()

            val missing = filter.exact - keys
            assertTrue("[$section] keys absent from ftl.dat: $missing", missing.isEmpty())
            for (pattern in filter.patterns) {
                assertTrue("[$section] pattern $pattern matches nothing", keys.any { pattern.matches(it) })
            }
        }
    }

    @Test
    fun gameFontsCoverFrenchButNotTypographicPunctuation() {
        val vanilla = VanillaDatafile(VanillaData.datFile())
        val glyphs = GlyphPolicy.fromDatafile(vanilla)

        for (c in "éèàçùôâêîûœŒ«»\u00A0") {
            assertTrue("U+%04X should be drawable".format(c.code), glyphs.supports(c))
        }
        for (c in "\u2019\u2026\u2013\u2014\u202F") {
            assertTrue("U+%04X should be missing, the policy must replace it".format(c.code), !glyphs.supports(c))
        }
    }
}

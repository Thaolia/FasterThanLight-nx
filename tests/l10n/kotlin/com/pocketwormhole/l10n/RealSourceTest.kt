package com.pocketwormhole.l10n

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * The community translation the project was built for (translation sources are never committed:
 * the test is skipped unless Traduction_FR_v1.0.ftl is in l10n/sources/).
 */
class RealSourceTest {
    @Test
    fun buildsAndVerifiesTheFrenchCommunityTranslation() {
        val dat = VanillaData.datFile()
        val source = File(System.getProperty("l10n.sources") ?: "", "Traduction_FR_v1.0.ftl")
        assumeTrue("no translation source at $source", source.isFile)

        val work = Files.createTempDirectory("wormhole-l10n-real").toFile()
        try {
            val out = File(work, "translate_fr.ftl")

            val report = withHeadlessPlatform { TranslationPipeline(dat).build(listOf(source), out) }

            // Nearly all of the 3,298 event texts and the 64 tooltips; the rest is AE-only text
            assertTrue(report.render(), report.file("data/text_events.xml").translated > 3000)
            assertTrue(report.render(), report.file("data/text_tooltips.xml").translated > 50)
            val result = withHeadlessPlatform { Verifier.verify(dat, out) }
            assertEquals(result.summary, emptyList<String>(), result.problems)
        } finally {
            work.deleteRecursively()
        }
    }
}

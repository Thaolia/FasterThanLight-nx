package com.pocketwormhole.l10n

import org.jdom2.Document
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import xyz.znix.xftl.Datafile
import xyz.znix.xftl.Translator
import xyz.znix.xftl.VanillaDatafile
import xyz.znix.xftl.modding.SlipstreamZipMod
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * The whole pipeline on the real ftl.dat, with a small synthetic "community translation" shaped the
 * way real ones are: whole data files replaced inside a Slipstream zip. The synthetic source also
 * carries the traps a real one has (a lost placeholder, a decomposed accent, typographic
 * punctuation, an event restructured for another game version).
 */
class PipelineTest {
    private lateinit var work: File
    private lateinit var dat: File
    private lateinit var vanilla: VanillaDatafile

    @Before
    fun setUp() {
        dat = VanillaData.datFile()
        vanilla = VanillaDatafile(dat)
        work = Files.createTempDirectory("wormhole-l10n-test").toFile()
    }

    @After
    fun tearDown() {
        if (this::work.isInitialized) work.deleteRecursively()
    }

    private fun setText(doc: Document, key: String, value: String) {
        val e = doc.rootElement.getChildren("text").first { it.getAttributeValue("name") == key }
        e.text = value
    }

    private fun writeSource(): File {
        val zip = File(work, "source.ftl")
        ZipOutputStream(zip.outputStream()).use { out ->
            fun put(path: String, doc: Document) {
                out.putNextEntry(ZipEntry(path))
                out.write(org.jdom2.output.XMLOutputter().outputString(doc).toByteArray(Charsets.UTF_8))
                out.closeEntry()
            }

            val tooltips = VanillaData.document(vanilla, "data/text_tooltips.xml")
            setText(tooltips, "tooltip_hull", "Intégrité de la coque\u2019")
            setText(tooltips, "tooltip_oxygen", "Oxyge\u0300ne")
            setText(tooltips, "tooltip_autofire", "Tir automatique sans variables")
            put("data/text_tooltips.xml", tooltips)

            val misc = VanillaData.document(vanilla, "data/text_misc.xml")
            setText(misc, "jump_button", "Ouvre la carte pour choisir où sauter.\\nRaccourci\u00A0: \\1")
            setText(misc, "store_tab_buy", "ACHETER")
            put("data/text_misc.xml", misc)

            val events = VanillaData.document(vanilla, "data/events.xml")
            val holders = events.rootElement.children.filter { VanillaData.inlineTexts(it).isNotEmpty() }
            VanillaData.inlineTexts(holders[0]).forEach { it.text = "Texte français" }
            holders[1].addContent(org.jdom2.Element("addedForAnotherVersion"))
            VanillaData.inlineTexts(holders[1]).forEach { it.text = "Ne doit pas passer" }
            put("data/events.xml", events)

            // A font of the community pack: not ours to ship
            out.putNextEntry(ZipEntry("fonts/JustinFont11Bold.font"))
            out.write(byteArrayOf(1, 2, 3))
            out.closeEntry()
        }
        return zip
    }

    @Test
    fun buildsAModThatTheEngineLoadsAndVerifies() {
        val out = File(work, "translate_xx.ftl")

        val report = withHeadlessPlatform { TranslationPipeline(dat).build(listOf(writeSource()), out) }

        val tooltips = report.file("data/text_tooltips.xml")
        assertEquals(2, tooltips.translated)
        assertEquals(listOf("tooltip_autofire"), tooltips.tokenMismatch)
        assertEquals(1, report.file("data/text_misc.xml").translated)
        assertTrue("menu labels must stay out of scope", report.file("data/text_misc.xml").excluded > 100)
        assertTrue(report.file("data/text_events.xml").untouched)
        assertTrue(report.file("data/events.xml").translated > 0)
        assertEquals(1, report.file("data/events.xml").structureMismatch.size)

        ZipFile(out).use { zip ->
            val names = zip.entries().toList().map { it.name }.sorted()
            assertEquals(
                listOf(
                    "data/events.xml.rawclobber",
                    "data/text_misc.xml.rawclobber",
                    "data/text_tooltips.xml.rawclobber",
                ),
                names
            )
            for (entry in zip.entries()) {
                assertTrue(entry.name, zip.getInputStream(entry).readBytes().all { it >= 0 })
            }
        }

        val result = withHeadlessPlatform { Verifier.verify(dat, out) }
        assertEquals(result.summary, emptyList<String>(), result.problems)
        assertTrue("a mostly untranslated mod must say which events stay English", result.englishLeft.isNotEmpty())

        withHeadlessPlatform {
            val mod = SlipstreamZipMod(out)
            val tr = Translator(Datafile(vanilla, listOf(mod)), "en")
            val en = Translator(Datafile(vanilla, emptyList()), "en")
            mod.close()

            assertEquals("Intégrité de la coque'", tr["tooltip_hull"])
            assertEquals("Oxygène", tr["tooltip_oxygen"])
            assertEquals(en["tooltip_autofire"], tr["tooltip_autofire"])
            assertEquals("Ouvre la carte pour choisir où sauter.\nRaccourci\u00A0: \\1", tr["jump_button"])
            assertEquals(en["store_tab_buy"], tr["store_tab_buy"])
            assertNotEquals(en["tooltip_hull"], tr["tooltip_hull"])
        }
    }

    /**
     * What a translation of the original FTL looks like: other file names, one tag per tooltip, `*`
     * for the placeholders, the French written in the events, ISO-8859-1 with CRLF line ends.
     */
    @Test
    fun buildsFromATranslationMadeForTheOriginalFtl() {
        val english = VanillaData.document(vanilla, "data/text_events.xml").rootElement.getChildren("text")
            .associate { it.getAttributeValue("name") to it.textTrim }
        // An event that is a single keyed text, with no placeholder to get right
        val event = VanillaData.document(vanilla, "data/events.xml").rootElement.getChildren("event").first {
            val id = it.getChild("text")?.getAttributeValue("id")
            it.getAttributeValue("name") != null && it.children.size == 1 && id != null && english[id]?.contains('\\') == false
        }
        val name = event.getAttributeValue("name")
        val key = event.getChild("text").getAttributeValue("id")

        val source = File(work, "legacy.ftl")
        ZipOutputStream(source.outputStream()).use { out ->
            fun put(path: String, text: String) {
                out.putNextEntry(ZipEntry(path))
                out.write(text.toByteArray(Charsets.ISO_8859_1))
                out.closeEntry()
            }
            put("data/tooltips.xml", "<!-- old -->\r\n<hull>Intégrité de la coque</hull>\r\n")
            put("data/misc.xml", "<text name=\"jump_button\">Ouvre la carte.\\nRaccourci:*</text>\r\n")
            put("data/events.xml", "<event name=\"$name\"><text>Un événement à é</text><choice><text>Continuer...</text><event/></choice></event>\r\n")
        }
        val out = File(work, "translate_xx.ftl")

        val report = withHeadlessPlatform { TranslationPipeline(dat).build(listOf(source), out) }

        assertEquals(1, report.file("data/text_tooltips.xml").translated)
        assertEquals(1, report.file("data/text_misc.xml").translated)
        assertTrue(report.file("data/text_events.xml").written)
        val result = withHeadlessPlatform { Verifier.verify(dat, out) }
        assertEquals(result.summary, emptyList<String>(), result.problems)

        withHeadlessPlatform {
            val mod = SlipstreamZipMod(out)
            val tr = Translator(Datafile(vanilla, listOf(mod)), "en")
            mod.close()

            assertEquals("Un événement à é", tr[key])
            assertEquals("Intégrité de la coque", tr["tooltip_hull"])
            assertEquals("Ouvre la carte.\nRaccourci: \\1", tr["jump_button"])
        }
    }

    @Test
    fun buildIsByteIdenticalBetweenRuns() {
        val source = writeSource()
        val a = File(work, "a.ftl")
        val b = File(work, "b.ftl")

        withHeadlessPlatform { TranslationPipeline(dat).build(listOf(source), a) }
        withHeadlessPlatform { TranslationPipeline(dat).build(listOf(source), b) }

        assertTrue(a.readBytes().contentEquals(b.readBytes()))
    }

    @Test
    fun refusesASourceThatChangesNothingInScope() {
        val empty = File(work, "empty.ftl")
        ZipOutputStream(empty.outputStream()).use { it.putNextEntry(ZipEntry("readme.txt")); it.closeEntry() }
        val out = File(work, "never.ftl")

        val failure = runCatching { withHeadlessPlatform { TranslationPipeline(dat).build(listOf(empty), out) } }

        assertTrue(failure.isFailure)
        assertTrue(!out.exists())
        assertTrue(!File(out.path + ".part").exists())
    }
}

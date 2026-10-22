package com.pocketwormhole.l10n

import org.jdom2.Document
import org.jdom2.Element
import org.jdom2.output.Format
import org.jdom2.output.XMLOutputter
import xyz.znix.xftl.VanillaDatafile
import xyz.znix.xftl.modding.SlipstreamDirectoryMod
import xyz.znix.xftl.modding.SlipstreamMod
import xyz.znix.xftl.modding.SlipstreamPatcher
import xyz.znix.xftl.modding.SlipstreamZipMod
import xyz.znix.xftl.modding.VanillaFileSource
import java.io.Closeable
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Builds translate_<lang>.ftl from community translations, which come in two shapes:
 *
 * - made for the Advanced Edition: whole-file replacements, appends or XSLT on the `data/text_*.xml`
 *   and event files. The engine's own SlipstreamPatcher applies them to the vanilla ftl.dat.
 * - made for the original FTL (`tooltips.xml`, `misc.xml`, `blueprints.xml`, events written in
 *   place): read directly and converted by [LegacyXml] and [EventAligner].
 *
 * Either way only the text is laid over the vanilla files, so the structure of the game data never
 * comes from a translation, whatever game version it was made for.
 */
class TranslationPipeline(private val datFile: File) {
    private enum class Kind { KEYED, INLINE }

    private class Target(val path: String, val kind: Kind, val filterSection: String? = null)

    fun build(sources: List<File>, out: File): Report {
        val vanilla = VanillaDatafile(datFile)
        val english = SlipstreamPatcher(vanilla)
        val translated = SlipstreamPatcher(vanilla)
        val session = Session(english, GlyphPolicy.fromDatafile(vanilla), KeyFilter.load())

        val opened = ArrayList<Closeable>()
        try {
            val mods = ArrayList<SlipstreamMod>()
            for (source in sources) {
                require(source.exists()) { "No such translation source: $source" }
                val mod = if (source.isDirectory) SlipstreamDirectoryMod(source.toPath()) else SlipstreamZipMod(source)
                opened.add(mod as Closeable)
                mods.add(mod)
            }
            translated.patch(mods)

            session.patchedRoute(translated, mods)
            session.legacyRoute(mods)

            out.absoluteFile.parentFile.mkdirs()
            val partial = File(out.path + ".part")
            ZipOutputStream(partial.outputStream().buffered()).use { session.write(it) }

            if (session.report.totalTranslated == 0) {
                partial.delete()
                error("The source changes nothing in scope; no mod written.\n" + session.report.render())
            }
            Files.move(partial.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            opened.forEach { it.close() }
        }
        return session.report
    }

    /** The vanilla files being turned into the translation, parsed once and changed in place. */
    private class Session(private val english: SlipstreamPatcher, private val glyphs: GlyphPolicy, private val filters: Map<String, KeyFilter>) {
        val report = Report()
        private val docs = LinkedHashMap<String, Document>()

        private fun doc(path: String): Document = docs.getOrPut(path) { pristine(path) }

        private fun pristine(path: String): Document = english.files[path]?.openXML() ?: error("ftl.dat has no $path")

        /** Every named text of the game: its file and its English, from untouched copies. */
        private val keys: Map<String, Pair<String, String>> by lazy {
            val index = HashMap<String, Pair<String, String>>()
            for (path in TEXT_FILES) {
                for (e in pristine(path).rootElement.getChildren("text")) {
                    index[e.getAttributeValue("name") ?: continue] = path to e.textTrim
                }
            }
            index
        }

        /** Translations of the Advanced Edition's own files, as the patcher resolved them. */
        fun patchedRoute(translated: SlipstreamPatcher, mods: List<SlipstreamMod>) {
            for (target in TARGETS) {
                val modded = translated.files[target.path] ?: continue
                if (modded is VanillaFileSource) continue

                // The patcher decodes mod files as UTF-8: a file in another charset reaches it
                // as U+FFFD, and legacyRoute reads it properly
                val raw = LegacyXml.rawEntry(mods, target.path)
                if (raw != null && !LegacyXml.isUtf8(raw.second)) continue

                val file = report.file(target.path)
                val source = modded.openXML()
                when (target.kind) {
                    Kind.KEYED -> TextOverlay.keyed(doc(target.path), source, target.filterSection?.let { section(it) }, glyphs, file)
                    Kind.INLINE -> TextOverlay.inline(doc(target.path), source, glyphs, file)
                }
            }
        }

        /** Translations made for the original FTL, whose files the patcher would only add. */
        fun legacyRoute(mods: List<SlipstreamMod>) {
            LegacyXml.read(mods, "data/tooltips.xml")?.let {
                TextOverlay.keyed(doc(TOOLTIPS), LegacyXml.tooltips(it), null, glyphs, report.file(TOOLTIPS))
            }
            LegacyXml.read(mods, "data/misc.xml")?.let {
                LegacyXml.starsToArguments(it, doc(MISC))
                TextOverlay.keyed(doc(MISC), it, section("text_misc"), glyphs, report.file(MISC))
            }
            LegacyXml.read(mods, "data/blueprints.xml")?.let {
                TextOverlay.keyed(doc(BLUEPRINTS), LegacyXml.blueprints(it), section("text_blueprints"), glyphs, report.file(BLUEPRINTS))
            }

            // The French of events the AE writes as keys, collected over all the files
            val emitted = LinkedHashMap<String, String>()
            for (name in EVENT_FILES) {
                val path = "data/$name.xml"
                val legacy = LegacyXml.read(mods, path) ?: continue
                val file = report.file(path)
                EventAligner.align(doc(path), legacy, { keys[it]?.second }, glyphs, file) { key, text ->
                    val previous = emitted.putIfAbsent(key, text)
                    if (previous != null && previous != text) file.conflicts.add(key)
                }
            }
            applyKeys(emitted)
        }

        fun write(zip: ZipOutputStream) {
            for ((path, document) in docs) {
                val file = report.file(path)
                if (file.translated == 0) continue

                // rawclobber: the file is parsed through its own XML declaration, not through
                // the default-charset reader a plain .xml entry goes through
                zip.putNextEntry(ZipEntry("$path.rawclobber").apply { time = FIXED_TIME })
                zip.write(serialize(document))
                zip.closeEntry()
                file.written = true
            }
        }

        private fun section(name: String): KeyFilter = filters[name] ?: error("tooltip-keys.txt has no [$name] section")

        private fun applyKeys(emitted: Map<String, String>) {
            val byFile = HashMap<String, Map<String, List<Element>>>()
            for ((key, text) in emitted) {
                val path = keys.getValue(key).first
                val elements = byFile.getOrPut(path) {
                    doc(path).rootElement.getChildren("text").groupBy { it.getAttributeValue("name") ?: "" }
                }[key] ?: continue
                for (e in elements) TextOverlay.write(key, e, text, report.file(path))
            }
        }
    }

    companion object {
        /** A fixed timestamp keeps the mod byte-identical between builds (the XML cache keys on it). */
        private const val FIXED_TIME = 315532800000L // 1980-01-01

        private const val TOOLTIPS = "data/text_tooltips.xml"
        private const val MISC = "data/text_misc.xml"
        private const val BLUEPRINTS = "data/text_blueprints.xml"

        // Translator's file list
        private val TEXT_FILES = listOf(
            "data/text_achievements.xml", BLUEPRINTS, "data/text_events.xml", MISC,
            "data/text_sectorname.xml", TOOLTIPS, "data/text_tutorial.xml",
        )

        // EventManager.FILE_NAMES, which is private: VanillaConsistencyTest compares the two.
        val EVENT_FILES = listOf(
            "events", "events_boss", "events_crystal", "events_engi", "events_fuel", "events_imageList",
            "events_mantis", "events_nebula", "events_pirate", "events_rebel", "events_rock", "events_ships",
            "events_slug", "events_zoltan", "nameEvents", "newEvents", "dlcEvents_anaerobic", "dlcEvents",
        )

        private val TARGETS: List<Target> = listOf(
            Target(TOOLTIPS, Kind.KEYED),
            Target("data/text_events.xml", Kind.KEYED),
            Target(MISC, Kind.KEYED, "text_misc"),
            Target(BLUEPRINTS, Kind.KEYED, "text_blueprints"),
        ) + EVENT_FILES.map { Target("data/$it.xml", Kind.INLINE) }

        /**
         * UTF-8 declared, but pure ASCII on disk: every other character becomes a numeric reference,
         * which no charset (or charset-less runtime) can misread.
         */
        fun serialize(document: Document): ByteArray {
            val xml = XMLOutputter(Format.getRawFormat().setEncoding("UTF-8")).outputString(document)
            val ascii = StringBuilder(xml.length)
            xml.codePoints().forEach { cp ->
                if (cp < 0x80) ascii.append(cp.toChar()) else ascii.append("&#x").append(cp.toString(16)).append(';')
            }
            return ascii.toString().toByteArray(Charsets.US_ASCII)
        }
    }
}

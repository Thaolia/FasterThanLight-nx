package com.pocketwormhole.l10n

import org.jdom2.filter.Filters
import xyz.znix.xftl.BlueprintManager
import xyz.znix.xftl.Datafile
import xyz.znix.xftl.Translator
import xyz.znix.xftl.VanillaDatafile
import xyz.znix.xftl.modding.SlipstreamZipMod
import xyz.znix.xftl.sector.EventManager
import java.io.File

/**
 * Loads ftl.dat with and without the translation through the engine's own loaders and compares
 * what the game would see. Needs [withHeadlessPlatform].
 */
object Verifier {
    class Result(val problems: List<String>, val summary: String, val englishLeft: List<String>)

    fun verify(datFile: File, mod: File): Result {
        val vanilla = VanillaDatafile(datFile)
        val glyphs = GlyphPolicy.fromDatafile(vanilla)
        val problems = ArrayList<String>()

        val modZip = SlipstreamZipMod(mod)
        try {
            val dfEn = Datafile(vanilla, emptyList())
            val dfFr = Datafile(vanilla, listOf(modZip))
            val en = Translator(dfEn, "en").translations
            val fr = Translator(dfFr, "en").translations

            if (en.keys != fr.keys) {
                problems += "translation key sets differ (en ${en.size}, translated ${fr.size})"
            }

            var changed = 0
            val uncovered = HashSet<Char>()
            for ((key, english) in en) {
                val text = fr[key] ?: continue
                if (text.isEmpty() || text.startsWith("could not find")) problems += "empty or missing text for '$key'"
                if (!TokenCheck.sameArguments(english, text)) problems += "placeholders of '$key' differ from the English"
                if (text == english) continue
                changed++
                if (text.any { it in '\u0300'..'\u036F' }) problems += "decomposed accent in '$key'"
                for (c in text) if (!glyphs.supports(c)) uncovered.add(c)
            }
            if (changed == 0) problems += "the mod changes no text"
            if (uncovered.isNotEmpty()) {
                problems += "characters missing from the game fonts: " + uncovered.joinToString { "U+%04X".format(it.code) }
            }

            for (name in TranslationPipeline.EVENT_FILES) {
                val path = "data/$name.xml"
                val a = TextOverlay.skeleton(dfEn.parseXML(dfEn[path]).rootElement)
                val b = TextOverlay.skeleton(dfFr.parseXML(dfFr[path]).rootElement)
                if (a != b) problems += "$path: structure differs from vanilla"
            }

            // What the player will still read in English: event texts the mod leaves as they were
            val englishLeft = ArrayList<String>()
            var eventTexts = 0
            var eventTextsLeft = 0
            for (name in TranslationPipeline.EVENT_FILES) {
                for (element in dfEn.parseXML(dfEn["data/$name.xml"]).rootElement.children) {
                    val keys = element.getDescendants(Filters.element("text")).toList().mapNotNull { it.getAttributeValue("id") }
                    val same = keys.count { en.containsKey(it) && fr[it] == en[it] }
                    eventTexts += keys.size
                    eventTextsLeft += same
                    if (same > 0) englishLeft += "$name ${element.name}|${element.getAttributeValue("name") ?: ""}: $same of ${keys.size}"
                }
            }

            // The event loader resolves every textList and reference: it throws on a broken one
            val eventsEn = EventManager(dfEn, Translator(dfEn, "en"), BlueprintManager(dfEn, true)).eventNames.size
            val eventsFr = EventManager(dfFr, Translator(dfFr, "en"), BlueprintManager(dfFr, true)).eventNames.size
            if (eventsEn != eventsFr) problems += "event count differs ($eventsEn vs $eventsFr)"

            return Result(
                problems,
                "$changed of ${en.size} texts differ from the English, $eventsFr events load, " +
                        "$eventTextsLeft of $eventTexts event texts are still English, ${problems.size} problem(s)",
                englishLeft
            )
        } finally {
            modZip.close()
        }
    }
}

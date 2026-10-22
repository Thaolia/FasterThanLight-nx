package com.pocketwormhole.l10n

import org.jdom2.Document
import org.jdom2.Element
import org.jdom2.IllegalDataException
import org.jdom2.filter.Filters
import java.text.Normalizer

/**
 * Lays the text of a translated document over the vanilla one. The vanilla document is the one
 * that gets written, so the structure of the game data (event logic, rewards, ships) is never taken
 * from a translation, whatever version it was made for: only text moves across, and only where it
 * is safe. Anything else keeps its English text.
 */
object TextOverlay {
    /**
     * Flat files of `<text name="KEY">value</text>`, matched by key (the last duplicate wins, like
     * the engine's Translator). A null [filter] takes every key.
     */
    fun keyed(vanilla: Document, translated: Document, filter: KeyFilter?, glyphs: GlyphPolicy, report: FileReport) {
        val source = HashMap<String, String>()
        for (e in translated.rootElement.getChildren("text")) {
            val name = e.getAttributeValue("name") ?: continue
            source[name] = e.textTrim
        }

        for (e in vanilla.rootElement.getChildren("text")) {
            val name = e.getAttributeValue("name") ?: continue
            if (filter != null && !filter.accepts(name)) {
                report.excluded++
                continue
            }
            put(name, e, source[name], glyphs, report)
        }
    }

    /**
     * Event files: the `<text>` elements without `id` or `load` hold their English literally.
     * They are matched inside each top-level element (event, textList...) and only when that
     * element has the same structure in both documents.
     */
    fun inline(vanilla: Document, translated: Document, glyphs: GlyphPolicy, report: FileReport) {
        val source = topLevel(translated.rootElement)

        for ((key, element) in topLevel(vanilla.rootElement)) {
            val texts = inlineTexts(element)
            if (texts.isEmpty()) continue

            val counterpart = source[key]
            if (counterpart == null || skeleton(counterpart) != skeleton(element)) {
                report.structureMismatch.add(key)
                continue
            }
            val translations = inlineTexts(counterpart)
            for (i in texts.indices) {
                put("$key[$i]", texts[i], translations[i].textTrim, glyphs, report)
            }
        }
    }

    /** The element tree without its text: tags and attributes only. */
    fun skeleton(element: Element): String = buildString { skeleton(element, this) }

    private fun skeleton(element: Element, out: StringBuilder) {
        out.append('<').append(element.name)
        for (a in element.attributes.sortedBy { it.name }) {
            out.append(' ').append(a.name).append('=').append(a.value)
        }
        out.append('>')
        for (child in element.children) skeleton(child, out)
        out.append("</>")
    }

    /**
     * The text to write for [translation] over [english], or null when the English stays: the
     * reason is recorded in [report].
     */
    fun accept(label: String, english: String, translation: String?, glyphs: GlyphPolicy, report: FileReport): String? {
        if (translation.isNullOrEmpty()) {
            report.missing++
            return null
        }
        if (GlyphPolicy.looksMisdecoded(translation)) {
            report.suspectEncoding.add(label)
            return null
        }
        if (!TokenCheck.sameArguments(english, translation)) {
            report.tokenMismatch.add(label)
            return null
        }

        // A decomposed accent (e + U+0301) has no glyph: the fonts only hold the composed letters
        val text = glyphs.apply(Normalizer.normalize(translation, Normalizer.Form.NFC), report)
        if (text == english) {
            report.unchanged++
            return null
        }
        return text
    }

    /** Writes [text] in [target], counting it as translated; false when JDOM refuses the text. */
    fun write(label: String, target: Element, text: String, report: FileReport): Boolean {
        try {
            target.text = text
        } catch (e: IllegalDataException) {
            report.invalid.add(label)
            return false
        }
        report.translated++
        return true
    }

    private fun put(label: String, target: Element, translation: String?, glyphs: GlyphPolicy, report: FileReport) {
        val text = accept(label, target.textTrim, translation, glyphs, report) ?: return
        write(label, target, text, report)
    }

    /** `tag|name#n`, n counting the repeats of a name: later definitions override earlier ones. */
    fun topLevel(root: Element): Map<String, Element> {
        val result = LinkedHashMap<String, Element>()
        val seen = HashMap<String, Int>()
        for (e in root.children) {
            val base = e.name + "|" + (e.getAttributeValue("name") ?: "")
            val n = seen.getOrDefault(base, 0)
            seen[base] = n + 1
            result["$base#$n"] = e
        }
        return result
    }

    private fun inlineTexts(element: Element): List<Element> =
        element.getDescendants(Filters.element("text")).toList()
            .filter { it.getAttribute("id") == null && it.getAttribute("load") == null }
}

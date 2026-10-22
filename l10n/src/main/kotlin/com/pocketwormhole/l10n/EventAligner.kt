package com.pocketwormhole.l10n

import org.jdom2.Document
import org.jdom2.Element

/**
 * Pairs the texts of the game's events with the French of a translation made for the original FTL,
 * which writes the French in place where the Advanced Edition refers to keys of text_events.xml
 * (`<text id="event_X_text"/>`). Events are matched by tag and name, then walked in parallel:
 * children of the same tag are paired by position, a group of a different size is left alone.
 *
 * The old format spelled out the "Continue..." choice that the AE adds on its own, so a
 * translation may have extra trailing choices that are only a text and an empty event.
 */
object EventAligner {
    /**
     * Texts that are literal in [vanilla] are replaced there; for a `<text id>` the French is
     * passed to [emit] with the key, checked against its English from [english].
     */
    fun align(
        vanilla: Document,
        legacy: Document,
        english: (key: String) -> String?,
        glyphs: GlyphPolicy,
        report: FileReport,
        emit: (key: String, text: String) -> Unit,
    ) {
        val source = TextOverlay.topLevel(legacy.rootElement)

        for ((name, element) in TextOverlay.topLevel(vanilla.rootElement)) {
            if (element.getDescendants(org.jdom2.filter.Filters.element("text")).toList().none { it.getAttribute("load") == null }) {
                continue
            }
            val counterpart = source[name]
            if (counterpart == null) {
                report.unmatched.add(name)
                continue
            }

            val pairs = ArrayList<Pair<Element, Element>>()
            pair(element, counterpart, pairs, name, report)
            for ((index, texts) in pairs.withIndex()) {
                val (original, translated) = texts
                if (original.getAttribute("load") != null) continue

                val label = "$name[$index]"
                val french = translated.takeIf { it.getAttribute("id") == null && it.getAttribute("load") == null }?.textTrim
                val key = original.getAttributeValue("id")
                if (key == null) {
                    val text = TextOverlay.accept(label, original.textTrim, french, glyphs, report) ?: continue
                    TextOverlay.write(label, original, text, report)
                    continue
                }

                val current = english(key)
                if (current == null) {
                    report.unmatched.add("$label: unknown key $key")
                    continue
                }
                TextOverlay.accept(key, current, french, glyphs, report)?.let { emit(key, it) }
            }
        }
    }

    private fun pair(
        vanilla: Element, legacy: Element,
        out: MutableList<Pair<Element, Element>>, label: String, report: FileReport,
    ) {
        val legacyGroups = legacy.children.groupBy { it.name }
        val vanillaGroups = vanilla.children.groupBy { it.name }

        // The choices are always compared, even where the AE has none: a real choice in the
        // translation means the event does not go the same way
        for (tag in vanillaGroups.keys + "choice") {
            val original = vanillaGroups[tag] ?: emptyList()
            var counterpart = legacyGroups[tag] ?: emptyList()
            if (tag == "choice" && counterpart.size > original.size && counterpart.drop(original.size).all(::isPlainContinue)) {
                counterpart = counterpart.take(original.size)
            }
            if (original.size != counterpart.size) {
                report.unmatched.add("$label/$tag")
                continue
            }

            for (i in original.indices) {
                if (tag == "text") out.add(original[i] to counterpart[i]) else pair(original[i], counterpart[i], out, "$label/$tag$i", report)
            }
        }
    }

    /** A choice that only continues: a text and an empty event, nothing else. */
    private fun isPlainContinue(choice: Element): Boolean = choice.children.all {
        it.name == "text" || (it.name == "event" && it.children.isEmpty() && it.attributes.isEmpty())
    }
}

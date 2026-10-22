package com.pocketwormhole.l10n

/**
 * Which entries of a shared text file belong to the translation. text_misc.xml and
 * text_blueprints.xml mix hover text with menu labels and proper names, and only the first is in
 * scope; the other entries stay in English.
 */
class KeyFilter(val exact: Set<String>, val patterns: List<Regex>) {
    fun accepts(key: String): Boolean = key in exact || patterns.any { it.matches(key) }

    companion object {
        private const val RESOURCE = "/tooltip-keys.txt"

        /** Sections of tooltip-keys.txt by file name, e.g. `text_misc`. */
        fun load(): Map<String, KeyFilter> {
            val stream = KeyFilter::class.java.getResourceAsStream(RESOURCE) ?: error("Missing resource $RESOURCE")
            return parse(stream.bufferedReader(Charsets.UTF_8).readLines())
        }

        /** One key per line, `re:<regex>` for a pattern, `#` comments, `[section]` headers. */
        fun parse(lines: List<String>): Map<String, KeyFilter> {
            val exact = LinkedHashMap<String, MutableSet<String>>()
            val patterns = LinkedHashMap<String, MutableList<Regex>>()
            var section: String? = null

            for (raw in lines) {
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                if (line.startsWith("[") && line.endsWith("]")) {
                    section = line.substring(1, line.length - 1)
                    exact.getOrPut(section) { LinkedHashSet() }
                    patterns.getOrPut(section) { ArrayList() }
                    continue
                }
                val current = section ?: error("Entry before any [section]: $line")
                if (line.startsWith("re:")) {
                    patterns.getValue(current).add(Regex(line.removePrefix("re:")))
                } else {
                    exact.getValue(current).add(line)
                }
            }
            return exact.keys.associateWith { KeyFilter(exact.getValue(it), patterns.getValue(it)) }
        }
    }
}

package com.pocketwormhole.l10n

/**
 * What happened to one target file while the translation was laid over the English original.
 * Everything that is not "translated" keeps its English text, so the counters are the coverage.
 */
class FileReport(val path: String) {
    var written = false
    var translated = 0
    var unchanged = 0
    var missing = 0
    var excluded = 0

    /** Entries whose `\1`/`\2` placeholders differ from the English: kept in English. */
    val tokenMismatch = ArrayList<String>()

    /** Entries JDOM refused (control characters): kept in English. */
    val invalid = ArrayList<String>()

    /** Top-level elements whose structure differs from vanilla: kept in English. */
    val structureMismatch = ArrayList<String>()

    /** Events (or groups of choices) the translation has no counterpart for: kept in English. */
    val unmatched = ArrayList<String>()

    /** Keys the translation gives two different texts: the first is kept. */
    val conflicts = ArrayList<String>()

    /** Entries that look decoded with the wrong charset (U+FFFD, `Ã©`...). */
    val suspectEncoding = ArrayList<String>()

    val substituted = HashMap<Char, Int>()
    val uncovered = HashMap<Char, Int>()

    /** Nothing in the source concerned this file. */
    val untouched: Boolean
        get() = translated == 0 && unchanged == 0 && missing == 0 && excluded == 0 && tokenMismatch.isEmpty() &&
                invalid.isEmpty() && unmatched.isEmpty() && conflicts.isEmpty()
}

class Report {
    private val files = LinkedHashMap<String, FileReport>()

    fun file(path: String): FileReport = files.getOrPut(path) { FileReport(path) }

    val totalTranslated: Int get() = files.values.sumOf { it.translated }

    /** The report, with at most [maxListed] entries per list (the full lists go to a file). */
    fun render(maxListed: Int = MAX_LISTED): String = buildString {
        for (f in files.values) {
            append(f.path.padEnd(34))
            if (f.untouched) {
                appendLine(" nothing translated in place")
                continue
            }
            append(" translated=${f.translated} unchanged=${f.unchanged} missing=${f.missing}")
            if (f.excluded > 0) append(" outOfScope=${f.excluded}")
            if (f.tokenMismatch.isNotEmpty()) append(" TOKEN-MISMATCH=${f.tokenMismatch.size}")
            if (f.structureMismatch.isNotEmpty()) append(" STRUCTURE-MISMATCH=${f.structureMismatch.size}")
            if (f.unmatched.isNotEmpty()) append(" UNMATCHED=${f.unmatched.size}")
            if (f.conflicts.isNotEmpty()) append(" CONFLICTS=${f.conflicts.size}")
            if (f.invalid.isNotEmpty()) append(" INVALID=${f.invalid.size}")
            if (f.suspectEncoding.isNotEmpty()) append(" SUSPECT-ENCODING=${f.suspectEncoding.size}")
            appendLine(if (f.written) " -> written" else " -> not written")
        }
        for (f in files.values) {
            listing("token mismatch (kept in English)", f.path, f.tokenMismatch, maxListed)
            listing("structure mismatch (kept in English)", f.path, f.structureMismatch, maxListed)
            listing("no counterpart in the translation (kept in English)", f.path, f.unmatched, maxListed)
            listing("keys translated twice differently (first kept)", f.path, f.conflicts, maxListed)
            listing("invalid XML text (kept in English)", f.path, f.invalid, maxListed)
            listing("suspect encoding", f.path, f.suspectEncoding, maxListed)
        }
        val substituted = merged { it.substituted }
        if (substituted.isNotEmpty()) {
            appendLine("glyphs missing from the game fonts, replaced: " + describe(substituted))
        }
        val uncovered = merged { it.uncovered }
        if (uncovered.isNotEmpty()) {
            appendLine("WARNING glyphs missing from the game fonts, drawn as '?': " + describe(uncovered))
        }
        appendLine("total translated entries: $totalTranslated")
    }

    private fun StringBuilder.listing(what: String, path: String, items: List<String>, maxListed: Int) {
        if (items.isEmpty()) return
        val shown = items.take(maxListed).joinToString(", ")
        val more = if (items.size > maxListed) ", ... (${items.size} in all)" else ""
        appendLine("$path: $what: $shown$more")
    }

    private fun merged(select: (FileReport) -> Map<Char, Int>): Map<Char, Int> {
        val total = HashMap<Char, Int>()
        for (f in files.values) {
            for ((c, n) in select(f)) total[c] = (total[c] ?: 0) + n
        }
        return total
    }

    private fun describe(counts: Map<Char, Int>): String =
        counts.entries.sortedBy { it.key }.joinToString(", ") { "U+%04X x%d".format(it.key.code, it.value) }

    private companion object {
        const val MAX_LISTED = 10
    }
}

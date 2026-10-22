package com.pocketwormhole.l10n

import org.jdom2.Document
import org.jdom2.Element
import org.jdom2.IllegalDataException
import org.jdom2.JDOMException
import xyz.znix.xftl.modding.SlipstreamMod
import xyz.znix.xftl.sys.XmlParsers
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Translations made for the original FTL (before the Advanced Edition) keep the French in other
 * files and other shapes than the game now reads: `tooltips.xml` with one tag per tooltip,
 * `misc.xml` with `*` where the game now has `\1`, descriptions inside `blueprints.xml`, and event
 * files with the French written in place. This reads them and converts them to the shape of the
 * AE text files, so the usual overlay applies.
 */
object LegacyXml {
    /** The wrapper element of a parsed legacy file: what the file holds is its children. */
    private const val WRAPPER = "wrapper"

    private val declaration = Regex("<\\?xml[^>]*\\?>")
    private val comment = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    private val bareAmpersand = Regex("&(?!amp;|lt;|gt;|quot;|apos;|#[0-9]+;|#x[0-9a-fA-F]+;)")
    private val duplicateAttribute = Regex("""(\s(\w+)="[^"]*")(\s+\2="[^"]*")""")
    private val argument = Regex("""\\[0-9]""")

    /** Blueprint tag to the prefix of its keys in text_blueprints.xml. */
    private val blueprintPrefixes = mapOf(
        "weaponBlueprint" to "weapon",
        "augBlueprint" to "aug",
        "droneBlueprint" to "drone",
        "systemBlueprint" to "system",
        "shipBlueprint" to "ship",
    )

    /** The entry [path] of the last of [mods] that has it, with the name of its mod, or null. */
    fun rawEntry(mods: List<SlipstreamMod>, path: String): Pair<String, ByteArray>? {
        for (mod in mods.asReversed()) {
            val entry = mod.entries.firstOrNull { it.equals(path, ignoreCase = true) } ?: continue
            return "${mod.name}:$entry" to mod.openFile(entry).use { it.readBytes() }
        }
        return null
    }

    fun read(mods: List<SlipstreamMod>, path: String): Document? {
        val (label, bytes) = rawEntry(mods, path) ?: return null
        return parse(decode(bytes), label)
    }

    /**
     * Whether the engine's own loader (which decodes mod files as UTF-8) reads [bytes] correctly:
     * a file in another charset can only be read by [read].
     */
    fun isUtf8(bytes: ByteArray): Boolean = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
        true
    } catch (e: CharacterCodingException) {
        false
    }

    /**
     * The text of a file of any era: a byte order mark or an XML declaration says what it is,
     * otherwise valid UTF-8 is taken as UTF-8 and anything else as Windows-1252 (which the old
     * Windows tools wrote).
     */
    fun decode(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }

        val head = String(bytes, 0, minOf(bytes.size, 200), Charsets.ISO_8859_1)
        val declared = Regex("""<\?xml[^>]*encoding=["']([A-Za-z0-9_.:-]+)["']""").find(head)?.groupValues?.get(1)
        val charset = declared?.let { runCatching { Charset.forName(it) }.getOrNull() }
        if (charset != null) return String(bytes, charset)

        return String(bytes, if (isUtf8(bytes)) Charsets.UTF_8 else Charset.forName("windows-1252"))
    }

    /**
     * Parses the loose XML of mod files: several top-level elements, comments that break the
     * rules (`--->`), bare `&` and attributes written twice. Only text and structure matter here,
     * so comments are dropped.
     */
    fun parse(raw: String, label: String): Document {
        var text = raw.replace("\r\n", "\n")
        text = declaration.replace(text, "")
        text = comment.replace(text, "")
        text = text.replace("<FTL>", "").replace("</FTL>", "")
        text = bareAmpersand.replace(text, "&amp;")
        while (true) {
            val next = duplicateAttribute.replace(text, "\$1")
            if (next == text) break
            text = next
        }
        try {
            return XmlParsers.builder().build(StringReader("<$WRAPPER>$text</$WRAPPER>"))
        } catch (e: JDOMException) {
            throw IllegalStateException("$label is not XML even after repairs: ${e.message}", e)
        }
    }

    /** tooltips.xml (`<oxygen>text</oxygen>`) as the AE's text_tooltips.xml (`tooltip_oxygen`). */
    fun tooltips(legacy: Document): Document =
        textFile(legacy.rootElement.children.map { "tooltip_" + it.name to it.textTrim })

    /** The `desc` and `tooltip` of each blueprint as the AE's `weapon_NAME_desc`... keys. */
    fun blueprints(legacy: Document): Document {
        val entries = ArrayList<Pair<String, String>>()
        for (blueprint in legacy.rootElement.children) {
            val prefix = blueprintPrefixes[blueprint.name] ?: continue
            val name = blueprint.getAttributeValue("name") ?: continue
            for (field in listOf("desc", "tooltip")) {
                val text = blueprint.getChildTextTrim(field) ?: continue
                entries.add("${prefix}_${name}_$field" to text)
            }
        }
        return textFile(entries)
    }

    /**
     * The old files write `*` where the game now substitutes `\1`, `\2`: in order, with no way
     * to move them. Converts the `*` of each text to the placeholders of its English original
     * when their number matches, and adds the space the English has before the placeholder when
     * the French lacks it (`Raccourci:*` for `Hotkey: \1`). Anything that does not match is left
     * alone, and then fails the placeholder check.
     */
    fun starsToArguments(legacy: Document, vanilla: Document) {
        val english = HashMap<String, String>()
        for (e in vanilla.rootElement.getChildren("text")) {
            english[e.getAttributeValue("name") ?: continue] = e.textTrim
        }
        for (e in legacy.rootElement.getChildren("text")) {
            val original = english[e.getAttributeValue("name") ?: continue] ?: continue
            val converted = starsToArguments(original, e.textTrim)
            if (converted != e.textTrim) e.text = converted
        }
    }

    fun starsToArguments(english: String, french: String): String {
        val stars = french.count { it == '*' }
        if (stars == 0 || TokenCheck.arguments(french).isNotEmpty()) return french

        val arguments = argument.findAll(english).map { it.value }.distinct().sorted().toList()
        if (arguments.size != stars) return french

        val out = StringBuilder(french.length + stars * 2)
        var next = 0
        for (c in french) {
            if (c != '*') {
                out.append(c)
                continue
            }
            val token = arguments[next++]
            val before = english.indexOf(token) - 1
            val englishSpaced = before >= 0 && english[before].isWhitespace()
            if (englishSpaced && out.isNotEmpty() && !out.last().isWhitespace()) out.append(' ')
            out.append(token)
        }
        return out.toString()
    }

    private fun textFile(entries: List<Pair<String, String>>): Document {
        val root = Element("FTL")
        for ((key, value) in entries) {
            val e = Element("text").setAttribute("name", key)
            try {
                e.text = value
            } catch (ex: IllegalDataException) {
                continue
            }
            root.addContent(e)
        }
        return Document(root)
    }
}

package com.pocketwormhole.l10n

import org.jdom2.Document
import org.jdom2.Element
import org.junit.Assume.assumeTrue
import xyz.znix.xftl.VanillaDatafile
import xyz.znix.xftl.sys.XmlParsers
import java.io.File

/** The player's ftl.dat (system property `ftl.dat`, set by Gradle); tests skip without it. */
object VanillaData {
    fun datFile(): File {
        val file = File(System.getProperty("ftl.dat") ?: "")
        assumeTrue("ftl.dat not found at $file", file.isFile)
        return file
    }

    fun document(vanilla: VanillaDatafile, path: String): Document =
        XmlParsers.builder().build(vanilla.read(vanilla[path]).inputStream())

    /** The `<text>` elements holding their English directly, in document order. */
    fun inlineTexts(element: Element): List<Element> =
        element.getDescendants(org.jdom2.filter.Filters.element("text")).toList()
            .filter { it.getAttribute("id") == null && it.getAttribute("load") == null }
}

package xyz.znix.xftl

import com.pocketwormhole.nx.xml.KXmlReaderFactory
import org.jdom2.Document
import org.jdom2.input.JDOMParseException
import org.jdom2.input.SAXBuilder
import org.jdom2.output.XMLOutputter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File

/**
 * The Switch parses JDOM documents through the kXML2 SAX bridge (no JAXP in the Clearwing
 * runtime). Parse the real vanilla data files with it on the JVM and compare with JAXP, and check
 * that Slipstream's fallback trigger (a parse error on multiple root elements) is preserved.
 */
class KXmlBridgeTest {
    private fun datFile(): File {
        val f = File(System.getProperty("ftl.dat") ?: "")
        assumeTrue("ftl.dat not found at $f", f.isFile)
        return f
    }

    private fun parseBoth(name: String): Pair<Document, Document> {
        val dat = VanillaDatafile(datFile())
        val bytes = dat.read(dat[name])
        val jaxp = SAXBuilder().apply { setExpandEntities(false) }.build(ByteArrayInputStream(bytes))
        val kxml = SAXBuilder(KXmlReaderFactory.INSTANCE).apply { setExpandEntities(false) }.build(ByteArrayInputStream(bytes))
        return Pair(jaxp, kxml)
    }

    @Test
    fun vanillaFilesParseIdenticallyWithKxml2() {
        val out = XMLOutputter()
        for (name in listOf("data/blueprints.xml", "data/autoBlueprints.xml", "data/dlcBlueprints.xml", "data/events.xml", "data/sector_data.xml")) {
            val (jaxp, kxml) = parseBoth(name)
            assertTrue("$name: no children", jaxp.rootElement.children.isNotEmpty())
            assertEquals("$name: child count differs", jaxp.rootElement.children.size, kxml.rootElement.children.size)
            assertEquals("$name: serialization differs", out.outputString(jaxp), out.outputString(kxml))
        }
    }

    @Test
    fun emptyDocumentIsAParseError() {
        try {
            SAXBuilder(KXmlReaderFactory.INSTANCE).build(ByteArrayInputStream(ByteArray(0)))
            fail("expected a parse error")
        } catch (e: JDOMParseException) {
            assertTrue(e.message, e.message!!.contains("Premature end of file"))
        }
    }

    @Test
    fun secondRootElementIsAParseError() {
        val bytes = "<?xml version=\"1.0\"?>\n<a/>\n<b/>\n".toByteArray()
        try {
            SAXBuilder(KXmlReaderFactory.INSTANCE).build(ByteArrayInputStream(bytes))
            fail("expected a parse error")
        } catch (e: JDOMParseException) {
            assertTrue(e.message, e.message!!.contains("multiple root elements"))
        }
    }
}

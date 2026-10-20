package xyz.znix.xftl.sys

import org.jdom2.input.SAXBuilder
import org.jdom2.input.sax.XMLReaderJDOMFactory

/**
 * Single place where the engine and Slipstream create JDOM SAXBuilders.
 *
 * Platforms without a JAXP SAX parser (the Switch: no javax.xml in the Clearwing runtime) install
 * their own [readerFactory]; everywhere else JDOM's default JAXP reader is used. Entity expansion
 * is always off: Android's Expat rejects the external-general-entities feature and the game data
 * only uses the built-in entities.
 */
object XmlParsers {
    @JvmStatic
    var readerFactory: XMLReaderJDOMFactory? = null

    @JvmStatic
    fun builder(): SAXBuilder {
        val factory = readerFactory
        val builder = if (factory != null) SAXBuilder(factory) else SAXBuilder()
        builder.setExpandEntities(false)
        return builder
    }
}

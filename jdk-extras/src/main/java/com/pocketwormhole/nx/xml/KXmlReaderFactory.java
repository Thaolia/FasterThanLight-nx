package com.pocketwormhole.nx.xml;

import org.jdom2.JDOMException;
import org.jdom2.input.sax.XMLReaderJDOMFactory;
import org.xml.sax.XMLReader;

/** JDOM2 reader factory for the kXML2 bridge; installed as XmlParsers.readerFactory on the Switch. */
public final class KXmlReaderFactory implements XMLReaderJDOMFactory {
    public static final KXmlReaderFactory INSTANCE = new KXmlReaderFactory();

    @Override
    public XMLReader createXMLReader() throws JDOMException {
        return new KXmlSaxReader();
    }

    @Override
    public boolean isValidating() {
        return false;
    }
}

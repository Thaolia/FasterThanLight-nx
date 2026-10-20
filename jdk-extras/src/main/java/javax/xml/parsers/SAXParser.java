package javax.xml.parsers;

import org.xml.sax.SAXException;
import org.xml.sax.XMLReader;

/** Wormhole NX jdk-extras: JAXP stub, never instantiated on the Switch. */
public abstract class SAXParser {
    protected SAXParser() {
    }

    public abstract XMLReader getXMLReader() throws SAXException;

    public abstract boolean isNamespaceAware();

    public abstract boolean isValidating();
}

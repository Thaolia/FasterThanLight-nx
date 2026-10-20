package javax.xml.parsers;

import javax.xml.validation.Schema;
import org.xml.sax.SAXException;
import org.xml.sax.SAXNotRecognizedException;
import org.xml.sax.SAXNotSupportedException;

/**
 * Wormhole NX jdk-extras: JAXP stub so that JDOM2's XMLReaders enum resolves. There is no JAXP
 * parser in the Clearwing runtime: newInstance() throws, and the engine always installs its own
 * XMLReaderJDOMFactory (the kXML2 bridge) through XmlParsers.
 */
public abstract class SAXParserFactory {
    private boolean namespaceAware;
    private boolean validating;

    protected SAXParserFactory() {
    }

    public static SAXParserFactory newInstance() {
        throw new UnsupportedOperationException("No JAXP SAX parser in the Clearwing runtime; use XmlParsers.readerFactory");
    }

    public static SAXParserFactory newInstance(String factoryClassName, ClassLoader classLoader) {
        return newInstance();
    }

    public abstract SAXParser newSAXParser() throws ParserConfigurationException, SAXException;

    public void setNamespaceAware(boolean awareness) {
        namespaceAware = awareness;
    }

    public void setValidating(boolean validating) {
        this.validating = validating;
    }

    public boolean isNamespaceAware() {
        return namespaceAware;
    }

    public boolean isValidating() {
        return validating;
    }

    public abstract void setFeature(String name, boolean value)
            throws ParserConfigurationException, SAXNotRecognizedException, SAXNotSupportedException;

    public abstract boolean getFeature(String name)
            throws ParserConfigurationException, SAXNotRecognizedException, SAXNotSupportedException;

    public Schema getSchema() {
        return null;
    }

    public void setSchema(Schema schema) {
    }

    public void setXIncludeAware(boolean state) {
    }

    public boolean isXIncludeAware() {
        return false;
    }
}

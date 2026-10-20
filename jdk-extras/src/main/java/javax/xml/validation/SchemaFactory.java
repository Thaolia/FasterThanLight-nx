package javax.xml.validation;

/** Wormhole NX jdk-extras: JAXP validation stub (never used). */
public abstract class SchemaFactory {
    protected SchemaFactory() {
    }

    public static SchemaFactory newInstance(String schemaLanguage) {
        throw new UnsupportedOperationException("No XML schema validation in the Clearwing runtime");
    }

    public abstract Schema newSchema() throws org.xml.sax.SAXException;

    public abstract Schema newSchema(Object... sources) throws org.xml.sax.SAXException;
}

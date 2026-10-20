package com.pocketwormhole.nx.xml;

import org.kxml2.io.KXmlParser;
import org.xml.sax.ContentHandler;
import org.xml.sax.DTDHandler;
import org.xml.sax.EntityResolver;
import org.xml.sax.ErrorHandler;
import org.xml.sax.InputSource;
import org.xml.sax.Locator;
import org.xml.sax.SAXException;
import org.xml.sax.SAXNotRecognizedException;
import org.xml.sax.SAXNotSupportedException;
import org.xml.sax.SAXParseException;
import org.xml.sax.XMLReader;
import org.xml.sax.ext.LexicalHandler;
import org.xml.sax.helpers.AttributesImpl;
import org.xml.sax.helpers.DefaultHandler;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;

/**
 * SAX2 XMLReader driving a kXML2 pull parser: the parser behind JDOM2 on the Switch, where the
 * Clearwing runtime has no JAXP. Namespace-aware, non-validating; reports comments and CDATA
 * sections to the LexicalHandler (JDOM keeps comments, which Slipstream patches rely on).
 */
public final class KXmlSaxReader implements XMLReader {
    private static final String LEXICAL_HANDLER = "http://xml.org/sax/properties/lexical-handler";
    private static final String FEATURE_NAMESPACES = "http://xml.org/sax/features/namespaces";
    private static final String FEATURE_PREFIXES = "http://xml.org/sax/features/namespace-prefixes";

    private ContentHandler contentHandler = new DefaultHandler();
    private ErrorHandler errorHandler;
    private EntityResolver entityResolver;
    private DTDHandler dtdHandler;
    private LexicalHandler lexicalHandler;
    private boolean namespaces = true;
    private boolean namespacePrefixes = false;

    @Override
    public boolean getFeature(String name) throws SAXNotRecognizedException, SAXNotSupportedException {
        if (FEATURE_NAMESPACES.equals(name)) {
            return namespaces;
        }
        if (FEATURE_PREFIXES.equals(name)) {
            return namespacePrefixes;
        }
        return false;
    }

    @Override
    public void setFeature(String name, boolean value) throws SAXNotRecognizedException, SAXNotSupportedException {
        if (FEATURE_NAMESPACES.equals(name)) {
            namespaces = value;
        } else if (FEATURE_PREFIXES.equals(name)) {
            namespacePrefixes = value;
        }
        // validation / entity features: silently accepted, this reader never validates or
        // resolves external entities.
    }

    @Override
    public Object getProperty(String name) throws SAXNotRecognizedException, SAXNotSupportedException {
        if (LEXICAL_HANDLER.equals(name)) {
            return lexicalHandler;
        }
        throw new SAXNotRecognizedException(name);
    }

    @Override
    public void setProperty(String name, Object value) throws SAXNotRecognizedException, SAXNotSupportedException {
        if (LEXICAL_HANDLER.equals(name)) {
            lexicalHandler = (LexicalHandler) value;
        }
        // declaration-handler and others: ignored.
    }

    @Override
    public void setEntityResolver(EntityResolver resolver) {
        entityResolver = resolver;
    }

    @Override
    public EntityResolver getEntityResolver() {
        return entityResolver;
    }

    @Override
    public void setDTDHandler(DTDHandler handler) {
        dtdHandler = handler;
    }

    @Override
    public DTDHandler getDTDHandler() {
        return dtdHandler;
    }

    @Override
    public void setContentHandler(ContentHandler handler) {
        contentHandler = handler == null ? new DefaultHandler() : handler;
    }

    @Override
    public ContentHandler getContentHandler() {
        return contentHandler;
    }

    @Override
    public void setErrorHandler(ErrorHandler handler) {
        errorHandler = handler;
    }

    @Override
    public ErrorHandler getErrorHandler() {
        return errorHandler;
    }

    @Override
    public void parse(String systemId) throws IOException, SAXException {
        throw new SAXNotSupportedException("parse(systemId) is not supported; pass a stream");
    }

    @Override
    public void parse(InputSource input) throws IOException, SAXException {
        KXmlParser parser = new KXmlParser();
        try {
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, namespaces);
            Reader reader = input.getCharacterStream();
            InputStream stream = input.getByteStream();
            if (reader != null) {
                parser.setInput(reader);
            } else if (stream != null) {
                parser.setInput(stream, input.getEncoding());
            } else {
                throw new SAXNotSupportedException("InputSource without a stream");
            }
            drive(parser, input.getSystemId());
        } catch (XmlPullParserException e) {
            throw fatal(new SAXParseException(e.getMessage(), null, input.getSystemId(),
                    e.getLineNumber(), e.getColumnNumber(), e));
        } catch (SAXParseException e) {
            throw fatal(e);
        } catch (SAXException e) {
            // JAXP parsers report document structure problems (JDOM's "multiple root elements"
            // check included) as parse errors; Slipstream relies on that to fall back to its
            // sloppy parser for FTL's ill-formed XML files.
            throw fatal(new SAXParseException(e.getMessage(), null, input.getSystemId(),
                    parser.getLineNumber(), parser.getColumnNumber(), e));
        }
    }

    private SAXParseException fatal(SAXParseException e) throws SAXException {
        if (errorHandler != null) {
            errorHandler.fatalError(e);
        }
        return e;
    }

    private void drive(final KXmlParser parser, final String systemId) throws IOException, SAXException, XmlPullParserException {
        contentHandler.setDocumentLocator(new Locator() {
            @Override
            public String getPublicId() {
                return null;
            }

            @Override
            public String getSystemId() {
                return systemId;
            }

            @Override
            public int getLineNumber() {
                return parser.getLineNumber();
            }

            @Override
            public int getColumnNumber() {
                return parser.getColumnNumber();
            }
        });
        contentHandler.startDocument();
        AttributesImpl attributes = new AttributesImpl();
        boolean rootClosed = false;
        boolean rootSeen = false;
        int event = parser.getEventType();
        while (event != XmlPullParser.END_DOCUMENT) {
            switch (event) {
                case XmlPullParser.START_TAG: {
                    int depth = parser.getDepth();
                    if (rootClosed) {
                        throw new SAXParseException("Ill-formed XML document (multiple root elements detected)",
                                null, systemId, parser.getLineNumber(), parser.getColumnNumber());
                    }
                    rootSeen = true;
                    if (namespaces) {
                        int from = parser.getNamespaceCount(depth - 1);
                        int to = parser.getNamespaceCount(depth);
                        for (int i = from; i < to; i++) {
                            String prefix = parser.getNamespacePrefix(i);
                            contentHandler.startPrefixMapping(prefix == null ? "" : prefix, parser.getNamespaceUri(i));
                        }
                    }
                    attributes.clear();
                    int count = parser.getAttributeCount();
                    for (int i = 0; i < count; i++) {
                        String aPrefix = parser.getAttributePrefix(i);
                        String aName = parser.getAttributeName(i);
                        String aQName = aPrefix == null || aPrefix.isEmpty() ? aName : aPrefix + ":" + aName;
                        String aUri = namespaces ? nz(parser.getAttributeNamespace(i)) : "";
                        attributes.addAttribute(aUri, namespaces ? aName : "", aQName, "CDATA", parser.getAttributeValue(i));
                    }
                    contentHandler.startElement(nz(parser.getNamespace()), namespaces ? parser.getName() : "",
                            qName(parser), attributes);
                    break;
                }
                case XmlPullParser.END_TAG: {
                    int depth = parser.getDepth();
                    if (depth == 1) {
                        rootClosed = true;
                    }
                    contentHandler.endElement(nz(parser.getNamespace()), namespaces ? parser.getName() : "", qName(parser));
                    if (namespaces) {
                        int from = parser.getNamespaceCount(depth - 1);
                        int to = parser.getNamespaceCount(depth);
                        for (int i = to - 1; i >= from; i--) {
                            String prefix = parser.getNamespacePrefix(i);
                            contentHandler.endPrefixMapping(prefix == null ? "" : prefix);
                        }
                    }
                    break;
                }
                case XmlPullParser.TEXT:
                case XmlPullParser.IGNORABLE_WHITESPACE: {
                    if (parser.getDepth() == 0) {
                        // Outside the root element SAX parsers report no whitespace at all;
                        // JDOM's handler would attach it to a non-existent current element.
                        if (!parser.isWhitespace()) {
                            throw new SAXParseException("Content is not allowed outside the root element",
                                    null, systemId, parser.getLineNumber(), parser.getColumnNumber());
                        }
                        break;
                    }
                    emitText(parser.getText());
                    break;
                }
                case XmlPullParser.CDSECT: {
                    if (lexicalHandler != null) {
                        lexicalHandler.startCDATA();
                    }
                    emitText(parser.getText());
                    if (lexicalHandler != null) {
                        lexicalHandler.endCDATA();
                    }
                    break;
                }
                case XmlPullParser.ENTITY_REF: {
                    String text = parser.getText();
                    if (text != null) {
                        emitText(text);
                    } else {
                        contentHandler.skippedEntity(parser.getName());
                    }
                    break;
                }
                case XmlPullParser.COMMENT: {
                    if (lexicalHandler != null) {
                        String text = parser.getText();
                        char[] chars = text.toCharArray();
                        lexicalHandler.comment(chars, 0, chars.length);
                    }
                    break;
                }
                case XmlPullParser.PROCESSING_INSTRUCTION: {
                    String text = parser.getText();
                    int space = text.indexOf(' ');
                    String target = space < 0 ? text : text.substring(0, space);
                    String data = space < 0 ? "" : text.substring(space + 1).trim();
                    contentHandler.processingInstruction(target, data);
                    break;
                }
                default:
                    // START_DOCUMENT, DOCDECL: nothing to report (no DTD support).
                    break;
            }
            event = parser.nextToken();
        }
        if (!rootSeen) {
            // JAXP reports an empty (or element-less) document as a parse error; JDOM callers
            // catch that and fall back, while a Document without a root throws later on use.
            throw new SAXParseException("Premature end of file: no root element", null, systemId,
                    parser.getLineNumber(), parser.getColumnNumber());
        }
        contentHandler.endDocument();
    }

    private void emitText(String text) throws SAXException {
        if (text == null || text.isEmpty()) {
            return;
        }
        char[] chars = text.toCharArray();
        contentHandler.characters(chars, 0, chars.length);
    }

    private static String qName(XmlPullParser parser) {
        String prefix = parser.getPrefix();
        return prefix == null || prefix.isEmpty() ? parser.getName() : prefix + ":" + parser.getName();
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}

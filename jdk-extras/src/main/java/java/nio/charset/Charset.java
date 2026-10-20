/*
 * Clearwing VM runtime class (v3.1.3, "Added this for Kotlin", author shannah), extended for
 * Wormhole NX with name(), toString(), equals()/hashCode() and aliases()/canEncode(), which JDOM2,
 * kotlin-stdlib and the engine's writers use. Overrides the bundled class via the transpiler --input.
 *
 * Licensed under the GNU General Public License version 2 with the "Classpath" exception, as the
 * original Codename One / Clearwing runtime sources.
 */
package java.nio.charset;

import java.util.Collections;
import java.util.Set;

public class Charset implements Comparable<Charset> {

    private final String name;

    /** Slipstream probes this encoding when validating mod text. */
    private static final Charset WINDOWS_1252 = new Charset("windows-1252");

    public Charset(String name) {
        this.name = name;
    }

    protected Charset(String canonicalName, String[] aliases) {
        name = canonicalName;
    }

    public int compareTo(Charset another) {
        return name.compareTo(another.name);
    }

    public String displayName() {
        return name;
    }

    public String name() {
        return name;
    }

    public Set<String> aliases() {
        return Collections.emptySet();
    }

    public boolean canEncode() {
        return true;
    }

    public static boolean isSupported(String charsetName) {
        try {
            forName(charsetName);
            return true;
        } catch (UnsupportedCharsetException e) {
            return false;
        }
    }

    public static Charset forName(String name) {
        switch (name) {
            case "UTF-8": case "UTF8": case "utf-8": case "utf8": return StandardCharsets.UTF_8;
            case "ISO-8859-1": case "ISO8859_1": case "latin1": return StandardCharsets.ISO_8859_1;
            case "UTF-16": return StandardCharsets.UTF_16;
            case "UTF-16LE": return StandardCharsets.UTF_16LE;
            case "UTF-16BE": return StandardCharsets.UTF_16BE;
            case "US-ASCII": case "ASCII": return StandardCharsets.US_ASCII;
            case "windows-1252": case "Windows-1252": case "Cp1252": case "cp1252": return WINDOWS_1252;
            default: throw new UnsupportedCharsetException(name);
        }
    }

    public static Charset defaultCharset() {
        return StandardCharsets.UTF_8;
    }

    public CharsetDecoder newDecoder() {
        throw new UnsupportedOperationException();
    }

    public CharsetEncoder newEncoder() {
        return new CharsetEncoder(this);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Charset && name.equals(((Charset) other).name);
    }

    @Override
    public int hashCode() {
        return name.hashCode();
    }

    @Override
    public String toString() {
        return name;
    }
}

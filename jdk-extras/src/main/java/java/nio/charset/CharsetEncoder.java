package java.nio.charset;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;

/**
 * Wormhole NX jdk-extras: a working CharsetEncoder for the Clearwing runtime (whose bundled class
 * only throws). canEncode() answers by charset name (what Slipstream's mod validation needs);
 * encode() goes through String.getBytes(charsetName).
 *
 * Licensed under the GNU General Public License version 2 with the "Classpath" exception, as the
 * Clearwing runtime sources.
 */
public class CharsetEncoder {
    private final Charset charset;

    /** The windows-1252 characters outside ISO-8859-1 (the 0x80-0x9F block). */
    private static final String CP1252_EXTRAS = "\u20AC\u201A\u0192\u201E\u2026\u2020\u2021\u02C6\u2030\u0160\u2039\u0152\u017D\u2018\u2019\u201C\u201D\u2022\u2013\u2014\u02DC\u2122\u0161\u203A\u0153\u017E\u0178";
    private CodingErrorAction malformedInputAction = CodingErrorAction.REPORT;
    private CodingErrorAction unmappableCharacterAction = CodingErrorAction.REPORT;

    public CharsetEncoder() {
        this(Charset.defaultCharset());
    }

    protected CharsetEncoder(Charset charset) {
        this.charset = charset;
    }

    public final Charset charset() {
        return charset;
    }

    public final CharsetEncoder onMalformedInput(CodingErrorAction newAction) {
        malformedInputAction = newAction;
        return this;
    }

    public final CharsetEncoder onUnmappableCharacter(CodingErrorAction newAction) {
        unmappableCharacterAction = newAction;
        return this;
    }

    public CodingErrorAction malformedInputAction() {
        return malformedInputAction;
    }

    public CodingErrorAction unmappableCharacterAction() {
        return unmappableCharacterAction;
    }

    public final CharsetEncoder reset() {
        return this;
    }

    public final float averageBytesPerChar() {
        return isUnicode() ? 1.1f : 1f;
    }

    public final float maxBytesPerChar() {
        return isUnicode() ? 4f : 1f;
    }

    private boolean isUnicode() {
        String name = charset.name().toUpperCase();
        return name.startsWith("UTF");
    }

    public boolean canEncode(char c) {
        String name = charset.name().toUpperCase();
        if (name.startsWith("UTF")) {
            return !Character.isSurrogate(c);
        }
        if (name.equals("US-ASCII") || name.equals("ASCII")) {
            return c < 128;
        }
        if (name.equals("ISO-8859-1") || name.equals("ISO8859_1") || name.equals("LATIN1")) {
            return c < 256;
        }
        if (name.equals("WINDOWS-1252") || name.equals("CP1252")) {
            if (c < 0x80 || (c >= 0xA0 && c < 0x100)) {
                return true;
            }
            return CP1252_EXTRAS.indexOf(c) >= 0;
        }
        return c < 128;
    }

    public boolean canEncode(CharSequence cs) {
        for (int i = 0; i < cs.length(); i++) {
            if (!canEncode(cs.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private byte[] toBytes(CharBuffer in) throws CharacterCodingException {
        StringBuilder sb = new StringBuilder(in.remaining());
        while (in.hasRemaining()) {
            sb.append(in.get());
        }
        String text = sb.toString();
        if (unmappableCharacterAction == CodingErrorAction.REPORT && !canEncode(text)) {
            throw new UnmappableCharacterException(1);
        }
        try {
            return text.getBytes(charset.name());
        } catch (java.io.UnsupportedEncodingException e) {
            throw new CharacterCodingException();
        }
    }

    public final CoderResult encode(CharBuffer in, ByteBuffer out, boolean endOfInput) {
        int start = in.position();
        byte[] bytes;
        try {
            bytes = toBytes(in);
        } catch (CharacterCodingException e) {
            in.position(start);
            return CoderResult.unmappableForLength(1);
        }
        if (out.remaining() < bytes.length) {
            in.position(start);
            return CoderResult.OVERFLOW;
        }
        out.put(bytes);
        return CoderResult.UNDERFLOW;
    }

    public final ByteBuffer encode(CharBuffer in) throws CharacterCodingException {
        return ByteBuffer.wrap(toBytes(in));
    }
}

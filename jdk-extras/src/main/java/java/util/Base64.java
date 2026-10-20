package java.util;

/** Wormhole NX jdk-extras: basic (RFC 4648) Base64 encoder/decoder, no MIME/URL variants. */
public final class Base64 {
    private static final char[] ALPHABET =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();
    private static final int[] DECODE = new int[128];

    static {
        for (int i = 0; i < DECODE.length; i++) {
            DECODE[i] = -1;
        }
        for (int i = 0; i < ALPHABET.length; i++) {
            DECODE[ALPHABET[i]] = i;
        }
    }

    private Base64() {
    }

    /** Base64 text is pure ASCII; avoids the runtime's checked getBytes(Charset). */
    private static byte[] ascii(String text) {
        byte[] out = new byte[text.length()];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) text.charAt(i);
        }
        return out;
    }

    public static Encoder getEncoder() {
        return new Encoder(true);
    }

    public static Encoder getEncoder(boolean padding) {
        return new Encoder(padding);
    }

    public static Decoder getDecoder() {
        return new Decoder();
    }

    public static Decoder getMimeDecoder() {
        return new Decoder();
    }

    public static final class Encoder {
        private final boolean padding;

        Encoder(boolean padding) {
            this.padding = padding;
        }

        public Encoder withoutPadding() {
            return new Encoder(false);
        }

        public byte[] encode(byte[] src) {
            return ascii(encodeToString(src));
        }

        public String encodeToString(byte[] src) {
            StringBuilder sb = new StringBuilder((src.length + 2) / 3 * 4);
            int i = 0;
            while (i + 2 < src.length) {
                int n = ((src[i] & 0xFF) << 16) | ((src[i + 1] & 0xFF) << 8) | (src[i + 2] & 0xFF);
                sb.append(ALPHABET[(n >> 18) & 63]).append(ALPHABET[(n >> 12) & 63])
                        .append(ALPHABET[(n >> 6) & 63]).append(ALPHABET[n & 63]);
                i += 3;
            }
            int remaining = src.length - i;
            if (remaining == 1) {
                int n = (src[i] & 0xFF) << 16;
                sb.append(ALPHABET[(n >> 18) & 63]).append(ALPHABET[(n >> 12) & 63]);
                if (padding) {
                    sb.append("==");
                }
            } else if (remaining == 2) {
                int n = ((src[i] & 0xFF) << 16) | ((src[i + 1] & 0xFF) << 8);
                sb.append(ALPHABET[(n >> 18) & 63]).append(ALPHABET[(n >> 12) & 63]).append(ALPHABET[(n >> 6) & 63]);
                if (padding) {
                    sb.append('=');
                }
            }
            return sb.toString();
        }
    }

    public static final class Decoder {
        Decoder() {
        }

        public byte[] decode(String src) {
            return decode(ascii(src));
        }

        public byte[] decode(byte[] src) {
            // Count the significant characters first (whitespace and padding are skipped).
            int significant = 0;
            for (byte b : src) {
                int c = b & 0xFF;
                if (c < 128 && DECODE[c] >= 0) {
                    significant++;
                } else if (c != '=' && c != '\n' && c != '\r' && c != ' ' && c != '\t') {
                    throw new IllegalArgumentException("Illegal base64 character " + c);
                }
            }
            byte[] out = new byte[significant * 6 / 8];
            int bits = 0;
            int bitCount = 0;
            int o = 0;
            for (byte b : src) {
                int c = b & 0xFF;
                if (c >= 128 || DECODE[c] < 0) {
                    continue;
                }
                bits = (bits << 6) | DECODE[c];
                bitCount += 6;
                if (bitCount >= 8) {
                    bitCount -= 8;
                    out[o++] = (byte) ((bits >> bitCount) & 0xFF);
                }
            }
            return out;
        }
    }
}

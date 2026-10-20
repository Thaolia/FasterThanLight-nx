package java.text;

/**
 * Wormhole NX jdk-extras: a simple BreakIterator. Word and line instances break at whitespace
 * boundaries, character instances at every char, sentence instances at ". ! ?" followed by
 * whitespace. Enough for Slipstream's mod-description wrapping; not locale-aware.
 */
public abstract class BreakIterator implements Cloneable {
    public static final int DONE = -1;

    public static BreakIterator getWordInstance() {
        return new SimpleBreakIterator(SimpleBreakIterator.WORD);
    }

    public static BreakIterator getWordInstance(java.util.Locale locale) {
        return getWordInstance();
    }

    public static BreakIterator getLineInstance() {
        return new SimpleBreakIterator(SimpleBreakIterator.LINE);
    }

    public static BreakIterator getLineInstance(java.util.Locale locale) {
        return getLineInstance();
    }

    public static BreakIterator getCharacterInstance() {
        return new SimpleBreakIterator(SimpleBreakIterator.CHARACTER);
    }

    public static BreakIterator getCharacterInstance(java.util.Locale locale) {
        return getCharacterInstance();
    }

    public static BreakIterator getSentenceInstance() {
        return new SimpleBreakIterator(SimpleBreakIterator.SENTENCE);
    }

    public static BreakIterator getSentenceInstance(java.util.Locale locale) {
        return getSentenceInstance();
    }

    public abstract int first();

    public abstract int last();

    public abstract int next(int n);

    public abstract int next();

    public abstract int previous();

    public abstract int following(int offset);

    public abstract int preceding(int offset);

    public abstract int current();

    public abstract void setText(String newText);

    public boolean isBoundary(int offset) {
        return following(offset - 1) == offset || offset == 0;
    }

    private static final class SimpleBreakIterator extends BreakIterator {
        static final int CHARACTER = 0;
        static final int WORD = 1;
        static final int LINE = 2;
        static final int SENTENCE = 3;

        private final int mode;
        private String text = "";
        private int position = 0;

        SimpleBreakIterator(int mode) {
            this.mode = mode;
        }

        @Override
        public void setText(String newText) {
            text = newText == null ? "" : newText;
            position = 0;
        }

        @Override
        public int first() {
            position = 0;
            return position;
        }

        @Override
        public int last() {
            position = text.length();
            return position;
        }

        @Override
        public int current() {
            return position;
        }

        @Override
        public int next() {
            if (position >= text.length()) {
                return DONE;
            }
            position = boundaryAfter(position);
            return position;
        }

        @Override
        public int next(int n) {
            int result = position;
            while (n > 0) {
                result = next();
                n--;
            }
            while (n < 0) {
                result = previous();
                n++;
            }
            return result;
        }

        @Override
        public int previous() {
            if (position <= 0) {
                return DONE;
            }
            int p = position - 1;
            while (p > 0 && boundaryAfter(p - 1) != p) {
                p--;
            }
            position = p;
            return position;
        }

        @Override
        public int following(int offset) {
            if (offset >= text.length()) {
                position = text.length();
                return DONE;
            }
            position = boundaryAfter(offset < 0 ? 0 : offset);
            return position;
        }

        @Override
        public int preceding(int offset) {
            if (offset <= 0) {
                position = 0;
                return DONE;
            }
            position = offset > text.length() ? text.length() : offset;
            return previous();
        }

        /** The first boundary strictly after offset. */
        private int boundaryAfter(int offset) {
            int len = text.length();
            if (offset >= len) {
                return len;
            }
            switch (mode) {
                case CHARACTER:
                    return offset + 1;
                case SENTENCE: {
                    int i = offset;
                    while (i < len) {
                        char c = text.charAt(i);
                        i++;
                        if ((c == '.' || c == '!' || c == '?') && (i >= len || Character.isWhitespace(text.charAt(i)))) {
                            while (i < len && Character.isWhitespace(text.charAt(i))) {
                                i++;
                            }
                            return i;
                        }
                    }
                    return len;
                }
                case LINE: {
                    // Line breaks: after a run of whitespace following a word (the break
                    // opportunity sits before the next word).
                    int i = offset;
                    while (i < len && !Character.isWhitespace(text.charAt(i))) {
                        i++;
                    }
                    while (i < len && Character.isWhitespace(text.charAt(i))) {
                        i++;
                    }
                    return i;
                }
                default: {
                    // WORD: words and whitespace runs are separate segments.
                    int i = offset;
                    boolean space = Character.isWhitespace(text.charAt(i));
                    while (i < len && Character.isWhitespace(text.charAt(i)) == space) {
                        i++;
                        if (!space && i < len && !Character.isLetterOrDigit(text.charAt(i))
                                && !Character.isWhitespace(text.charAt(i)) && text.charAt(i) != '\'') {
                            break;
                        }
                    }
                    return i == offset ? i + 1 : i;
                }
            }
        }
    }
}

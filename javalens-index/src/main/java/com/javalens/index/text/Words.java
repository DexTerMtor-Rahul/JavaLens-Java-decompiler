package com.javalens.index.text;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * The one rule for what a "word" is, shared by Find in Files (which words of a query must occur in
 * a class file) and the word index (which words a class file contains). A word is a maximal run of
 * Java identifier characters, tested per {@code char}; lower-casing folds ASCII letters only, so a
 * word compares the same way as the raw constant-pool bytes it came from.
 */
public final class Words {
    private Words() {
    }

    private static final boolean[] ASCII = new boolean[128];

    static {
        for (int c = 0; c < 128; c++) {
            ASCII[c] = c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_' || c == '$';
        }
    }

    /** True for characters that belong to a word (identifier characters, not the ignorable controls). */
    public static boolean isWordChar(char c) {
        if (c < 128) {
            return ASCII[c];
        }
        return Character.isJavaIdentifierPart(c) && !Character.isIdentifierIgnorable(c);
    }

    /** {@code s} with ASCII upper-case letters lowered; other characters unchanged. */
    public static String foldAscii(String s) {
        int n = s.length();
        int i = 0;
        while (i < n) {
            char c = s.charAt(i);
            if (c >= 'A' && c <= 'Z') {
                break;
            }
            i++;
        }
        if (i == n) {
            return s;
        }
        char[] out = s.toCharArray();
        for (; i < n; i++) {
            char c = out[i];
            if (c >= 'A' && c <= 'Z') {
                out[i] = (char) (c + 32);
            }
        }
        return new String(out);
    }

    /**
     * Adds the lower-cased words of the UTF-8 bytes {@code d[from .. to)} to {@code out}, working on
     * the bytes: only 2- and 3-byte sequences are decoded, to test whether their character is a word
     * character. Malformed bytes and 4-byte sequences are not word characters, as they are not after
     * decoding (U+FFFD, and a surrogate pair tested per {@code char}). The words are the ones
     * {@link #split} gives for the decoded text, and also for modified UTF-8 (class-file constants),
     * since the two encodings differ only in NUL and supplementary characters.
     */
    public static void collectUtf8(byte[] d, int from, int to, Collector out) {
        int start = -1;
        int i = from;
        while (i < to) {
            int b = d[i];
            int n = 1;
            boolean word;
            if (b >= 0) {
                word = ASCII[b];
            } else {
                int c = -1;
                b &= 0xFF;
                if (b >= 0xC2 && b <= 0xDF) {
                    if (i + 1 < to && (d[i + 1] & 0xC0) == 0x80) {
                        c = (b & 0x1F) << 6 | d[i + 1] & 0x3F;
                        n = 2;
                    }
                } else if (b >= 0xE0 && b <= 0xEF && i + 2 < to
                        && (d[i + 1] & 0xC0) == 0x80 && (d[i + 2] & 0xC0) == 0x80) {
                    int b1 = d[i + 1] & 0xFF;
                    if ((b != 0xE0 || b1 >= 0xA0) && (b != 0xED || b1 <= 0x9F)) {
                        c = (b & 0x0F) << 12 | (b1 & 0x3F) << 6 | d[i + 2] & 0x3F;
                        n = 3;
                    }
                }
                word = c >= 0 && isWordChar((char) c);
            }
            if (word) {
                if (start < 0) {
                    start = i;
                }
            } else if (start >= 0) {
                out.addBytes(d, start, i);
                start = -1;
            }
            i += n;
        }
        if (start >= 0) {
            out.addBytes(d, start, to);
        }
    }

    private static final ThreadLocal<Collector> COLLECTORS = ThreadLocal.withInitial(Collector::new);

    /** This thread's collector, emptied; valid until the next call on this thread. */
    public static Collector collector() {
        Collector c = COLLECTORS.get();
        c.reset();
        return c;
    }

    /** Distinct lower-cased words of a UTF-8 text file, each passed through {@code canon}. */
    public static String[] ofUtf8(byte[] text, UnaryOperator<String> canon) {
        Collector c = collector();
        collectUtf8(text, 0, text.length, c);
        return c.toArray(canon);
    }

    /**
     * A set of distinct lower-cased words kept as UTF-8 bytes, so a file with many repeated words
     * costs one {@code String} per distinct word rather than one per occurrence.
     * Meant to be reused (see {@link #collector()}); not thread-safe.
     */
    public static final class Collector {
        private static final int TABLE = 1024;
        private static final int ENTRIES = 256;
        private static final int CHARS = 4096;

        private byte[] chars = new byte[CHARS];
        private int used;
        private int[] start = new int[ENTRIES];
        private int[] length = new int[ENTRIES];
        private int[] hash = new int[ENTRIES];
        private int[] slot = new int[ENTRIES];
        private int count;
        /** Entry index + 1 per slot; 0 is empty. */
        private int[] table = new int[TABLE];

        /** Empties the set, dropping buffers a very large file made grow. */
        public void reset() {
            if (table.length > 64 * TABLE || chars.length > 256 * CHARS) {
                chars = new byte[CHARS];
                start = new int[ENTRIES];
                length = new int[ENTRIES];
                hash = new int[ENTRIES];
                slot = new int[ENTRIES];
                table = new int[TABLE];
            } else {
                for (int k = 0; k < count; k++) {
                    table[slot[k]] = 0;
                }
            }
            used = 0;
            count = 0;
        }

        /** Adds the word whose UTF-8 bytes are {@code d[from .. to)}, with ASCII letters lowered. */
        public void addBytes(byte[] d, int from, int to) {
            int n = to - from;
            int h = 0;
            for (int i = from; i < to; i++) {
                h = 31 * h + lower(d[i]);
            }
            int mask = table.length - 1;
            int p = (h ^ h >>> 16) * 0x9E3779B1 >>> 7 & mask;
            for (int e; (e = table[p]) != 0; p = p + 1 & mask) {
                int k = e - 1;
                if (hash[k] == h && length[k] == n && same(k, d, from)) {
                    return;
                }
            }
            if (used + n > chars.length) {
                chars = Arrays.copyOf(chars, Math.max(used + n, chars.length * 2));
            }
            for (int i = 0; i < n; i++) {
                chars[used + i] = lower(d[from + i]);
            }
            if (count == start.length) {
                int cap = count * 2;
                start = Arrays.copyOf(start, cap);
                length = Arrays.copyOf(length, cap);
                hash = Arrays.copyOf(hash, cap);
                slot = Arrays.copyOf(slot, cap);
            }
            start[count] = used;
            length[count] = n;
            hash[count] = h;
            slot[count] = p;
            table[p] = ++count;
            used += n;
            if (count * 2 > table.length) {
                grow();
            }
        }

        /** Number of distinct words. */
        public int size() {
            return count;
        }

        /** The words, each passed through {@code canon}. */
        public String[] toArray(UnaryOperator<String> canon) {
            String[] out = new String[count];
            for (int k = 0; k < count; k++) {
                out[k] = canon.apply(new String(chars, start[k], length[k], StandardCharsets.UTF_8));
            }
            return out;
        }

        private static byte lower(byte b) {
            return b >= 'A' && b <= 'Z' ? (byte) (b + 32) : b;
        }

        private boolean same(int k, byte[] d, int from) {
            for (int i = 0, s = start[k], n = length[k]; i < n; i++) {
                if (chars[s + i] != lower(d[from + i])) {
                    return false;
                }
            }
            return true;
        }

        private void grow() {
            table = new int[table.length * 2];
            int mask = table.length - 1;
            for (int k = 0; k < count; k++) {
                int h = hash[k];
                int p = (h ^ h >>> 16) * 0x9E3779B1 >>> 7 & mask;
                while (table[p] != 0) {
                    p = p + 1 & mask;
                }
                table[p] = k + 1;
                slot[k] = p;
            }
        }
    }

    /** Calls {@code sink} with every word of {@code s}, in order (duplicates included). */
    public static void split(CharSequence s, Consumer<String> sink) {
        int n = s.length();
        int i = 0;
        while (i < n) {
            while (i < n && !isWordChar(s.charAt(i))) {
                i++;
            }
            int start = i;
            while (i < n && isWordChar(s.charAt(i))) {
                i++;
            }
            if (i > start) {
                sink.accept(s.subSequence(start, i).toString());
            }
        }
    }
}

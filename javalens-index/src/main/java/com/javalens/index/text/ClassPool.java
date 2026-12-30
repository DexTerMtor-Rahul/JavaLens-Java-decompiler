package com.javalens.index.text;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Reads the constant pool of a class file and nothing after it. Every text a class file holds
 * (class, member and local-variable names, descriptors, signatures, string constants) is a
 * CONSTANT_Utf8 entry in the pool, and the pool comes first, so a search that only needs the text
 * can stop inflating at the end of the pool and never touch the method bodies.
 *
 * <p>Reusable and not thread-safe: keep one per thread. After {@link #read} or {@link #parse},
 * Utf8 entry {@code k} is the bytes {@code data()[utf8Start(k) .. utf8Start(k) + utf8Length(k))}
 * in modified UTF-8.
 */
public final class ClassPool {
    /** Bit in {@link #utf8Flags}: the entry is the text of a CONSTANT_String (a string literal). */
    public static final int STRING_LITERAL = 1;

    private static final int CHUNK = 8 << 10;

    private byte[] own = new byte[16 << 10];
    private byte[] data = own;
    private int filled;
    private InputStream in;
    private int[] utf8Start = new int[256];
    private int[] utf8Len = new int[256];
    private int[] utf8Flags = new int[256];
    private int utf8Count;
    private int[] cpToUtf8 = new int[512];
    private int[] stringRefs = new int[64];
    private int stringCount;
    private int poolEnd;

    /**
     * Reads the header and constant pool from {@code in}, reading no further than needed (in
     * steps of 8 KB). Returns false when the stream is not a class file or the pool is malformed.
     */
    public boolean read(InputStream in) throws IOException {
        this.in = in;
        this.data = own;
        this.filled = 0;
        try {
            return parsePool();
        } finally {
            this.in = null;
            own = data; // keep a buffer that had to grow
        }
    }

    /** Parses the pool of a class file already in memory ({@code bytes[0 .. length)}). */
    public boolean parse(byte[] bytes, int length) {
        data = bytes;
        filled = length;
        try {
            return parsePool();
        } catch (IOException e) {
            return false; // cannot happen without a stream
        }
    }

    public byte[] data() {
        return data;
    }

    /** Bytes read so far (the pool and a little after it, for {@link #read}). */
    public int bytesRead() {
        return filled;
    }

    /** Offset just past the constant pool. */
    public int poolEnd() {
        return poolEnd;
    }

    public int utf8Count() {
        return utf8Count;
    }

    public int utf8Start(int k) {
        return utf8Start[k];
    }

    public int utf8Length(int k) {
        return utf8Len[k];
    }

    public int utf8Flags(int k) {
        return utf8Flags[k];
    }

    /** Decodes Utf8 entry {@code k} (modified UTF-8; malformed bytes become U+FFFD). */
    public String utf8(int k) {
        return decode(data, utf8Start[k], utf8Len[k]);
    }

    private boolean parsePool() throws IOException {
        utf8Count = 0;
        stringCount = 0;
        poolEnd = 0;
        if (!need(10) || u4(0) != 0xCAFEBABE) {
            return false;
        }
        int count = u2(8);
        if (cpToUtf8.length < count) {
            cpToUtf8 = new int[Math.max(count, cpToUtf8.length * 2)];
        }
        int p = 10;
        for (int i = 1; i < count; i++) {
            if (!need(p + 3)) {
                return false;
            }
            int tag = data[p] & 0xFF;
            cpToUtf8[i] = -1;
            int size;
            switch (tag) {
                case 1 -> {
                    int len = u2(p + 1);
                    if (!need(p + 3 + len)) {
                        return false;
                    }
                    addUtf8(i, p + 3, len);
                    size = 3 + len;
                }
                case 3, 4, 9, 10, 11, 12, 17, 18 -> size = 5;
                case 5, 6 -> {
                    size = 9;
                    i++; // takes two slots
                    if (i < count) {
                        cpToUtf8[i] = -1;
                    }
                }
                case 7, 16, 19, 20 -> size = 3;
                case 8 -> {
                    if (stringCount == stringRefs.length) {
                        stringRefs = Arrays.copyOf(stringRefs, stringCount * 2);
                    }
                    stringRefs[stringCount++] = u2(p + 1);
                    size = 3;
                }
                case 15 -> size = 4;
                default -> {
                    return false;
                }
            }
            p += size;
        }
        if (!need(p)) {
            return false;
        }
        poolEnd = p;
        for (int s = 0; s < stringCount; s++) {
            int cp = stringRefs[s];
            if (cp > 0 && cp < count && cpToUtf8[cp] >= 0) {
                utf8Flags[cpToUtf8[cp]] |= STRING_LITERAL;
            }
        }
        return true;
    }

    private void addUtf8(int cpIndex, int start, int len) {
        if (utf8Count == utf8Start.length) {
            int n = utf8Count * 2;
            utf8Start = Arrays.copyOf(utf8Start, n);
            utf8Len = Arrays.copyOf(utf8Len, n);
            utf8Flags = Arrays.copyOf(utf8Flags, n);
        }
        cpToUtf8[cpIndex] = utf8Count;
        utf8Start[utf8Count] = start;
        utf8Len[utf8Count] = len;
        utf8Flags[utf8Count] = 0;
        utf8Count++;
    }

    /** Makes sure {@code data[0 .. n)} is filled; false at the end of the input. */
    private boolean need(int n) throws IOException {
        if (n <= filled) {
            return true;
        }
        if (in == null) {
            return false;
        }
        if (n > data.length) {
            data = Arrays.copyOf(data, Math.max(n + CHUNK, data.length * 2));
        }
        while (filled < n) {
            int want = Math.min(data.length - filled, Math.max(n - filled, CHUNK));
            int r = in.read(data, filled, want);
            if (r < 0) {
                return false;
            }
            filled += r;
        }
        return true;
    }

    private int u2(int p) {
        return (data[p] & 0xFF) << 8 | data[p + 1] & 0xFF;
    }

    private int u4(int p) {
        return (data[p] & 0xFF) << 24 | (data[p + 1] & 0xFF) << 16 | (data[p + 2] & 0xFF) << 8 | data[p + 3] & 0xFF;
    }

    /** Decodes modified UTF-8 (as in class files); malformed sequences become U+FFFD. */
    public static String decode(byte[] b, int from, int len) {
        int end = from + len;
        boolean ascii = true;
        for (int i = from; i < end; i++) {
            if (b[i] < 0 || b[i] == 0) {
                ascii = false;
                break;
            }
        }
        if (ascii) {
            return new String(b, from, len, StandardCharsets.ISO_8859_1); // exact for ASCII
        }
        char[] out = new char[len];
        int n = 0;
        int i = from;
        while (i < end) {
            int c = b[i] & 0xFF;
            if (c < 0x80) {
                out[n++] = (char) c;
                i++;
            } else if ((c & 0xE0) == 0xC0 && i + 1 < end && (b[i + 1] & 0xC0) == 0x80) {
                out[n++] = (char) ((c & 0x1F) << 6 | b[i + 1] & 0x3F);
                i += 2;
            } else if ((c & 0xF0) == 0xE0 && i + 2 < end && (b[i + 1] & 0xC0) == 0x80 && (b[i + 2] & 0xC0) == 0x80) {
                out[n++] = (char) ((c & 0x0F) << 12 | (b[i + 1] & 0x3F) << 6 | b[i + 2] & 0x3F);
                i += 3;
            } else {
                out[n++] = '�';
                i++;
            }
        }
        return new String(out, 0, n);
    }

    /** Encodes {@code s} in modified UTF-8, the form class files use for text. */
    public static byte[] encode(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            n += c != 0 && c < 0x80 ? 1 : c < 0x800 ? 2 : 3;
        }
        byte[] out = new byte[n];
        int p = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != 0 && c < 0x80) {
                out[p++] = (byte) c;
            } else if (c < 0x800) {
                out[p++] = (byte) (0xC0 | c >> 6);
                out[p++] = (byte) (0x80 | c & 0x3F);
            } else {
                out[p++] = (byte) (0xE0 | c >> 12);
                out[p++] = (byte) (0x80 | c >> 6 & 0x3F);
                out[p++] = (byte) (0x80 | c & 0x3F);
            }
        }
        return out;
    }
}

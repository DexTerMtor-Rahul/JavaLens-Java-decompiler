package com.javalens.index.store;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * A front-coded, memory-mapped string pool. Strings are sorted, so neighbours share long prefixes
 * ({@code com/ofss/pmts/…}, {@code getTag75Line1}/{@code getTag75Line2}). They are stored in
 * blocks of {@value #BLOCK}: the first string in full, every following one as
 * (shared-prefix length, suffix length, suffix bytes) against the previous one. Lookups binary-search
 * the block heads; reading a string decodes at most one block. Nothing lives on the Java heap but
 * a small cache of recently decoded strings.
 *
 * <p>Section layout: {@code int count, PackedInts blockOffsets, int dataLength, byte[dataLength]}.
 */
public final class FrontCodedStrings implements StringPool {
    static final int BLOCK = 16;
    private static final int MAX_CACHE = 2048;
    private static final ThreadLocal<byte[][]> SCRATCH = ThreadLocal.withInitial(() -> new byte[][]{new byte[256]});

    private final int count;
    private final PackedInts offsets;
    private final ByteBuffer data;
    private final int cacheMask;
    private volatile Entry[] cache;

    private record Entry(int id, String value) {
    }

    private FrontCodedStrings(int count, PackedInts offsets, ByteBuffer data) {
        this.count = count;
        this.offsets = offsets;
        this.data = data;
        // Small pools get small caches: a workspace has hundreds of segments.
        int size = Integer.highestOneBit(Math.max(16, Math.min(MAX_CACHE, count / 8)));
        this.cacheMask = size - 1;
    }

    // ------------------------------------------------------------------ writing

    /** Writes {@code sorted} (already in pool order) as a front-coded section. */
    public static void write(DataOutputStream out, StringPool sorted) throws IOException {
        int n = sorted.size();
        int blocks = (n + BLOCK - 1) / BLOCK;
        int[] blockOffsets = new int[blocks];
        ByteArrayOutputStream bytes = new ByteArrayOutputStream((int) Math.max(1024, Math.min(n * 8L, 1 << 26)));
        byte[] prev = new byte[0];
        Cursor c = sorted.cursor();
        for (int i = 0; i < n; i++) {
            c.seek(i);
            byte[] cur = c.string().getBytes(StandardCharsets.UTF_8);
            if (i % BLOCK == 0) {
                blockOffsets[i / BLOCK] = bytes.size();
                writeVarint(bytes, cur.length);
                bytes.write(cur, 0, cur.length);
            } else {
                int shared = 0;
                int max = Math.min(prev.length, cur.length);
                while (shared < max && prev[shared] == cur[shared]) {
                    shared++;
                }
                writeVarint(bytes, shared);
                writeVarint(bytes, cur.length - shared);
                bytes.write(cur, shared, cur.length - shared);
            }
            prev = cur;
        }
        out.writeInt(n);
        PackedInts.write(out, blockOffsets);
        out.writeInt(bytes.size());
        bytes.writeTo(out);
    }

    private static void writeVarint(ByteArrayOutputStream out, int v) {
        while ((v & ~0x7F) != 0) {
            out.write((v & 0x7F) | 0x80);
            v >>>= 7;
        }
        out.write(v);
    }

    /** Maps a section at the buffer's position and advances past it. */
    public static FrontCodedStrings map(ByteBuffer buf) {
        int count = buf.getInt();
        PackedInts offsets = PackedInts.map(buf);
        int len = buf.getInt();
        ByteBuffer data = buf.slice(buf.position(), len);
        buf.position(buf.position() + len);
        return new FrontCodedStrings(count, offsets, data);
    }

    // ------------------------------------------------------------------ reading

    @Override
    public int size() {
        return count;
    }

    /** Bytes of front-coded data in the mapped file. */
    public long dataBytes() {
        return data.capacity() + offsets.dataBytes();
    }

    @Override
    public long heapBytes() {
        Entry[] c = cache;
        if (c == null) {
            return 0;
        }
        long b = 16L + 4L * c.length;
        for (Entry e : c) {
            if (e != null) {
                b += 56 + e.value().length();
            }
        }
        return b;
    }

    @Override
    public String get(int id) {
        if (id < 0) {
            return null;
        }
        if (id >= count) {
            throw new IndexOutOfBoundsException(id + " of " + count);
        }
        Entry[] c = cache;
        if (c == null) {
            c = new Entry[cacheMask + 1];
            cache = c;
        }
        int slot = id & cacheMask;
        Entry e = c[slot];
        if (e != null && e.id() == id) {
            return e.value();
        }
        String s = decode(id);
        c[slot] = new Entry(id, s);
        return s;
    }

    /** Decodes one string with a per-thread scratch buffer. */
    private String decode(int id) {
        byte[][] holder = SCRATCH.get();
        byte[] buf = holder[0];
        int block = id / BLOCK;
        int pos = offsets.get(block);
        // head: varint length + bytes
        int v = 0;
        int shift = 0;
        byte b;
        do {
            b = data.get(pos++);
            v |= (b & 0x7F) << shift;
            shift += 7;
        } while (b < 0);
        int len = v;
        if (buf.length < len) {
            buf = holder[0] = new byte[Math.max(len, buf.length * 2)];
        }
        data.get(pos, buf, 0, len);
        pos += len;
        for (int at = block * BLOCK; at < id; at++) {
            int shared = 0;
            shift = 0;
            do {
                b = data.get(pos++);
                shared |= (b & 0x7F) << shift;
                shift += 7;
            } while (b < 0);
            int suffix = 0;
            shift = 0;
            do {
                b = data.get(pos++);
                suffix |= (b & 0x7F) << shift;
                shift += 7;
            } while (b < 0);
            len = shared + suffix;
            if (buf.length < len) {
                byte[] nb = new byte[Math.max(len, buf.length * 2)];
                System.arraycopy(buf, 0, nb, 0, shared);
                buf = holder[0] = nb;
            }
            data.get(pos, buf, shared, suffix);
            pos += suffix;
        }
        return new String(buf, 0, len, StandardCharsets.UTF_8);
    }

    @Override
    public int find(String s) {
        int blocks = (count + BLOCK - 1) / BLOCK;
        Decoder d = new Decoder();
        // Last block whose head is <= s.
        int lo = 0;
        int hi = blocks - 1;
        int block = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            d.seek(mid * BLOCK);
            int c = StringPool.compare(d.string(), s);
            if (c <= 0) {
                block = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        if (block < 0) {
            return -1;
        }
        int first = block * BLOCK;
        int last = Math.min(count, first + BLOCK);
        for (int id = first; id < last; id++) {
            d.seek(id);
            int c = StringPool.compare(d.string(), s);
            if (c == 0) {
                return id;
            }
            if (c > 0) {
                return -1;
            }
        }
        return -1;
    }

    @Override
    public Cursor cursor() {
        return new Decoder();
    }

    /**
     * One pass over the data, comparing {@code s}'s UTF-8 bytes exactly. A string that shares with
     * the previous one a prefix holding the previous one's first match matches without a search;
     * otherwise the search starts where a match could first reach past the shared prefix.
     */
    @Override
    public void forEachContaining(String s, java.util.function.IntConsumer sink) {
        byte[] p = s.getBytes(StandardCharsets.UTF_8);
        int n = p.length;
        byte[] buf = new byte[256];
        int len = 0;
        int pos = 0;
        int matchEnd = Integer.MAX_VALUE; // end of the first match in the previous string; MAX_VALUE when none
        for (int id = 0; id < count; id++) {
            int shared = 0;
            if (id % BLOCK == 0) {
                pos = offsets.get(id / BLOCK);
                int v = 0;
                for (int shift = 0; ; shift += 7) {
                    byte b = data.get(pos++);
                    v |= (b & 0x7F) << shift;
                    if (b >= 0) {
                        break;
                    }
                }
                len = v;
            } else {
                int v = 0;
                for (int shift = 0; ; shift += 7) {
                    byte b = data.get(pos++);
                    v |= (b & 0x7F) << shift;
                    if (b >= 0) {
                        break;
                    }
                }
                shared = v;
                v = 0;
                for (int shift = 0; ; shift += 7) {
                    byte b = data.get(pos++);
                    v |= (b & 0x7F) << shift;
                    if (b >= 0) {
                        break;
                    }
                }
                len = shared + v;
            }
            if (buf.length < len) {
                buf = Arrays.copyOf(buf, Math.max(len, buf.length * 2));
            }
            data.get(pos, buf, shared, len - shared);
            pos += len - shared;
            if (matchEnd <= shared) {
                sink.accept(id);
                continue;
            }
            matchEnd = Integer.MAX_VALUE;
            if (n == 0) {
                matchEnd = 0;
            } else {
                byte first = p[0];
                search:
                for (int i = Math.max(0, shared - n + 1), last = len - n; i <= last; i++) {
                    if (buf[i] != first) {
                        continue;
                    }
                    for (int k = 1; k < n; k++) {
                        if (buf[i + k] != p[k]) {
                            continue search;
                        }
                    }
                    matchEnd = i + n;
                    break;
                }
            }
            if (matchEnd != Integer.MAX_VALUE) {
                sink.accept(id);
            }
        }
    }

    /** Sequential decoder: cheap when ids increase, as they do when scanning names in sorted order. */
    private final class Decoder implements Cursor {
        private byte[] buf = new byte[256];
        private int len;
        private int id = -1;
        private int pos;
        private String decoded;
        /** 1 = all ASCII, 0 = not, -1 = unknown. */
        private int ascii = -1;

        @Override
        public void seek(int target) {
            if (target == id) {
                return;
            }
            if (target < 0 || target >= count) {
                throw new IndexOutOfBoundsException(target + " of " + count);
            }
            int block = target / BLOCK;
            if (id < 0 || target < id || block != id / BLOCK) {
                pos = offsets.get(block);
                int n = readVarint();
                ensure(n, 0);
                data.get(pos, buf, 0, n);
                pos += n;
                len = n;
                id = block * BLOCK;
            }
            while (id < target) {
                int shared = readVarint();
                int suffix = readVarint();
                ensure(shared + suffix, shared);
                data.get(pos, buf, shared, suffix);
                pos += suffix;
                len = shared + suffix;
                id++;
            }
            decoded = null;
            ascii = -1;
        }

        private int readVarint() {
            int v = 0;
            int shift = 0;
            while (true) {
                byte b = data.get(pos++);
                v |= (b & 0x7F) << shift;
                if (b >= 0) {
                    return v;
                }
                shift += 7;
            }
        }

        private void ensure(int n, int keep) {
            if (buf.length < n) {
                byte[] nb = new byte[Math.max(n, buf.length * 2)];
                System.arraycopy(buf, 0, nb, 0, keep);
                buf = nb;
            }
        }

        private boolean ascii() {
            if (ascii < 0) {
                ascii = 1;
                for (int i = 0; i < len; i++) {
                    if (buf[i] < 0) {
                        ascii = 0;
                        break;
                    }
                }
            }
            return ascii == 1;
        }

        @Override
        public int length() {
            return ascii() ? len : string().length();
        }

        @Override
        public char charAt(int index) {
            if (ascii()) {
                if (index < 0 || index >= len) {
                    throw new StringIndexOutOfBoundsException(index);
                }
                return (char) buf[index];
            }
            return string().charAt(index);
        }

        @Override
        public boolean subsequenceIgnoreCase(String pattern) {
            if (!ascii() || !isAscii(pattern)) {
                return StringPool.subsequence(pattern, string());
            }
            int j = 0;
            for (int i = 0; i < pattern.length(); i++) {
                int c = lower(pattern.charAt(i));
                while (j < len && lower(buf[j]) != c) {
                    j++;
                }
                if (j++ >= len) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public int indexOfIgnoreCase(String pattern) {
            if (!ascii() || !isAscii(pattern)) {
                return StringPool.indexOfIgnoreCase(string(), pattern);
            }
            int n = pattern.length();
            outer:
            for (int i = 0; i + n <= len; i++) {
                for (int k = 0; k < n; k++) {
                    if (lower(buf[i + k]) != lower(pattern.charAt(k))) {
                        continue outer;
                    }
                }
                return i;
            }
            return -1;
        }

        @Override
        public String string() {
            if (decoded == null) {
                decoded = new String(buf, 0, len, StandardCharsets.UTF_8);
            }
            return decoded;
        }

        @Override
        public String toString() {
            return string();
        }
    }

    private static boolean isAscii(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) >= 0x80) {
                return false;
            }
        }
        return true;
    }

    private static int lower(int c) {
        return c >= 'A' && c <= 'Z' ? c + 32 : c;
    }
}

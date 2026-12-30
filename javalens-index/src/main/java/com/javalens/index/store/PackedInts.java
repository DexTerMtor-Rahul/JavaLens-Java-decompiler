package com.javalens.index.store;

import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.LongBuffer;

/**
 * Fixed-width bit-packed ints stored in a (memory-mapped) buffer. Each value is stored as
 * {@code value - min} in the fewest bits that hold {@code max - min}: a line number takes 12–16
 * bits instead of 32, a symbol kind 4. Reads are absolute and thread-safe.
 *
 * <p>Section layout: {@code int count, int min, byte bits, int words, long[words]} (big-endian).
 */
public final class PackedInts implements IntColumn {
    private final LongBuffer words;
    private final int count;
    private final int min;
    private final int bits;
    private final long mask;

    private PackedInts(LongBuffer words, int count, int min, int bits) {
        this.words = words;
        this.count = count;
        this.min = min;
        this.bits = bits;
        this.mask = bits == 64 ? -1L : (1L << bits) - 1;
    }

    /** Bits needed for unsigned values up to {@code range}. */
    static int bitsFor(long range) {
        return range <= 0 ? 0 : 64 - Long.numberOfLeadingZeros(range);
    }

    /** Writes a packed section for {@code values}. */
    public static void write(DataOutputStream out, int[] values) throws IOException {
        write(out, IntColumn.of(values));
    }

    /** Writes a packed section for {@code col}, streaming: no copy of the column is made. */
    public static void write(DataOutputStream out, IntColumn col) throws IOException {
        int n = col.size();
        long min = 0;
        long max = 0;
        if (n > 0) {
            min = Integer.MAX_VALUE;
            max = Integer.MIN_VALUE;
            for (int i = 0; i < n; i++) {
                int v = col.get(i);
                if (v < min) {
                    min = v;
                }
                if (v > max) {
                    max = v;
                }
            }
        }
        int bits = bitsFor(max - min);
        // One extra word so a read that straddles the last word never runs off the end.
        int wordCount = bits == 0 ? 0 : (int) (((long) n * bits + 63) / 64) + 1;
        out.writeInt(n);
        out.writeInt((int) min);
        out.writeByte(bits);
        out.writeInt(wordCount);
        if (bits == 0) {
            return;
        }
        WordWriter w = new WordWriter(out);
        long cur = 0;
        int used = 0;
        for (int i = 0; i < n; i++) {
            long v = col.get(i) - min;
            cur |= v << used;
            if (used + bits >= 64) {
                w.put(cur);
                int spill = used + bits - 64;
                cur = spill == 0 ? 0 : v >>> (bits - spill);
                used = spill;
            } else {
                used += bits;
            }
        }
        if (used > 0) {
            w.put(cur);
        }
        while (w.written < wordCount) {
            w.put(0);
        }
        w.flush();
    }

    /** Buffers big-endian longs into 8 KB chunks. */
    private static final class WordWriter {
        private final DataOutputStream out;
        private final byte[] chunk = new byte[8192];
        private int pos;
        int written;

        WordWriter(DataOutputStream out) {
            this.out = out;
        }

        void put(long v) throws IOException {
            if (pos == chunk.length) {
                flush();
            }
            for (int s = 56; s >= 0; s -= 8) {
                chunk[pos++] = (byte) (v >>> s);
            }
            written++;
        }

        void flush() throws IOException {
            out.write(chunk, 0, pos);
            pos = 0;
        }
    }

    /** Maps a section at the buffer's position and advances past it. */
    public static PackedInts map(ByteBuffer buf) {
        int n = buf.getInt();
        int min = buf.getInt();
        int bits = buf.get();
        int wordCount = buf.getInt();
        LongBuffer words = buf.slice(buf.position(), wordCount * 8).asLongBuffer();
        buf.position(buf.position() + wordCount * 8);
        return new PackedInts(words, n, min, bits);
    }

    @Override
    public int get(int i) {
        if (i < 0 || i >= count) {
            throw new IndexOutOfBoundsException(i + " of " + count);
        }
        if (bits == 0) {
            return min;
        }
        long bitPos = (long) i * bits;
        int word = (int) (bitPos >>> 6);
        int shift = (int) (bitPos & 63);
        long v = words.get(word) >>> shift;
        if (shift + bits > 64) {
            v |= words.get(word + 1) << (64 - shift);
        }
        return (int) ((v & mask) + min);
    }

    @Override
    public int size() {
        return count;
    }

    @Override
    public long heapBytes() {
        return 0;
    }

    /** Bytes of packed data in the mapped file. */
    public long dataBytes() {
        return (long) words.capacity() * 8;
    }

    public int bitsPerValue() {
        return bits;
    }
}

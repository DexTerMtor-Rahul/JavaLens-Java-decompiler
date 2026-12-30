package com.javalens.index.store;

import org.roaringbitmap.buffer.ImmutableRoaringBitmap;

import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.LongBuffer;
import java.util.Arrays;

/**
 * Trigram postings: sorted trigram keys, each with a Roaring bitmap of the symbols whose name
 * contains it. Mapped postings hand out {@link ImmutableRoaringBitmap} views that read the file
 * in place, so no bitmap is ever copied onto the heap.
 *
 * <p>Section layout: {@code int count, long[count] keys, PackedInts offsets(count + 1),
 * int dataLength, byte[dataLength]} (bitmaps in the portable Roaring format).
 */
public interface Postings {

    int size();

    /** Index of {@code key}, or -1. */
    int find(long key);

    long key(int i);

    /** The bitmap at index {@code i}. */
    ImmutableRoaringBitmap get(int i);

    /** Bytes held on the Java heap. */
    long heapBytes();

    /** Serialized size of bitmap {@code i}. */
    int serializedSize(int i);

    /** Writes bitmap {@code i} in the portable Roaring format. */
    void serialize(int i, DataOutputStream out) throws IOException;

    static Postings of(long[] sortedKeys, ImmutableRoaringBitmap[] bitmaps) {
        return new HeapPostings(sortedKeys, bitmaps);
    }

    static void write(DataOutputStream out, Postings p) throws IOException {
        int n = p.size();
        out.writeInt(n);
        for (int i = 0; i < n; i++) {
            out.writeLong(p.key(i));
        }
        int[] offsets = new int[n + 1];
        long total = 0;
        for (int i = 0; i < n; i++) {
            offsets[i] = (int) total;
            total += p.serializedSize(i);
            if (total > Integer.MAX_VALUE) {
                throw new IOException("Trigram postings exceed 2 GB");
            }
        }
        offsets[n] = (int) total;
        PackedInts.write(out, offsets);
        out.writeInt((int) total);
        for (int i = 0; i < n; i++) {
            p.serialize(i, out);
        }
    }

    /** Maps a section at the buffer's position and advances past it. */
    static Postings map(ByteBuffer buf) {
        int n = buf.getInt();
        LongBuffer keys = buf.slice(buf.position(), n * 8).asLongBuffer();
        buf.position(buf.position() + n * 8);
        PackedInts offsets = PackedInts.map(buf);
        int len = buf.getInt();
        ByteBuffer data = buf.slice(buf.position(), len);
        buf.position(buf.position() + len);
        return new MappedPostings(keys, offsets, data);
    }

    /** Postings on the heap, as the builder produces them. */
    final class HeapPostings implements Postings {
        private final long[] keys;
        private final ImmutableRoaringBitmap[] bitmaps;

        HeapPostings(long[] keys, ImmutableRoaringBitmap[] bitmaps) {
            this.keys = keys;
            this.bitmaps = bitmaps;
        }

        @Override
        public int size() {
            return keys.length;
        }

        @Override
        public int find(long key) {
            int i = Arrays.binarySearch(keys, key);
            return i >= 0 ? i : -1;
        }

        @Override
        public long key(int i) {
            return keys[i];
        }

        @Override
        public ImmutableRoaringBitmap get(int i) {
            return bitmaps[i];
        }

        @Override
        public int serializedSize(int i) {
            return bitmaps[i].serializedSizeInBytes();
        }

        @Override
        public void serialize(int i, DataOutputStream out) throws IOException {
            bitmaps[i].serialize(out);
        }

        @Override
        public long heapBytes() {
            long b = 16L + 8L * keys.length + 16L + 4L * bitmaps.length;
            for (ImmutableRoaringBitmap r : bitmaps) {
                b += r.serializedSizeInBytes() + 48;
            }
            return b;
        }
    }

    /** Postings read in place from a mapped segment file. */
    final class MappedPostings implements Postings {
        private final LongBuffer keys;
        private final PackedInts offsets;
        private final ByteBuffer data;

        MappedPostings(LongBuffer keys, PackedInts offsets, ByteBuffer data) {
            this.keys = keys;
            this.offsets = offsets;
            this.data = data;
        }

        @Override
        public int size() {
            return keys.capacity();
        }

        @Override
        public int find(long key) {
            int lo = 0;
            int hi = keys.capacity() - 1;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                long k = keys.get(mid);
                if (k < key) {
                    lo = mid + 1;
                } else if (k > key) {
                    hi = mid - 1;
                } else {
                    return mid;
                }
            }
            return -1;
        }

        @Override
        public long key(int i) {
            return keys.get(i);
        }

        @Override
        public ImmutableRoaringBitmap get(int i) {
            int from = offsets.get(i);
            int to = offsets.get(i + 1);
            return new ImmutableRoaringBitmap(data.slice(from, to - from));
        }

        @Override
        public long heapBytes() {
            return 0;
        }

        @Override
        public int serializedSize(int i) {
            return offsets.get(i + 1) - offsets.get(i);
        }

        /**
         * Copies the stored bytes. (ImmutableRoaringBitmap.serialize on a mapped buffer writes
         * through a channel it closes, which would close our output stream.)
         */
        @Override
        public void serialize(int i, DataOutputStream out) throws IOException {
            int from = offsets.get(i);
            int len = offsets.get(i + 1) - from;
            byte[] chunk = new byte[Math.min(len, 1 << 16)];
            for (int done = 0; done < len; ) {
                int k = Math.min(chunk.length, len - done);
                data.get(from + done, chunk, 0, k);
                out.write(chunk, 0, k);
                done += k;
            }
        }
    }
}

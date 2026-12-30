package com.javalens.index.store;

import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * Encodings for segment columns. Each section starts with a one-byte tag:
 * <ul>
 *   <li>{@code PACKED}: {@link PackedInts};</li>
 *   <li>{@code DICT}: a small palette of distinct values plus packed palette indexes (symbol
 *       flags: a few hundred distinct values, so 8–10 bits instead of 30);</li>
 *   <li>{@code BACKREF}: values that point back to an earlier row, stored as {@code row - value}
 *       (0 for -1): a member's parent type is a few rows above it;</li>
 *   <li>{@code IDENTITY}: the column is {@code 0, 1, 2, …} and stores nothing;</li>
 *   <li>{@code RUNS}: run starts plus one value per run, for columns that repeat a value over
 *       long stretches (a member's owner and entry path are its class's; references sorted by
 *       source share their {@code from}). A read is a binary search over the run starts.</li>
 * </ul>
 */
public final class Columns {
    private static final byte PACKED = 0;
    private static final byte DICT = 1;
    private static final byte BACKREF = 2;
    private static final byte IDENTITY = 3;
    private static final byte RUNS = 4;
    private static final int MAX_PALETTE = 1 << 16;

    private Columns() {
    }

    public static void writePacked(DataOutputStream out, IntColumn c) throws IOException {
        out.writeByte(PACKED);
        PackedInts.write(out, c);
    }

    /** Dictionary-encodes {@code c} when it has few distinct values, else packs it. */
    public static void writeDict(DataOutputStream out, IntColumn c) throws IOException {
        int[] palette = distinct(c);
        if (palette == null) {
            writePacked(out, c);
            return;
        }
        out.writeByte(DICT);
        out.writeInt(palette.length);
        for (int v : palette) {
            out.writeInt(v);
        }
        PackedInts.write(out, new IntColumn() {
            @Override
            public int get(int i) {
                return Arrays.binarySearch(palette, c.get(i));
            }

            @Override
            public int size() {
                return c.size();
            }

            @Override
            public long heapBytes() {
                return 0;
            }
        });
    }

    /** Sorted distinct values, or null when there are more than {@link #MAX_PALETTE}. */
    private static int[] distinct(IntColumn c) {
        // Kept sorted; palettes are small (hundreds), so insertion is cheap and nothing is boxed.
        int[] palette = new int[64];
        int n = 0;
        int last = 0;
        boolean any = false;
        for (int i = 0; i < c.size(); i++) {
            int v = c.get(i);
            if (any && v == last) {
                continue;
            }
            any = true;
            last = v;
            int at = Arrays.binarySearch(palette, 0, n, v);
            if (at >= 0) {
                continue;
            }
            if (n == MAX_PALETTE) {
                return null;
            }
            at = -at - 1;
            if (n == palette.length) {
                palette = Arrays.copyOf(palette, n * 2);
            }
            System.arraycopy(palette, at, palette, at + 1, n - at);
            palette[at] = v;
            n++;
        }
        return Arrays.copyOf(palette, n);
    }

    /** Stores {@code row - value} when every value is -1 or an earlier row, else packs it. */
    public static void writeBackRef(DataOutputStream out, IntColumn c) throws IOException {
        for (int i = 0; i < c.size(); i++) {
            int v = c.get(i);
            if (v >= i || v < -1) {
                writePacked(out, c);
                return;
            }
        }
        out.writeByte(BACKREF);
        PackedInts.write(out, new IntColumn() {
            @Override
            public int get(int i) {
                int v = c.get(i);
                return v < 0 ? 0 : i - v;
            }

            @Override
            public int size() {
                return c.size();
            }

            @Override
            public long heapBytes() {
                return 0;
            }
        });
    }

    /** Stores nothing for an identity permutation (references already in source order), else packs it. */
    public static void writeOrder(DataOutputStream out, IntColumn c) throws IOException {
        int n = c.size();
        for (int i = 0; i < n; i++) {
            if (c.get(i) != i) {
                writePacked(out, c);
                return;
            }
        }
        out.writeByte(IDENTITY);
        out.writeInt(n);
    }

    /** Run-length encodes {@code c} when its runs average at least 4 rows, else packs it. */
    public static void writeRuns(DataOutputStream out, IntColumn c) throws IOException {
        int n = c.size();
        int runs = 0;
        for (int i = 0; i < n; i++) {
            if (i == 0 || c.get(i) != c.get(i - 1)) {
                runs++;
            }
        }
        if (n == 0 || runs * 4L > n) {
            writePacked(out, c);
            return;
        }
        int[] starts = new int[runs];
        int[] values = new int[runs];
        int r = 0;
        for (int i = 0; i < n; i++) {
            int v = c.get(i);
            if (i == 0 || v != values[r - 1]) {
                starts[r] = i;
                values[r++] = v;
            }
        }
        out.writeByte(RUNS);
        out.writeInt(n);
        PackedInts.write(out, starts);
        PackedInts.write(out, values);
    }

    /** Maps the column section at the buffer's position and advances past it. */
    public static IntColumn map(ByteBuffer buf) {
        byte tag = buf.get();
        return switch (tag) {
            case PACKED -> PackedInts.map(buf);
            case DICT -> {
                int[] palette = new int[buf.getInt()];
                for (int i = 0; i < palette.length; i++) {
                    palette[i] = buf.getInt();
                }
                PackedInts idx = PackedInts.map(buf);
                yield new DictColumn(palette, idx);
            }
            case BACKREF -> new BackRefColumn(PackedInts.map(buf));
            case IDENTITY -> new IdentityColumn(buf.getInt());
            case RUNS -> {
                int n = buf.getInt();
                yield new RunsColumn(n, PackedInts.map(buf), PackedInts.map(buf));
            }
            default -> throw new IllegalStateException("Unknown column encoding " + tag);
        };
    }

    private record DictColumn(int[] palette, PackedInts idx) implements IntColumn {
        @Override
        public int get(int i) {
            return palette[idx.get(i)];
        }

        @Override
        public int size() {
            return idx.size();
        }

        @Override
        public long heapBytes() {
            return 16L + 4L * palette.length;
        }
    }

    private record BackRefColumn(PackedInts deltas) implements IntColumn {
        @Override
        public int get(int i) {
            int d = deltas.get(i);
            return d == 0 ? -1 : i - d;
        }

        @Override
        public int size() {
            return deltas.size();
        }

        @Override
        public long heapBytes() {
            return 0;
        }
    }

    private record RunsColumn(int size, PackedInts starts, PackedInts values) implements IntColumn {
        @Override
        public int get(int i) {
            if (i < 0 || i >= size) {
                throw new IndexOutOfBoundsException(i + " of " + size);
            }
            // Last run starting at or before i.
            int lo = 0;
            int hi = starts.size() - 1;
            while (lo < hi) {
                int mid = (lo + hi + 1) >>> 1;
                if (starts.get(mid) <= i) {
                    lo = mid;
                } else {
                    hi = mid - 1;
                }
            }
            return values.get(lo);
        }

        @Override
        public long heapBytes() {
            return 0;
        }
    }

    private record IdentityColumn(int size) implements IntColumn {
        @Override
        public int get(int i) {
            if (i < 0 || i >= size) {
                throw new IndexOutOfBoundsException(i + " of " + size);
            }
            return i;
        }

        @Override
        public long heapBytes() {
            return 0;
        }
    }
}

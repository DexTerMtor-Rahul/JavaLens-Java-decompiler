package com.javalens.index.store;

import org.junit.jupiter.api.Test;
import org.roaringbitmap.buffer.ImmutableRoaringBitmap;
import org.roaringbitmap.buffer.MutableRoaringBitmap;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

class StoreTest {

    @FunctionalInterface
    interface Writer {
        void write(DataOutputStream out) throws IOException;
    }

    /** Writes a section followed by a sentinel, maps it, and checks the reader stops exactly at the sentinel. */
    private static ByteBuffer roundTrip(Writer w) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            w.write(out);
            out.writeInt(0xCAFEBABE);
        }
        return ByteBuffer.wrap(bytes.toByteArray());
    }

    private static void assertSentinel(ByteBuffer buf) {
        assertThat(buf.getInt()).as("reader consumed exactly its section").isEqualTo(0xCAFEBABE);
    }

    @Test
    void packedIntsAtEveryBitWidth() throws IOException {
        Random rnd = new Random(42);
        for (int bits = 0; bits <= 32; bits++) {
            for (int n : new int[]{0, 1, 7, 64, 1000}) {
                long range = bits == 0 ? 0 : (1L << bits) - 1;
                int min = bits == 32 ? Integer.MIN_VALUE : -3;
                int[] values = new int[n];
                for (int i = 0; i < n; i++) {
                    values[i] = (int) (min + (range == 0 ? 0 : Math.floorMod(rnd.nextLong(), range + 1)));
                }
                if (n > 1 && bits > 0) {
                    values[0] = min;
                    values[1] = (int) (min + range); // force the full width
                }
                ByteBuffer buf = roundTrip(out -> PackedInts.write(out, values));
                PackedInts p = PackedInts.map(buf);
                assertSentinel(buf);
                assertThat(p.size()).isEqualTo(n);
                if (n > 1) {
                    assertThat(p.bitsPerValue()).as("bits for width %d", bits).isEqualTo(bits);
                }
                for (int i = 0; i < n; i++) {
                    assertThat(p.get(i)).as("bits %d, value %d", bits, i).isEqualTo(values[i]);
                }
            }
        }
    }

    @Test
    void packedIntsExtremes() throws IOException {
        int[] values = {Integer.MIN_VALUE, Integer.MAX_VALUE, 0, -1, 1};
        ByteBuffer buf = roundTrip(out -> PackedInts.write(out, values));
        PackedInts p = PackedInts.map(buf);
        assertSentinel(buf);
        assertThat(p.toArray()).containsExactly(values);
    }

    @Test
    void columnEncodings() throws IOException {
        // Dictionary: few distinct, large values (symbol flags).
        int[] flags = new int[5000];
        int[] palette = {1, 1 << 28, (1 << 28) | 9, 1 << 29, 0x20000 | 1};
        for (int i = 0; i < flags.length; i++) {
            flags[i] = palette[(i * 7) % palette.length];
        }
        // Back references: -1 or an earlier row (parents).
        int[] parents = new int[5000];
        for (int i = 0; i < parents.length; i++) {
            parents[i] = i % 50 == 0 ? -1 : i - 1 - (i % 13 == 0 ? Math.min(i - 1, 40) : 0);
        }
        int[] identity = new int[3000];
        Arrays.setAll(identity, i -> i);
        int[] notIdentity = identity.clone();
        notIdentity[10] = 11;
        notIdentity[11] = 10;
        int[] badParents = {-1, 0, 5}; // forward reference: must fall back to plain packing
        int[] runs = new int[4000];
        for (int i = 0; i < runs.length; i++) {
            runs[i] = (i / 37) * 3 - 5; // long stretches of one value, as owners within a class
        }
        int[] noRuns = {1, 2, 3, 4, 5, 6, 7, 8}; // must fall back to plain packing

        ByteBuffer buf = roundTrip(out -> {
            Columns.writeDict(out, IntColumn.of(flags));
            Columns.writeBackRef(out, IntColumn.of(parents));
            Columns.writeOrder(out, IntColumn.of(identity));
            Columns.writeOrder(out, IntColumn.of(notIdentity));
            Columns.writeBackRef(out, IntColumn.of(badParents));
            Columns.writePacked(out, IntColumn.of(new int[0]));
            Columns.writeRuns(out, IntColumn.of(runs));
            Columns.writeRuns(out, IntColumn.of(noRuns));
            Columns.writeRuns(out, IntColumn.of(new int[0]));
            Columns.writeRuns(out, IntColumn.of(new int[]{9, 9, 9, 9, 9, 9, 9, 9, 9}));
        });
        assertThat(Columns.map(buf).toArray()).containsExactly(flags);
        assertThat(Columns.map(buf).toArray()).containsExactly(parents);
        IntColumn id = Columns.map(buf);
        assertThat(id.toArray()).containsExactly(identity);
        assertThat(id.heapBytes()).isZero();
        assertThat(Columns.map(buf).toArray()).containsExactly(notIdentity);
        assertThat(Columns.map(buf).toArray()).containsExactly(badParents);
        assertThat(Columns.map(buf).size()).isZero();
        assertThat(Columns.map(buf).toArray()).containsExactly(runs);
        assertThat(Columns.map(buf).toArray()).containsExactly(noRuns);
        assertThat(Columns.map(buf).size()).isZero();
        assertThat(Columns.map(buf).toArray()).containsExactly(9, 9, 9, 9, 9, 9, 9, 9, 9);
        assertSentinel(buf);
    }

    private static String[] samplePool() {
        TreeSet<String> set = new TreeSet<>(StringPool::compare);
        set.addAll(List.of("", "a", "A", "B", "b", "Ä", "äbc", "über", "Über", "日本語", "日本", "naïve", "zz",
                "com/ofss/pmts/Foo", "com/ofss/pmts/FooBar", "com/ofss/pmts/foo", "getTag75Line1", "getTag75Line2",
                "getTag75Line10", "x\u0000y", "emoji😀name", "OrderService", "orderService", "ORDERSERVICE"));
        Random rnd = new Random(3);
        for (int i = 0; i < 3000; i++) {
            StringBuilder sb = new StringBuilder("com/acme/");
            int len = 1 + rnd.nextInt(30);
            for (int k = 0; k < len; k++) {
                sb.append((char) (rnd.nextInt(10) == 0 ? 'A' + rnd.nextInt(26) : 'a' + rnd.nextInt(26)));
            }
            set.add(sb.toString());
        }
        // A string longer than the decoder's initial 256-byte buffer.
        set.add("long/" + "x".repeat(700));
        set.add("long/" + "x".repeat(700) + "y");
        return set.toArray(new String[0]);
    }

    @Test
    void frontCodedStringsRoundTrip() throws IOException {
        String[] sorted = samplePool();
        ByteBuffer buf = roundTrip(out -> FrontCodedStrings.write(out, StringPool.of(sorted)));
        FrontCodedStrings pool = FrontCodedStrings.map(buf);
        assertSentinel(buf);
        assertThat(pool.size()).isEqualTo(sorted.length);
        for (int i = 0; i < sorted.length; i++) {
            assertThat(pool.get(i)).isEqualTo(sorted[i]);
            assertThat(pool.get(i)).as("cached").isEqualTo(sorted[i]);
            assertThat(pool.find(sorted[i])).as("find %s", sorted[i]).isEqualTo(i);
        }
        assertThat(pool.get(-1)).isNull();
        assertThat(pool.find("not-in-pool")).isEqualTo(-1);
        assertThat(pool.find("0")).isEqualTo(-1);
        assertThat(pool.find("￿")).isEqualTo(-1);
        assertThat(pool.find("orderservice")).as("case matters for exact lookup").isEqualTo(-1);

        // Sequential and random cursor access agree with the strings.
        StringPool.Cursor seq = pool.cursor();
        for (int i = 0; i < sorted.length; i++) {
            seq.seek(i);
            assertThat(seq.string()).isEqualTo(sorted[i]);
            assertThat(seq.length()).isEqualTo(sorted[i].length());
            assertThat(seq.toString()).isEqualTo(sorted[i]);
            for (int c = 0; c < sorted[i].length(); c++) {
                assertThat(seq.charAt(c)).isEqualTo(sorted[i].charAt(c));
            }
        }
        StringPool.Cursor rnd = pool.cursor();
        Random r = new Random(5);
        String[] patterns = {"ord", "ORD", "oS", "ü", "日本", "75L", "line1", "", "zzzzzz", "x\u0000", "😀"};
        for (int k = 0; k < 4000; k++) {
            int i = r.nextInt(sorted.length);
            rnd.seek(i);
            assertThat(rnd.string()).isEqualTo(sorted[i]);
            for (String p : patterns) {
                assertThat(rnd.indexOfIgnoreCase(p)).as("indexOf %s in %s", p, sorted[i])
                        .isEqualTo(StringPool.indexOfIgnoreCase(sorted[i], p));
                assertThat(rnd.subsequenceIgnoreCase(p)).as("subsequence %s in %s", p, sorted[i])
                        .isEqualTo(StringPool.subsequence(p, sorted[i]));
            }
        }
    }

    @Test
    void frontCodedEmptyPool() throws IOException {
        ByteBuffer buf = roundTrip(out -> FrontCodedStrings.write(out, StringPool.of(new String[0])));
        FrontCodedStrings pool = FrontCodedStrings.map(buf);
        assertSentinel(buf);
        assertThat(pool.size()).isZero();
        assertThat(pool.find("a")).isEqualTo(-1);
    }

    @Test
    void postingsRoundTrip() throws IOException {
        long[] keys = {3, 17, 1L << 40, Long.MAX_VALUE};
        List<ImmutableRoaringBitmap> list = new ArrayList<>();
        list.add(MutableRoaringBitmap.bitmapOf(1, 2, 3));
        list.add(MutableRoaringBitmap.bitmapOfRange(0, 100_000)); // run container
        MutableRoaringBitmap sparse = new MutableRoaringBitmap();
        for (int i = 0; i < 5000; i++) {
            sparse.add(i * 97);
        }
        list.add(sparse);
        list.add(new MutableRoaringBitmap());
        Postings heap = Postings.of(keys, list.toArray(new ImmutableRoaringBitmap[0]));
        ByteBuffer buf = roundTrip(out -> Postings.write(out, heap));
        Postings mapped = Postings.map(buf);
        assertSentinel(buf);
        assertThat(mapped.size()).isEqualTo(keys.length);
        for (int i = 0; i < keys.length; i++) {
            assertThat(mapped.find(keys[i])).isEqualTo(i);
            assertThat(mapped.key(i)).isEqualTo(keys[i]);
            assertThat(mapped.get(i).toArray()).containsExactly(list.get(i).toArray());
        }
        assertThat(mapped.find(4)).isEqualTo(-1);
        assertThat(mapped.heapBytes()).isZero();
    }
}

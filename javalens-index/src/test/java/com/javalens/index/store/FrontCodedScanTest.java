package com.javalens.index.store;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/** The one-pass substring scan of a front-coded pool must find what {@code String.contains} finds. */
class FrontCodedScanTest {

    @Test
    void findsTheSameStringsAsContains() throws IOException {
        Random r = new Random(3);
        String alphabet = "abcab_é中";
        TreeSet<String> set = new TreeSet<>(StringPool::compare);
        while (set.size() < 3000) {
            StringBuilder sb = new StringBuilder();
            for (int i = 1 + r.nextInt(14); i > 0; i--) {
                sb.append(alphabet.charAt(r.nextInt(alphabet.length())));
            }
            set.add(sb.toString());
        }
        String[] sorted = set.toArray(new String[0]);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        FrontCodedStrings.write(new DataOutputStream(bytes), StringPool.of(sorted));
        FrontCodedStrings pool = FrontCodedStrings.map(ByteBuffer.wrap(bytes.toByteArray()));
        List<String> patterns = new ArrayList<>(List.of("a", "ab", "aba", "b_", "é", "中a", "abcabc", "zz", "é中é"));
        for (int i = 0; i < 300; i++) {
            String s = sorted[r.nextInt(sorted.length)];
            int from = r.nextInt(s.length());
            patterns.add(s.substring(from, from + 1 + r.nextInt(s.length() - from)));
        }
        for (String p : patterns) {
            List<Integer> expected = new ArrayList<>();
            for (int id = 0; id < sorted.length; id++) {
                if (sorted[id].contains(p)) {
                    expected.add(id);
                }
            }
            List<Integer> actual = new ArrayList<>();
            pool.forEachContaining(p, actual::add);
            assertThat(actual).as(p).isEqualTo(expected);
        }
    }
}

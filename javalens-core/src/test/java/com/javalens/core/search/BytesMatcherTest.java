package com.javalens.core.search;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

class BytesMatcherTest {

    @Test
    void oneAndManyWordsAgreeWithStringContainsIgnoringAsciiCase() {
        Random rnd = new Random(42);
        String alphabet = "abcAB_$xyzXYZ/;é";
        for (int round = 0; round < 400; round++) {
            StringBuilder hay = new StringBuilder();
            int len = rnd.nextInt(120);
            for (int i = 0; i < len; i++) {
                hay.append(alphabet.charAt(rnd.nextInt(alphabet.length())));
            }
            int count = 1 + rnd.nextInt(5);
            List<String> words = new ArrayList<>();
            for (int w = 0; w < count; w++) {
                StringBuilder sb = new StringBuilder();
                int wl = 1 + rnd.nextInt(4);
                for (int i = 0; i < wl; i++) {
                    sb.append(Character.toLowerCase(alphabet.charAt(rnd.nextInt(alphabet.length()))));
                }
                if (!words.contains(sb.toString())) {
                    words.add(sb.toString());
                }
            }
            byte[] bytes = hay.toString().getBytes(StandardCharsets.UTF_8);
            long expected = 0;
            String folded = fold(hay.toString());
            for (int i = 0; i < words.size(); i++) {
                if (folded.contains(words.get(i))) {
                    expected |= 1L << i;
                }
            }
            BytesMatcher m = new BytesMatcher(words);
            assertThat(m.scan(bytes, 0, bytes.length, 0)).as("%s in %s", words, hay).isEqualTo(expected);
            for (int i = 0; i < words.size(); i++) {
                BytesMatcher one = new BytesMatcher(List.of(words.get(i)));
                assertThat(one.scan(bytes, 0, bytes.length, 0) != 0).as("%s in %s", words.get(i), hay)
                        .isEqualTo(folded.contains(words.get(i)));
            }
        }
    }

    private static String fold(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) {
            b.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        return b.toString();
    }

    @Test
    void rangesAndCaseAreRespected() {
        byte[] b = "xxPLACEorderyy".getBytes(StandardCharsets.US_ASCII);
        BytesMatcher m = new BytesMatcher(List.of("placeorder"));
        assertThat(m.scan(b, 0, b.length, 0)).isEqualTo(1);
        assertThat(m.scan(b, 3, b.length, 0)).isZero();
        BytesMatcher two = new BytesMatcher(List.of("order", "yy"));
        assertThat(two.scan(b, 0, 12, 0)).isEqualTo(1);
        assertThat(two.scan(b, 0, b.length, 0)).isEqualTo(3);
        assertThat(two.all()).isEqualTo(3);
        assertThat("Größe".toLowerCase(Locale.ROOT)).isEqualTo("größe");
    }
}

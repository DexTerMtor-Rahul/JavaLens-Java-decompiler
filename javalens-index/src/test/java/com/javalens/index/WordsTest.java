package com.javalens.index;

import com.javalens.index.text.Words;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;

/** The reusable word collector must give the same words as splitting into a plain set. */
class WordsTest {

    private static Set<String> expected(String text) {
        Set<String> set = new HashSet<>();
        Words.split(text, w -> set.add(Words.foldAscii(w)));
        return set;
    }

    private static Set<String> actual(String text) {
        return Set.of(Words.ofUtf8(text.getBytes(StandardCharsets.UTF_8), UnaryOperator.identity()));
    }

    @Test
    void collectsDistinctLowerCasedWords() {
        assertThat(actual("Foo foo FOO bar_1 $x a.b-c")).containsExactlyInAnyOrder("foo", "bar_1", "$x", "a", "b", "c");
        assertThat(actual("Größe GRÖSSE grösse size SIZE")).isEqualTo(expected("Größe GRÖSSE grösse size SIZE"));
        assertThat(actual("")).isEmpty();
    }

    @Test
    void agreesWithASetAcrossGrowthAndReuse() {
        Random r = new Random(7);
        String alphabet = "abcAB_$xyz0189 .;(\n";
        for (int round = 0; round < 40; round++) {
            int n = round == 10 ? 1_500_000 : round % 5 == 0 ? 200_000 : r.nextInt(3000);
            StringBuilder sb = new StringBuilder(n);
            for (int i = 0; i < n; i++) {
                sb.append(alphabet.charAt(r.nextInt(alphabet.length())));
            }
            if (round % 7 == 3) {
                sb.append(" ünïcode Wörd");
            }
            String text = sb.toString();
            String[] words = Words.ofUtf8(text.getBytes(StandardCharsets.UTF_8), UnaryOperator.identity());
            assertThat(words).doesNotHaveDuplicates();
            assertThat(Set.of(words)).isEqualTo(expected(text));
        }
    }

    private static final byte[][] PIECES = {
            {'a'}, {'Z'}, {'_'}, {'$'}, {'7'}, {' '}, {'.'}, {'\n'},
            {(byte) 0xC3, (byte) 0xA9}, {(byte) 0xC3, (byte) 0x89}, {(byte) 0xD8, (byte) 0xB9},
            {(byte) 0xE4, (byte) 0xB8, (byte) 0xAD}, {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF},
            {(byte) 0xE2, (byte) 0x80, (byte) 0x8B}, {(byte) 0xE2, (byte) 0x80, (byte) 0x94},
            {(byte) 0xF0, (byte) 0x9F, (byte) 0x98, (byte) 0x80}, {(byte) 0xC0, (byte) 0x80},
            {(byte) 0xED, (byte) 0xA0, (byte) 0xBD}, {(byte) 0xE0, (byte) 0x80, (byte) 0xAF},
            {(byte) 0x80}, {(byte) 0xFF}, {(byte) 0xE4, (byte) 0xB8}, {(byte) 0xC3},
    };

    @Test
    void bytesGiveTheWordsOfTheDecodedText() {
        Random r = new Random(11);
        for (int round = 0; round < 2000; round++) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            for (int i = r.nextInt(40); i > 0; i--) {
                out.writeBytes(PIECES[r.nextInt(PIECES.length)]);
            }
            byte[] bytes = out.toByteArray();
            String[] words = Words.ofUtf8(bytes, UnaryOperator.identity());
            assertThat(words).doesNotHaveDuplicates();
            assertThat(Set.of(words)).as("%s", java.util.HexFormat.of().formatHex(bytes))
                    .isEqualTo(expected(new String(bytes, StandardCharsets.UTF_8)));
        }
    }

    @Test
    void modifiedUtf8GivesTheWordsOfTheString() throws IOException {
        Random r = new Random(5);
        String chars = "aZ_$9 .\u0000\u00e9\u00c9\u0639\u4e2d\ufeff\u200b\u2014";
        for (int round = 0; round < 2000; round++) {
            StringBuilder sb = new StringBuilder();
            for (int i = r.nextInt(30); i > 0; i--) {
                if (r.nextInt(8) == 0) {
                    sb.appendCodePoint(0x1F600 + r.nextInt(40));
                } else {
                    sb.append(chars.charAt(r.nextInt(chars.length())));
                }
            }
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            new DataOutputStream(buf).writeUTF(sb.toString());
            byte[] bytes = buf.toByteArray();
            Words.Collector c = Words.collector();
            Words.collectUtf8(bytes, 2, bytes.length, c);
            assertThat(Set.of(c.toArray(UnaryOperator.identity()))).isEqualTo(expected(sb.toString()));
        }
    }
}

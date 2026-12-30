package com.javalens.index;

import com.javalens.index.build.ClassIndexer;
import com.javalens.index.text.ClassPool;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;

class ClassPoolTest {

    /** Long and double constants take two pool slots; text after them must still be read right. */
    @SuppressWarnings("unused")
    static final class Sample {
        static final long BIG = 1234567890123L;
        static final double HALF = 0.5;
        static final String CAFE = "café ✓ \u0000 end";
        static final String QUEUE = "jms/MESSAGE_GENERATE_Q";

        String afterLongs() {
            return "after longs " + BIG + HALF;
        }
    }

    private static byte[] bytesOf(Class<?> c) throws IOException {
        try (InputStream in = c.getResourceAsStream("/" + c.getName().replace('.', '/') + ".class")) {
            return in.readAllBytes();
        }
    }

    private static List<String> texts(ClassPool p) {
        List<String> out = new ArrayList<>();
        for (int k = 0; k < p.utf8Count(); k++) {
            out.add(p.utf8(k));
        }
        return out;
    }

    @Test
    void readsEveryTextAndStopsAtTheEndOfThePool() throws IOException {
        byte[] bytes = bytesOf(Sample.class);
        ClassPool p = new ClassPool();
        assertThat(p.parse(bytes, bytes.length)).isTrue();
        List<String> all = texts(p);
        assertThat(all).contains("café ✓ \u0000 end", "jms/MESSAGE_GENERATE_Q", "afterLongs", "BIG", "HALF");
        int poolEnd = p.poolEnd();
        assertThat(poolEnd).isLessThan(bytes.length);

        // Streaming: reads no more than the pool plus one 8 KB step, and finds the same texts.
        int[] served = {0};
        InputStream in = new ByteArrayInputStream(bytes) {
            @Override
            public synchronized int read(byte[] b, int off, int len) {
                int r = super.read(b, off, Math.min(len, 100));
                served[0] += Math.max(0, r);
                return r;
            }
        };
        ClassPool s = new ClassPool();
        assertThat(s.read(in)).isTrue();
        assertThat(texts(s)).isEqualTo(all);
        assertThat(served[0]).isLessThanOrEqualTo(poolEnd + 100);
        assertThat(s.bytesRead()).isEqualTo(served[0]);

        // The pool marks which texts are string literals.
        boolean literal = false;
        for (int k = 0; k < s.utf8Count(); k++) {
            if (s.utf8(k).equals("jms/MESSAGE_GENERATE_Q")) {
                literal = (s.utf8Flags(k) & ClassPool.STRING_LITERAL) != 0;
            }
        }
        assertThat(literal).isTrue();
    }

    @Test
    void modifiedUtf8RoundTripsAndBadInputIsRejected() {
        String s = "a\u0000é✓😀z";
        byte[] enc = ClassPool.encode(s);
        assertThat(enc[1] & 0xFF).isEqualTo(0xC0); // NUL is two bytes in modified UTF-8
        assertThat(ClassPool.decode(enc, 0, enc.length)).isEqualTo(s);
        ClassPool p = new ClassPool();
        assertThat(p.parse(new byte[]{1, 2, 3}, 3)).isFalse();
        byte[] truncated = {(byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE, 0, 0, 0, 52, 0, 5, 1, 0, 9, 'a'};
        assertThat(p.parse(truncated, truncated.length)).isFalse();
    }

    @Test
    void classWordsAreLowerCasedIdentifierRuns() throws IOException {
        String[] words = ClassIndexer.words(bytesOf(Sample.class), UnaryOperator.identity());
        assertThat(words).contains("message_generate_q", "jms", "café", "afterlongs", "big", "ljava", "classpooltest$sample")
                .doesNotContain("jms/message_generate_q", "MESSAGE_GENERATE_Q");
    }
}

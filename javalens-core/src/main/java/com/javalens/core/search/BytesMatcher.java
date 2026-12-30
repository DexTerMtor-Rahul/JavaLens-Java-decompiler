package com.javalens.core.search;

import com.javalens.index.text.ClassPool;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;

/**
 * Finds which of up to 64 words occur in byte ranges, ignoring ASCII case. One word uses
 * Horspool (skips ahead by up to the word length); several use an Aho-Corasick automaton built
 * into a full transition table, so each input byte costs one table lookup however many words
 * there are. Upper-case ASCII input bytes get the same transitions as lower case, so the input is
 * never copied or folded. Immutable and thread-safe.
 */
public final class BytesMatcher {
    private static final int[] FOLD = new int[256];

    static {
        for (int b = 0; b < 256; b++) {
            FOLD[b] = b >= 'A' && b <= 'Z' ? b + 32 : b;
        }
    }

    private final int count;
    private final long all;
    // one word
    private final byte[] word;
    private final int[] shift;
    // several words
    private final int[] delta;
    private final long[] out;

    /** {@code words} are already lower-cased (ASCII); at most 64. */
    public BytesMatcher(List<String> words) {
        if (words.isEmpty() || words.size() > 64) {
            throw new IllegalArgumentException("1 to 64 words, not " + words.size());
        }
        count = words.size();
        all = count == 64 ? -1L : (1L << count) - 1;
        byte[][] pats = new byte[count][];
        for (int i = 0; i < count; i++) {
            pats[i] = fold(ClassPool.encode(words.get(i)));
        }
        if (count == 1) {
            word = pats[0];
            shift = new int[256];
            int m = word.length;
            Arrays.fill(shift, m);
            for (int j = 0; j < m - 1; j++) {
                int b = word[j] & 0xFF;
                shift[b] = m - 1 - j;
                if (b >= 'a' && b <= 'z') {
                    shift[b - 32] = m - 1 - j;
                }
            }
            delta = null;
            out = null;
        } else {
            word = null;
            shift = null;
            int states = 1;
            for (byte[] p : pats) {
                states += p.length;
            }
            int[] next = new int[states * 256];
            Arrays.fill(next, -1);
            long[] o = new long[states];
            int used = 1;
            for (int i = 0; i < count; i++) {
                int s = 0;
                for (byte b : pats[i]) {
                    int k = s * 256 + (b & 0xFF);
                    if (next[k] < 0) {
                        next[k] = used++;
                    }
                    s = next[k];
                }
                o[s] |= 1L << i;
            }
            // Breadth-first: failure transitions become direct ones, outputs follow failure links.
            int[] fail = new int[used];
            ArrayDeque<Integer> queue = new ArrayDeque<>();
            for (int b = 0; b < 256; b++) {
                int t = next[b];
                if (t < 0) {
                    next[b] = 0;
                } else {
                    fail[t] = 0;
                    queue.add(t);
                }
            }
            while (!queue.isEmpty()) {
                int s = queue.poll();
                o[s] |= o[fail[s]];
                for (int b = 0; b < 256; b++) {
                    int k = s * 256 + b;
                    int t = next[k];
                    if (t < 0) {
                        next[k] = next[fail[s] * 256 + b];
                    } else {
                        fail[t] = next[fail[s] * 256 + b];
                        queue.add(t);
                    }
                }
            }
            // Upper-case ASCII input behaves as lower case.
            for (int s = 0; s < used; s++) {
                for (int b = 'A'; b <= 'Z'; b++) {
                    next[s * 256 + b] = next[s * 256 + b + 32];
                }
            }
            delta = Arrays.copyOf(next, used * 256);
            out = Arrays.copyOf(o, used);
        }
    }

    private static byte[] fold(byte[] b) {
        byte[] r = b.clone();
        for (int i = 0; i < r.length; i++) {
            r[i] = (byte) FOLD[r[i] & 0xFF];
        }
        return r;
    }

    /** Number of words. */
    public int size() {
        return count;
    }

    /** The mask with every word's bit set. */
    public long all() {
        return all;
    }

    /**
     * Adds to {@code found} the bit of every word that occurs in {@code b[from .. to)}; returns
     * the new mask. Stops early once every word has been found.
     */
    public long scan(byte[] b, int from, int to, long found) {
        if (found == all) {
            return found;
        }
        if (word != null) {
            return horspool(b, from, to) ? all : found;
        }
        int s = 0;
        long f = found;
        int[] d = delta;
        long[] o = out;
        for (int i = from; i < to; i++) {
            s = d[(s << 8) | (b[i] & 0xFF)];
            long hit = o[s];
            if (hit != 0) {
                f |= hit;
                if (f == all) {
                    return f;
                }
            }
        }
        return f;
    }

    private boolean horspool(byte[] b, int from, int to) {
        byte[] w = word;
        int m = w.length;
        int last = m - 1;
        int i = from;
        int end = to - m;
        while (i <= end) {
            int j = last;
            while (FOLD[b[i + j] & 0xFF] == (w[j] & 0xFF)) {
                if (j == 0) {
                    return true;
                }
                j--;
            }
            i += shift[b[i + last] & 0xFF];
        }
        return false;
    }
}

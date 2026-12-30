package com.javalens.ui.common.text;

import java.util.Arrays;

/**
 * The coloured pieces of a text, in order and without overlaps. Text between them has the default
 * colour. Kept as plain arrays: a large class has a few hundred thousand of them.
 */
public final class Tokens {
    private static final TokenKind[] KINDS = TokenKind.values();
    public static final Tokens NONE = new Builder(0).build();

    private final int[] starts;
    private final int[] ends;
    private final byte[] kinds;

    private Tokens(int[] starts, int[] ends, byte[] kinds) {
        this.starts = starts;
        this.ends = ends;
        this.kinds = kinds;
    }

    public int size() {
        return starts.length;
    }

    public int start(int i) {
        return starts[i];
    }

    /** End offset, exclusive. */
    public int end(int i) {
        return ends[i];
    }

    public TokenKind kind(int i) {
        return KINDS[kinds[i]];
    }

    /** Index of the first piece that ends after {@code offset}; {@link #size()} when there is none. */
    public int firstEndingAfter(int offset) {
        int i = Arrays.binarySearch(ends, offset + 1);
        return i >= 0 ? i : -i - 1;
    }

    /** The kind at an offset, or null for plain text. */
    public TokenKind kindAt(int offset) {
        int i = firstEndingAfter(offset);
        return i < starts.length && starts[i] <= offset ? kind(i) : null;
    }

    static final class Builder {
        private int[] starts;
        private int[] ends;
        private byte[] kinds;
        private int n;

        Builder(int expected) {
            starts = new int[expected];
            ends = new int[expected];
            kinds = new byte[expected];
        }

        void add(int start, int end, TokenKind kind) {
            if (end <= start) {
                return;
            }
            if (n == starts.length) {
                int size = Math.max(64, n + (n >> 1));
                starts = Arrays.copyOf(starts, size);
                ends = Arrays.copyOf(ends, size);
                kinds = Arrays.copyOf(kinds, size);
            }
            starts[n] = start;
            ends[n] = end;
            kinds[n++] = (byte) kind.ordinal();
        }

        Tokens build() {
            return new Tokens(Arrays.copyOf(starts, n), Arrays.copyOf(ends, n), Arrays.copyOf(kinds, n));
        }
    }
}

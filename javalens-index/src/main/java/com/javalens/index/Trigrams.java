package com.javalens.index;

/** Packs three lower-cased characters into one long key. */
public final class Trigrams {
    private Trigrams() {
    }

    /** Maximum characters of a name that are trigram-indexed. */
    public static final int MAX_INDEXED_CHARS = 128;

    public static long key(char a, char b, char c) {
        return ((long) Character.toLowerCase(a) << 32) | ((long) Character.toLowerCase(b) << 16) | Character.toLowerCase(c);
    }

    /** Distinct trigram keys of {@code s} (lower-cased), or an empty array when shorter than 3. */
    public static long[] of(String s) {
        int n = Math.min(s.length(), MAX_INDEXED_CHARS);
        if (n < 3) {
            return new long[0];
        }
        long[] keys = new long[n - 2];
        for (int i = 0; i + 2 < n; i++) {
            keys[i] = key(s.charAt(i), s.charAt(i + 1), s.charAt(i + 2));
        }
        java.util.Arrays.sort(keys);
        int u = 0;
        for (int i = 0; i < keys.length; i++) {
            if (i == 0 || keys[i] != keys[i - 1]) {
                keys[u++] = keys[i];
            }
        }
        return java.util.Arrays.copyOf(keys, u);
    }
}

package com.javalens.search;

import java.util.Arrays;

/**
 * Boyer-Moore-Horspool single-pattern search.
 *
 * <p>Compares the pattern right-to-left and, on a mismatch, jumps ahead by a
 * distance taken from a "bad character" table. For typical identifiers
 * (8-30 chars) most text characters are never examined, so it is usually
 * several times faster than a naive scan or {@code String.indexOf} loops.
 *
 * <p>The shift table is bucketed on the low 8 bits of each char. Collisions can
 * only make a shift smaller (never larger), so the result is always correct while
 * the table stays 1 KB instead of 256 KB for full UTF-16.
 */
public final class Horspool implements TextMatcher {

    private final String original;
    private final char[] pat;
    private final boolean ignoreCase;
    private final int[] shift = new int[256];

    public Horspool(String pattern, boolean ignoreCase) {
        if (pattern == null || pattern.isEmpty()) {
            throw new IllegalArgumentException("Pattern must not be empty");
        }
        this.original = pattern;
        this.ignoreCase = ignoreCase;
        this.pat = new char[pattern.length()];
        for (int i = 0; i < pat.length; i++) {
            pat[i] = norm(pattern.charAt(i));
        }
        int m = pat.length;
        Arrays.fill(shift, m);
        for (int i = 0; i < m - 1; i++) {
            // Later positions overwrite with smaller values = min per bucket (safe).
            shift[pat[i] & 0xFF] = m - 1 - i;
        }
    }

    private char norm(char c) {
        return ignoreCase ? Character.toLowerCase(c) : c;
    }

    @Override
    public void search(CharSequence text, MatchSink sink) {
        final int m = pat.length;
        final int n = text.length();
        final char last = pat[m - 1];
        int i = 0;
        while (i <= n - m) {
            char c = norm(text.charAt(i + m - 1));
            if (c == last) {
                int j = m - 2;
                while (j >= 0 && norm(text.charAt(i + j)) == pat[j]) {
                    j--;
                }
                if (j < 0 && !sink.onMatch(0, i, i + m)) {
                    return;
                }
            }
            i += shift[c & 0xFF];
        }
    }

    @Override
    public String pattern(int patternIndex) {
        return original;
    }
}

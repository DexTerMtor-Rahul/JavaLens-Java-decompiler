package com.javalens.index.query;

import java.util.Arrays;

/**
 * IDE-style abbreviation matching: {@code plcOrd} matches {@code placeOrder}, {@code gUBI}
 * matches {@code getUserById}, {@code OS} matches {@code OrderService}.
 *
 * <p>Rules: the first pattern character must match at a word start. An upper-case pattern
 * character must match at a word start, or right after the previous match when the previous
 * pattern character is upper case too ({@code HTTPS} in {@code HTTPServer}). A lower-case
 * pattern character may continue the current word (skipping letters inside it) or start a new
 * word. Matching ignores case otherwise.
 *
 * <p>Search runs this against hundreds of thousands of names per keystroke, so a name is first
 * checked cheaply (the pattern's hump starts must occur, in order, among the name's word starts),
 * then matched over prepared arrays with failed states memoized. Use a {@link Scratch} per thread
 * to reuse the buffers.
 */
public final class CamelMatcher {
    private static final int MAX_STEPS = 2000;

    private CamelMatcher() {
    }

    /** Reusable buffers for matching many names; not thread-safe. */
    public static final class Scratch {
        private char[] raw = new char[64];
        private char[] lower = new char[64];
        private boolean[] ws = new boolean[64];
        private long[] failed = new long[64];
        private int n;
        private int steps;

        private void prepare(CharSequence name) {
            n = name.length();
            if (raw.length < n) {
                int cap = Math.max(n, raw.length * 2);
                raw = new char[cap];
                lower = new char[cap];
                ws = new boolean[cap];
            }
            for (int i = 0; i < n; i++) {
                char c = name.charAt(i);
                raw[i] = c;
                lower[i] = Character.toLowerCase(c);
            }
            for (int i = 0; i < n; i++) {
                ws[i] = wordStart(raw, n, i);
            }
        }

        private void resetMemo(int m) {
            int words = (int) (((long) m * (n + 1) + 63) >>> 6);
            if (failed.length < words) {
                failed = new long[Math.max(words, failed.length * 2)];
            } else {
                Arrays.fill(failed, 0, words, 0L);
            }
            steps = 0;
        }

        private boolean isFailed(int key) {
            return (failed[key >>> 6] & (1L << key)) != 0;
        }

        private void setFailed(int key) {
            failed[key >>> 6] |= 1L << key;
        }
    }

    /** Cheap pre-check: every pattern char occurs in order in {@code name}, ignoring case. */
    public static boolean isSubsequence(String pattern, CharSequence name) {
        int j = 0;
        int n = name.length();
        for (int i = 0; i < pattern.length(); i++) {
            char c = Character.toLowerCase(pattern.charAt(i));
            while (j < n && Character.toLowerCase(name.charAt(j)) != c) {
                j++;
            }
            if (j++ >= n) {
                return false;
            }
        }
        return true;
    }

    /** Matched character positions in {@code name}, or null when it does not match. */
    public static int[] match(String pattern, CharSequence name) {
        return match(pattern, name, new Scratch());
    }

    /** As {@link #match(String, CharSequence)}, reusing {@code s}'s buffers. */
    public static int[] match(String pattern, CharSequence name, Scratch s) {
        int m = pattern.length();
        if (m == 0 || m > name.length()) {
            return null;
        }
        s.prepare(name);
        int n = s.n;
        // Necessary condition: the first char and every upper-case char that follows a
        // non-upper-case one must each match at a word start, in order.
        int k = 0;
        for (int pi = 0; pi < m; pi++) {
            char c = pattern.charAt(pi);
            if (pi > 0 && !(Character.isUpperCase(c) && !Character.isUpperCase(pattern.charAt(pi - 1)))) {
                continue;
            }
            char lc = Character.toLowerCase(c);
            while (k < n && !(s.ws[k] && s.lower[k] == lc)) {
                k++;
            }
            if (k++ >= n) {
                return null;
            }
        }
        s.resetMemo(m);
        int[] pos = new int[m];
        char first = Character.toLowerCase(pattern.charAt(0));
        for (int start = 0; start < n; start++) {
            if (s.ws[start] && s.lower[start] == first) {
                pos[0] = start;
                if (rec(pattern, 1, start + 1, pos, s)) {
                    return pos;
                }
                if (s.steps > MAX_STEPS) {
                    return null;
                }
            }
        }
        return null;
    }

    private static boolean rec(String p, int pi, int ni, int[] pos, Scratch s) {
        if (pi == p.length()) {
            return true;
        }
        int key = pi * (s.n + 1) + ni;
        if (s.isFailed(key)) {
            return false;
        }
        if (++s.steps > MAX_STEPS) {
            return false;
        }
        char c = p.charAt(pi);
        char lc = Character.toLowerCase(c);
        boolean upper = Character.isUpperCase(c);
        boolean contiguousUpper = upper && Character.isUpperCase(p.charAt(pi - 1));
        boolean separator = !Character.isLetterOrDigit(c);
        boolean inCurrentWord = true;
        for (int j = ni; j < s.n; j++) {
            boolean ws = j > 0 && s.ws[j];
            if (ws && j > ni) {
                inCurrentWord = false;
            }
            boolean allowed;
            if (separator) {
                allowed = s.raw[j] == c;
            } else if (upper) {
                allowed = (ws || j == ni && contiguousUpper) && s.lower[j] == lc;
            } else {
                allowed = (inCurrentWord || ws) && s.lower[j] == lc;
            }
            if (allowed) {
                pos[pi] = j;
                if (rec(p, pi + 1, j + 1, pos, s)) {
                    return true;
                }
            }
        }
        s.setFailed(key);
        return false;
    }

    /** True if position {@code i} starts a word in a camelCase, snake_case, dotted or spaced name. */
    public static boolean isWordStart(CharSequence s, int i) {
        if (i == 0) {
            return true;
        }
        char c = s.charAt(i);
        char prev = s.charAt(i - 1);
        if (!Character.isLetterOrDigit(prev)) {
            return Character.isLetterOrDigit(c);
        }
        if (Character.isUpperCase(c)) {
            if (!Character.isUpperCase(prev)) {
                return true;
            }
            // "HTTPServer": 'S' starts a word because the next char is lower case.
            return i + 1 < s.length() && Character.isLowerCase(s.charAt(i + 1));
        }
        return Character.isDigit(c) && !Character.isDigit(prev);
    }

    private static boolean wordStart(char[] s, int n, int i) {
        if (i == 0) {
            return true;
        }
        char c = s[i];
        char prev = s[i - 1];
        if (!Character.isLetterOrDigit(prev)) {
            return Character.isLetterOrDigit(c);
        }
        if (Character.isUpperCase(c)) {
            if (!Character.isUpperCase(prev)) {
                return true;
            }
            return i + 1 < n && Character.isLowerCase(s[i + 1]);
        }
        return Character.isDigit(c) && !Character.isDigit(prev);
    }
}

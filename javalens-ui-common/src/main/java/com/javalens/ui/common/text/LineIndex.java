package com.javalens.ui.common.text;

import java.util.Arrays;

/** Where each line of a text starts. Lines are 0-based and split at '\n'; a '\r' before it belongs to the break. */
public final class LineIndex {
    private final String text;
    private final int[] starts;

    public LineIndex(String text) {
        this.text = text;
        int[] s = new int[Math.max(16, text.length() / 40)];
        int n = 0;
        s[n++] = 0;
        for (int i = text.indexOf('\n'); i >= 0; i = text.indexOf('\n', i + 1)) {
            if (n == s.length) {
                s = Arrays.copyOf(s, n + (n >> 1));
            }
            s[n++] = i + 1;
        }
        starts = Arrays.copyOf(s, n);
    }

    public int lines() {
        return starts.length;
    }

    public int start(int line) {
        return starts[line];
    }

    /** End of the line, before its line break. */
    public int end(int line) {
        if (line + 1 >= starts.length) {
            return text.length();
        }
        int e = starts[line + 1] - 1;
        return e > starts[line] && text.charAt(e - 1) == '\r' ? e - 1 : e;
    }

    public int length(int line) {
        return end(line) - start(line);
    }

    public String line(int line) {
        return text.substring(start(line), end(line));
    }

    /** The line holding an offset; offsets past the end belong to the last line. */
    public int lineOf(int offset) {
        int i = Arrays.binarySearch(starts, offset);
        return i >= 0 ? i : -i - 2;
    }

    /** Length of the longest line, in characters. */
    public int longest() {
        int max = 0;
        for (int l = 0; l < starts.length; l++) {
            max = Math.max(max, length(l));
        }
        return max;
    }
}

package com.javalens.search;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Turns raw match offsets into {@link SearchHit}s with line/column numbers. */
final class Hits {

    private static final int MAX_LINE_TEXT = 400;

    private Hits() {
    }

    static List<SearchHit> collect(final String path, final String text, final SearchHit.Kind kind,
                                   final SearchQuery q, final TextMatcher matcher) {
        final List<SearchHit> hits = new ArrayList<>();
        final int[][] lineStarts = {null}; // built lazily, only when the first match is found
        matcher.search(text, (p, start, end) -> {
            if (q.isWholeWord() && !isWholeWord(text, start, end)) {
                return true;
            }
            if (lineStarts[0] == null) {
                lineStarts[0] = lineStarts(text);
            }
            int lineIdx = lineIndexOf(lineStarts[0], start);
            int ls = lineStarts[0][lineIdx];
            int le = text.indexOf('\n', ls);
            if (le < 0) {
                le = text.length();
            }
            if (le > ls && text.charAt(le - 1) == '\r') {
                le--;
            }
            String lineText = text.substring(ls, Math.min(le, ls + MAX_LINE_TEXT));
            int line = (kind == SearchHit.Kind.BYTECODE) ? -1 : lineIdx + 1;
            hits.add(new SearchHit(path, line, start - ls + 1, lineText, matcher.pattern(p), kind));
            return hits.size() < q.maxHitsPerFile();
        });
        if (hits.size() > 1) {
            Collections.sort(hits, Comparator.comparingInt(SearchHit::line).thenComparingInt(SearchHit::column));
        }
        return hits;
    }

    static boolean isWholeWord(CharSequence text, int start, int end) {
        boolean leftOk = start == 0 || !Character.isJavaIdentifierPart(text.charAt(start - 1));
        boolean rightOk = end == text.length() || !Character.isJavaIdentifierPart(text.charAt(end));
        return leftOk && rightOk;
    }

    /** Offsets at which each line starts. */
    static int[] lineStarts(String text) {
        int count = 1;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                count++;
            }
        }
        int[] starts = new int[count];
        int k = 1;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                starts[k++] = i + 1;
            }
        }
        return starts;
    }

    /** Index of the line containing {@code offset} (binary search). */
    static int lineIndexOf(int[] lineStarts, int offset) {
        int idx = Arrays.binarySearch(lineStarts, offset);
        return idx >= 0 ? idx : -idx - 2;
    }
}

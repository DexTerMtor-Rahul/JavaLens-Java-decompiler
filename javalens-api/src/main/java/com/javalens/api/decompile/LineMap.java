package com.javalens.api.decompile;

import java.util.Arrays;

/**
 * Maps lines of produced output to original source lines (the class file's LineNumberTable).
 * Index {@code i} of the array holds the original line for output line {@code i+1}, or 0 when
 * that output line has no mapping.
 */
public final class LineMap {

    public static final LineMap EMPTY = new LineMap(new int[0]);

    private final int[] originalLines;

    public LineMap(int[] originalLines) {
        this.originalLines = originalLines.clone();
    }

    public int outputLineCount() {
        return originalLines.length;
    }

    /** Original line for a 1-based output line, or 0. */
    public int originalLineOf(int outputLine) {
        return outputLine >= 1 && outputLine <= originalLines.length ? originalLines[outputLine - 1] : 0;
    }

    /**
     * First output line (1-based) mapped to {@code originalLine}; if none matches exactly, the
     * output line of the closest smaller original line. Returns 0 when nothing is mapped.
     */
    public int outputLineOf(int originalLine) {
        int best = 0;
        int bestOrig = Integer.MIN_VALUE;
        for (int i = 0; i < originalLines.length; i++) {
            int o = originalLines[i];
            if (o == originalLine) {
                return i + 1;
            }
            if (o > 0 && o < originalLine && o > bestOrig) {
                bestOrig = o;
                best = i + 1;
            }
        }
        return best;
    }

    public boolean isEmpty() {
        return Arrays.stream(originalLines).allMatch(v -> v == 0);
    }

    /** Builds a map from (outputLine, originalLine) pairs; the first pair for an output line wins. */
    public static LineMap fromPairs(int outputLineCount, int[][] outputToOriginal) {
        int[] arr = new int[Math.max(0, outputLineCount)];
        for (int[] p : outputToOriginal) {
            if (p[0] >= 1 && p[0] <= arr.length && arr[p[0] - 1] == 0) {
                arr[p[0] - 1] = p[1];
            }
        }
        return new LineMap(arr);
    }

    /** Copy of the raw array; index i = output line i+1. */
    public int[] toArray() {
        return originalLines.clone();
    }
}

package com.javalens.ui.common.text;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** Finds what can be collapsed in Java source: {@code { … }} blocks, multi-line comments and the imports. */
public final class JavaFolds {
    private JavaFolds() {
    }

    /** Folds ordered by first line, at most one per line (the outermost). */
    public static List<Fold> find(String text, LineIndex lines, Tokens tokens) {
        List<Fold> found = new ArrayList<>();
        int[] open = new int[32];
        int depth = 0;
        int piece = 0;
        int firstImport = -1;
        int lastImport = -1;
        int n = text.length();
        int i = 0;
        while (i < n) {
            int next = piece < tokens.size() ? tokens.start(piece) : n;
            // plain text up to the next coloured piece: the only place a brace is a brace
            for (; i < next; i++) {
                char c = text.charAt(i);
                if (c == '{') {
                    if (depth == open.length) {
                        open = Arrays.copyOf(open, depth * 2);
                    }
                    open[depth++] = i;
                } else if (c == '}' && depth > 0) {
                    depth--;
                    int first = lines.lineOf(open[depth]);
                    int last = lines.lineOf(i);
                    if (opensAnother(text, i + 1, lines.end(last))) {
                        last--; // "} else {": that line starts the next block and stays visible
                    }
                    if (last > first) {
                        found.add(new Fold(first, last, Fold.Kind.BLOCK, depth));
                    }
                }
            }
            if (piece < tokens.size()) {
                TokenKind k = tokens.kind(piece);
                if (k == TokenKind.COMMENT && text.charAt(next + 1) == '*') {
                    int first = lines.lineOf(next);
                    int last = lines.lineOf(tokens.end(piece) - 1);
                    if (last > first) {
                        found.add(new Fold(first, last, Fold.Kind.COMMENT, depth));
                    }
                } else if (k == TokenKind.KEYWORD && depth == 0 && tokens.end(piece) - next == 6 && text.startsWith("import", next)) {
                    int l = lines.lineOf(next);
                    firstImport = firstImport < 0 ? l : firstImport;
                    lastImport = l;
                }
                i = tokens.end(piece++);
            }
        }
        if (lastImport > firstImport) {
            found.add(new Fold(firstImport, lastImport, Fold.Kind.IMPORTS, 0));
        }
        found.sort(Comparator.comparingInt(Fold::first).thenComparing(Comparator.comparingInt(Fold::last).reversed()));
        List<Fold> out = new ArrayList<>(found.size());
        int previous = -1;
        for (Fold f : found) {
            if (f.first() != previous) {
                out.add(f);
                previous = f.first();
            }
        }
        return out;
    }

    private static boolean opensAnother(String text, int from, int to) {
        for (int i = from; i < to; i++) {
            if (text.charAt(i) == '{') {
                return true;
            }
        }
        return false;
    }
}

package com.javalens.ui.common.text;

import java.util.List;

/**
 * A text ready to show: lines, colours and what can be collapsed. Immutable, so it is built off the
 * UI thread and shared by every view of the same class.
 *
 * @param text          the source; hints are never part of it
 * @param lines         line index of the text
 * @param tokens        coloured pieces; may cover only the start of the text while the rest is being read
 * @param folds         what can be collapsed, by first line
 * @param originalLines original line number per line (index 0 is line 1), 0 where unknown; empty when there are none
 */
public record CodeDocument(String text, LineIndex lines, Tokens tokens, List<Fold> folds, int[] originalLines) {
    private static final int[] NO_LINES = new int[0];
    /** Enough for the first screens of any class. */
    private static final int PREVIEW = 60_000;
    private static final int INDENT_LINES = 2_000;

    /** Text without colours or folds. */
    public static CodeDocument plain(String text) {
        return new CodeDocument(text, new LineIndex(text), Tokens.NONE, List.of(), NO_LINES);
    }

    /**
     * A text in any language, complete.
     *
     * @param originalLines original line per line, or an empty array
     */
    public static CodeDocument of(Language language, String text, int[] originalLines) {
        LineIndex lines = new LineIndex(text);
        Tokens tokens = Lexers.lex(language, text);
        return new CodeDocument(text, lines, tokens, TextFolds.find(language, text, lines, tokens), originalLines);
    }

    /** Java source, complete. */
    public static CodeDocument java(String text, int[] originalLines) {
        LineIndex lines = new LineIndex(text);
        Tokens tokens = JavaLexer.lex(text);
        return new CodeDocument(text, lines, tokens, JavaFolds.find(text, lines, tokens), originalLines);
    }

    /** Java source with only its first part coloured: ready at once for a text of any size. */
    public static CodeDocument javaPreview(String text, int[] originalLines) {
        return new CodeDocument(text, new LineIndex(text), JavaLexer.lex(text, PREVIEW), List.of(), originalLines);
    }

    /** Columns one level is indented by: decompilers use 3 or 4, sources 2, 4 or a tab. */
    public int indentUnit() {
        int[] seen = new int[9];
        int before = 0;
        for (int l = 0; l < Math.min(lines.lines(), INDENT_LINES); l++) {
            int i = lines.start(l);
            while (i < lines.end(l) && text.charAt(i) == ' ') {
                i++;
            }
            int now = i - lines.start(l);
            if (i == lines.end(l)) {
                continue;
            }
            // Lines continued with a deeper indent and comments with one space are rarer than plain steps.
            if (now - before > 1 && now - before < seen.length) {
                seen[now - before]++;
            }
            before = now;
        }
        int best = 4;
        for (int w = 2; w < seen.length; w++) {
            if (seen[w] > seen[best]) {
                best = w;
            }
        }
        return best;
    }

    /** True when {@link #javaPreview} colours only a part, so the full document should follow. */
    public static boolean needsPreview(String text) {
        return text.length() > PREVIEW;
    }
}

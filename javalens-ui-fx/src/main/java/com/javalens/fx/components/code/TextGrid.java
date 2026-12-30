package com.javalens.fx.components.code;

import com.javalens.ui.common.text.CodeDocument;
import com.javalens.ui.common.text.Fold;
import com.javalens.ui.common.text.LineIndex;
import com.javalens.ui.common.text.RowMap;

import java.util.BitSet;
import java.util.List;

/** The text laid out in rows and columns: which row shows which line, and where each character is. */
final class TextGrid {
    CodeDocument doc = CodeDocument.plain("");
    List<CodeView.Hint> hints = List.of();
    BitSet closed = new BitSet();
    RowMap rows = new RowMap(1, new int[0], List.of(), closed);
    CodeFont font;
    int indentUnit = 4;
    /** Width of the longest line in columns. */
    int columns;

    void show(CodeDocument d) {
        doc = d;
        hints = List.of();
        closed = new BitSet();
        indentUnit = d.indentUnit();
        columns = columns(d);
        rebuild();
    }

    void rebuild() {
        rows = new RowMap(doc.lines().lines(), hints.stream().mapToInt(CodeView.Hint::line).toArray(), doc.folds(), closed);
    }

    private static int columns(CodeDocument d) {
        if (d.text().indexOf('\t') < 0) {
            return d.lines().longest();
        }
        int most = 0;
        int at = 0;
        for (int i = 0; i < d.text().length(); i++) {
            char c = d.text().charAt(i);
            at = c == '\n' ? 0 : c == '\t' ? at + CodeFont.TAB - at % CodeFont.TAB : at + 1;
            most = Math.max(most, at);
        }
        return most;
    }

    /** Index of the fold starting on a line, or -1. */
    int foldAt(int line) {
        List<Fold> f = doc.folds();
        int lo = 0;
        int hi = f.size() - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            int first = f.get(mid).first();
            if (first == line) {
                return mid;
            }
            if (first < line) {
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return -1;
    }

    boolean isSimple(int from, int to) {
        String s = doc.text();
        for (int i = from; i < to; i++) {
            if (!CodeFont.isSimple(s.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    /** Distance of an offset from the start of its line. */
    double xOf(int line, int offset) {
        int start = doc.lines().start(line);
        return xOf(isSimple(start, offset), start, offset);
    }

    double xOf(boolean simple, int lineStart, int offset) {
        if (simple) {
            return (offset - lineStart) * font.charWidth;
        }
        double x = 0;
        int col = 0;
        for (int i = lineStart; i < offset; i++) {
            char c = doc.text().charAt(i);
            int n = c == '\t' ? CodeFont.TAB - col % CodeFont.TAB : 1;
            x += c == '\t' ? n * font.charWidth : font.width(c);
            col += n;
        }
        return x;
    }

    /** The offset whose left edge is nearest to a distance from the start of a line. */
    int offsetAt(int line, double x) {
        LineIndex li = doc.lines();
        int end = li.end(line);
        double at = 0;
        int col = 0;
        int i = li.start(line);
        while (i < end) {
            char c = doc.text().charAt(i);
            int n = c == '\t' ? CodeFont.TAB - col % CodeFont.TAB : 1;
            double w = c == '\t' ? n * font.charWidth : font.width(c);
            if (x < at + w / 2) {
                break;
            }
            at += w;
            col += n;
            i += Character.isHighSurrogate(c) && i + 1 < end ? 2 : 1;
        }
        return i;
    }

    double indentWidth(int line) {
        LineIndex li = doc.lines();
        int col = 0;
        for (int i = li.start(line); i < li.end(line); i++) {
            char c = doc.text().charAt(i);
            if (c == '\t') {
                col += CodeFont.TAB - col % CodeFont.TAB;
            } else if (c == ' ') {
                col++;
            } else {
                break;
            }
        }
        return col * font.charWidth;
    }
}

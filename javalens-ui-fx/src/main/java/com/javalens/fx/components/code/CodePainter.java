package com.javalens.fx.components.code;

import com.javalens.fx.theme.AppTheme;
import com.javalens.ui.common.icons.IconPaths;
import com.javalens.ui.common.text.LineIndex;
import com.javalens.ui.common.text.TextFinder;
import com.javalens.ui.common.text.TokenKind;
import com.javalens.ui.common.text.Tokens;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

import java.util.Arrays;
import java.util.List;

/** Draws the rows on screen, the gutter and the lines pinned to the top. Changes nothing in the view. */
final class CodePainter {
    private final CodeView v;
    private GraphicsContext g;
    private CodeFont f;
    private CodeColors c;
    private double gutter;
    private double width;

    CodePainter(CodeView v) {
        this.v = v;
    }

    void paint(GraphicsContext gc, double w, double h) {
        g = gc;
        f = v.grid.font;
        c = v.colors;
        gutter = v.gutterWidth();
        width = w;
        g.setFontSmoothingType(AppTheme.smoothing()); // needs the opaque background painted first
        fill(c.background(), 0, 0, w, h);
        int first = v.topRow();
        int last = Math.min(v.grid.rows.rows() - 1, (int) ((v.scrollY + h) / f.rowHeight));
        int caretLine = v.caretLine();
        for (int row = first; row <= last; row++) {
            double y = v.snap(row * f.rowHeight - v.scrollY);
            if (v.grid.rows.isHint(row)) {
                hint(v.grid.hints.get(v.grid.rows.hint(row)), y, v.grid.rows.hint(row) == v.hoverHint);
            } else {
                int line = v.grid.rows.line(row);
                if (v.differences.get(line)) {
                    fill(c.difference(), gutter, y, w - gutter, f.rowHeight);
                } else if (line == caretLine && !v.hasSelection()) {
                    fill(c.currentLine(), gutter, y, w - gutter, f.rowHeight);
                }
                line(line, y, line == caretLine);
            }
        }
        // The gutter covers text scrolled under it. A clip would do the same, but draws through a mask at 125% (half the frame rate).
        fill(c.background(), 0, 0, gutter, h);
        for (int row = first; row <= last; row++) {
            if (!v.grid.rows.isHint(row)) {
                gutterRow(v.grid.rows.line(row), row, v.snap(row * f.rowHeight - v.scrollY), caretLine);
            }
        }
        pinned(v.pinned, caretLine);
    }

    private void fill(Color color, double x, double y, double w, double h) {
        g.setFill(color);
        g.fillRect(x, y, w, h);
    }

    private void hint(CodeView.Hint hint, double y, boolean hover) {
        double x = gutter + CodeView.PAD - v.scrollX + v.grid.indentWidth(hint.line());
        g.setFill(hover ? c.link() : c.tokens().get(TokenKind.HINT));
        g.setFont(f.italic);
        g.fillText(hint.text(), x, y + f.baseline);
        if (hover) {
            g.fillRect(x, v.snap(y + f.baseline + 2), hint.text().length() * f.charWidth, 1);
        }
    }

    private void pinned(List<Integer> lines, int caretLine) {
        if (lines.isEmpty()) {
            return;
        }
        double h = lines.size() * f.rowHeight;
        fill(c.background(), 0, 0, width, h);
        for (int i = 0; i < lines.size(); i++) {
            if (i == v.hoverPinned) {
                fill(c.hover(), 0, i * f.rowHeight, width, f.rowHeight);
            }
            line(lines.get(i), v.snap(i * f.rowHeight), false);
        }
        fill(c.background(), 0, 0, gutter, h);
        for (int i = 0; i < lines.size(); i++) {
            numbers(lines.get(i), v.snap(i * f.rowHeight), caretLine);
        }
        fill(c.border(), 0, v.snap(h), width, 1 / v.scale);
    }

    // ------------------------------------------------------------------ a line of code

    private void line(int line, double y, boolean hasCaret) {
        LineIndex li = v.grid.doc.lines();
        int start = li.start(line);
        int end = li.end(line);
        double x0 = gutter + CodeView.PAD - v.scrollX;
        boolean simple = v.grid.isSimple(start, end);
        // Only the part of a long line that is on screen is drawn.
        int from = start;
        int to = end;
        if (simple) {
            from = Math.min(end, start + Math.max(0, (int) ((gutter - x0) / f.charWidth) - 1));
            to = Math.min(end, start + Math.max(0, (int) ((width - x0) / f.charWidth) + 2));
        }
        marks(simple, line, start, end, from, to, x0, y);
        if (v.options.indentGuides()) {
            double indent = v.grid.indentWidth(line);
            for (double x = 0; x + 0.5 < indent; x += v.grid.indentUnit * f.charWidth) {
                fill(c.indentGuide(), v.snap(x0 + x), y, 1 / v.scale, f.rowHeight);
            }
        }
        text(simple, start, from, to, x0, y);
        int fold = v.grid.foldAt(line);
        if (fold >= 0 && v.grid.closed.get(fold)) {
            g.setFill(c.foldMark());
            g.setFont(f.regular);
            g.fillText(" …", x0 + v.grid.xOf(simple, start, end), y + f.baseline);
        }
        if (hasCaret && v.isFocused()) {
            fill(c.caret(), v.snap(x0 + v.grid.xOf(simple, start, v.caret)), y, 2 / v.scale, f.rowHeight);
        }
    }

    /** What lies behind the text: other places with the same name, matches, the selection, the bracket pair. */
    private void marks(boolean simple, int line, int start, int end, int from, int to, double x0, double y) {
        int[] same = v.occurrences;
        for (int i = firstFrom(same, from - v.occurrenceLength + 1); i < same.length && same[i] < to; i++) {
            range(c.occurrence(), simple, start, same[i], same[i] + v.occurrenceLength, x0, y, null);
        }
        TextFinder.Matches m = v.matches;
        int i = Arrays.binarySearch(m.ends(), start + 1);
        for (i = i < 0 ? -i - 1 : i; i < m.size() && m.starts()[i] < to; i++) {
            range(c.match(), simple, start, Math.max(start, m.starts()[i]), Math.min(end, m.ends()[i]), x0, y,
                    i == v.currentMatch ? c.matchBorder() : null);
        }
        int selFrom = Math.max(start, v.selectionStart());
        int selTo = Math.min(end, v.selectionEnd());
        if (v.hasSelection() && selTo >= selFrom && v.selectionStart() <= end) {
            double a = v.grid.xOf(simple, start, selFrom);
            // A selected line break shows as half a character, so an empty line isn't skipped by the eye.
            double more = v.selectionEnd() > end && line + 1 < v.grid.doc.lines().lines() ? f.charWidth / 2 : 0;
            fill(c.selection(), x0 + a, y, v.grid.xOf(simple, start, selTo) - a + more, f.rowHeight);
        }
        int[] pair = v.brackets;
        if (pair != null) {
            for (int b : pair) {
                if (b >= start && b < end) {
                    range(null, simple, start, b, b + 1, x0, y, c.foldMark());
                }
            }
        }
    }

    private static int firstFrom(int[] sorted, int value) {
        int i = Arrays.binarySearch(sorted, value);
        return i < 0 ? -i - 1 : i;
    }

    private void range(Color fill, boolean simple, int start, int from, int to, double x0, double y, Color border) {
        double a = v.snap(x0 + v.grid.xOf(simple, start, from));
        double w = v.snap(x0 + v.grid.xOf(simple, start, to)) - a;
        if (fill != null) {
            fill(fill, a, y, w, f.rowHeight);
        }
        if (border != null) {
            g.setStroke(border);
            g.setLineWidth(1 / v.scale);
            double half = 0.5 / v.scale;
            g.strokeRect(a + half, y + half, Math.max(0, w - 2 * half), f.rowHeight - 2 * half);
        }
    }

    private void text(boolean simple, int start, int from, int to, double x0, double y) {
        Tokens t = v.grid.doc.tokens();
        int piece = t.firstEndingAfter(from);
        int at = from;
        while (at < to) {
            boolean colored = piece < t.size() && t.start(piece) <= at;
            int stop = piece >= t.size() ? to : Math.min(to, colored ? t.end(piece) : t.start(piece));
            Color color = colored ? c.tokens().get(t.kind(piece)) : c.text();
            if (v.linkStart < stop && v.linkEnd > at) {
                if (v.linkStart > at) {
                    stop = v.linkStart;
                } else {
                    stop = Math.min(stop, v.linkEnd);
                    color = c.link();
                    double a = x0 + v.grid.xOf(simple, start, at);
                    fill(color, a, y + f.baseline + 2, x0 + v.grid.xOf(simple, start, stop) - a, 1);
                }
            }
            run(simple, start, at, stop, x0, y, color);
            at = stop;
            if (colored && piece < t.size() && t.end(piece) <= at) {
                piece++;
            }
        }
    }

    private void run(boolean simple, int lineStart, int from, int to, double x0, double y, Color color) {
        String s = v.grid.doc.text();
        while (from < to && s.charAt(from) == ' ') {
            from++;
        }
        if (from >= to) {
            return;
        }
        g.setFill(color);
        g.setFont(f.regular);
        if (simple) {
            g.fillText(s.substring(from, to), x0 + (from - lineStart) * f.charWidth, y + f.baseline);
            return;
        }
        // Tabs and wide characters: draw the plain stretches between them, each at its own place.
        int i = from;
        while (i < to) {
            int k = i;
            while (k < to && CodeFont.isSimple(s.charAt(k))) {
                k++;
            }
            if (k > i) {
                g.fillText(s.substring(i, k), x0 + v.grid.xOf(false, lineStart, i), y + f.baseline);
            } else {
                k = i + (Character.isHighSurrogate(s.charAt(i)) && i + 1 < to ? 2 : 1);
                if (s.charAt(i) != '\t') {
                    g.fillText(s.substring(i, k), x0 + v.grid.xOf(false, lineStart, i), y + f.baseline);
                }
            }
            i = k;
        }
    }

    // ------------------------------------------------------------------ gutter

    private void gutterRow(int line, int row, double y, int caretLine) {
        if (row == v.hoverRow) {
            fill(c.hover(), 0, y, gutter - 4, f.rowHeight);
        }
        boolean set = v.bookmarks.get(line);
        if (v.onBookmark != null && (set || row == v.hoverRow)) {
            bookmark(y + f.rowHeight / 2, set);
        }
        numbers(line, y, caretLine);
        int fold = v.options.folding() ? v.grid.foldAt(line) : -1;
        if (fold >= 0) {
            foldMark(gutter - 4 - CodeView.FOLD_COLUMN / 2, y + f.rowHeight / 2, v.grid.closed.get(fold));
        }
    }

    private void numbers(int line, double y, int caretLine) {
        g.setFont(f.regular);
        double x = CodeView.MARK_COLUMN + v.numberColumn();
        if (v.showsOriginal()) {
            int o = v.originalOf(line);
            if (o > 0) {
                number(o, x, y, !v.showsDecompiled() && line == caretLine ? c.lineNumberCurrent() : c.lineNumberOriginal());
            }
            x += v.numberColumn();
        }
        if (v.showsDecompiled()) {
            number(line + 1, x, y, line == caretLine ? c.lineNumberCurrent() : c.lineNumber());
        }
    }

    private void number(int n, double right, double y, Color color) {
        String s = Integer.toString(n);
        g.setFill(color);
        g.fillText(s, right - s.length() * f.charWidth, y + f.baseline);
    }

    /** Filled when it is set; an outline shows where a click would set one. */
    private void bookmark(double cy, boolean set) {
        g.save();
        double k = 12 / IconPaths.GRID;
        g.translate(3, v.snap(cy - 6));
        g.scale(k, k);
        g.setLineWidth(IconPaths.STROKE);
        g.beginPath();
        g.appendSVGPath(IconPaths.of("bookmark"));
        if (set) {
            g.setFill(c.bookmark());
            g.fill();
        }
        g.setStroke(set ? c.bookmark() : c.foldMark());
        g.stroke();
        g.restore();
    }

    /** A chevron: down when open, right when collapsed. */
    private void foldMark(double cx, double cy, boolean closed) {
        g.setStroke(c.foldMark());
        g.setLineWidth(1.5);
        double r = 3;
        if (closed) {
            g.strokePolyline(new double[]{cx - r / 2, cx + r / 2 + 0.5, cx - r / 2}, new double[]{cy - r, cy, cy + r}, 3);
        } else {
            g.strokePolyline(new double[]{cx - r, cx, cx + r}, new double[]{cy - r / 2, cy + r / 2 + 0.5, cy - r / 2}, 3);
        }
    }
}

package com.javalens.fx.components;

import com.javalens.ui.common.icons.Glyph;

import java.util.List;

/**
 * What one row of a list or tree shows.
 *
 * @param glyph   picture in front, or null
 * @param line    line number in front of code, or the place in an order when there is a glyph; 0 for none
 * @param name    the main text; for code rows the line itself
 * @param matches ranges of {@code name} to mark, in order
 * @param detail  muted text after the name, for example a package; gives way first
 * @param count   number or key at the right edge, or null
 * @param dim     true when the row is about something rather than a thing to open
 * @param heading true for a title over the rows that follow
 * @param tip     tooltip, or null to show the full text only when it is cut off
 */
public record RowContent(Glyph glyph, int line, String name, List<Range> matches, String detail, String count,
                         boolean dim, boolean heading, String tip) {
    /** Part of a text, end exclusive. */
    public record Range(int start, int end) {
    }

    public static RowContent of(Glyph glyph, String name) {
        return new RowContent(glyph, 0, name, List.of(), null, null, false, false, null);
    }

    /** A line of code in the code font with its matches marked. */
    public static RowContent code(int line, String text, List<Range> matches) {
        return new RowContent(null, line, text, List.copyOf(matches), null, null, false, false, null);
    }

    /** Text about the list itself, for example "recursive" or "no callers". */
    public static RowContent note(String text) {
        return new RowContent(null, 0, text, List.of(), null, null, true, false, null);
    }

    /** A title over the rows that follow, for example a kind of result. */
    public static RowContent heading(String text) {
        return new RowContent(null, 0, text, List.of(), null, null, false, true, null);
    }

    public RowContent detail(String d) {
        return new RowContent(glyph, line, name, matches, d, count, dim, heading, tip);
    }

    /** The place in an order, such as a step on a way. */
    public RowContent number(int n) {
        return new RowContent(glyph, n, name, matches, detail, count, dim, heading, tip);
    }

    public RowContent count(long n) {
        return new RowContent(glyph, line, name, matches, detail, Texts.count(n), dim, heading, tip);
    }

    /** A short text at the right edge, for example the key of a command; null for none. */
    public RowContent atRight(String text) {
        return new RowContent(glyph, line, name, matches, detail, text, dim, heading, tip);
    }

    public RowContent marked(List<Range> m) {
        return new RowContent(glyph, line, name, List.copyOf(m), detail, count, dim, heading, tip);
    }

    public RowContent tip(String t) {
        return new RowContent(glyph, line, name, matches, detail, count, dim, heading, t);
    }

    /** What a screen reader says and Ctrl+C copies. */
    public String text() {
        return (line > 0 ? line + ": " : "") + name.strip() + (detail == null ? "" : "  " + detail);
    }
}

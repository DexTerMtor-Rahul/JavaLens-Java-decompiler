package com.javalens.ui.common.text;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.regex.Pattern;

/** What an editor asks about a text around the caret: words, brackets, the same name elsewhere, the enclosing blocks. */
public final class TextTools {
    private static final String OPEN = "([{";
    private static final String CLOSE = ")]}";
    private static final int[] NONE = new int[0];
    /** Blocks that say nothing about where you are: loops, conditions, lambdas. */
    private static final Pattern NOT_A_DECLARATION = Pattern.compile(
            "^(if|else|for|while|do|switch|try|catch|finally|synchronized|case|default|return|\\}).*|.*->\\s*\\{\\s*$");

    private TextTools() {
    }

    // ------------------------------------------------------------------ words

    public static boolean isWord(char c) {
        return Character.isJavaIdentifierPart(c);
    }

    /** Start and end of the name at an offset, also when the offset is just behind it; null when there is none. */
    public static int[] wordAt(String s, int offset) {
        int from = offset;
        int to = offset;
        while (from > 0 && isWord(s.charAt(from - 1))) {
            from--;
        }
        while (to < s.length() && isWord(s.charAt(to))) {
            to++;
        }
        return to > from ? new int[]{from, to} : null;
    }

    /** Where Ctrl+Right goes: behind the word or the signs here, then over the spaces that follow. */
    public static int nextWord(String s, int offset) {
        int i = offset;
        if (i < s.length() && s.charAt(i) == '\n') {
            return i + 1;
        }
        if (i < s.length() && s.charAt(i) > ' ') {
            boolean word = isWord(s.charAt(i));
            while (i < s.length() && s.charAt(i) > ' ' && isWord(s.charAt(i)) == word) {
                i++;
            }
        }
        while (i < s.length() && s.charAt(i) <= ' ' && s.charAt(i) != '\n') {
            i++;
        }
        return i;
    }

    /** Where Ctrl+Left goes: to the start of the word or signs before the offset. */
    public static int previousWord(String s, int offset) {
        int i = offset;
        if (i > 0 && s.charAt(i - 1) == '\n') {
            return i - 1;
        }
        while (i > 0 && s.charAt(i - 1) <= ' ' && s.charAt(i - 1) != '\n') {
            i--;
        }
        if (i > 0 && s.charAt(i - 1) > ' ') {
            boolean word = isWord(s.charAt(i - 1));
            while (i > 0 && s.charAt(i - 1) > ' ' && isWord(s.charAt(i - 1)) == word) {
                i--;
            }
        }
        return i;
    }

    // ------------------------------------------------------------------ brackets

    /** Offsets of the bracket beside the caret and of its partner, or null. Brackets in strings and comments don't count. */
    public static int[] brackets(CodeDocument d, int offset) {
        for (int at : new int[]{offset - 1, offset}) {
            if (at < 0 || at >= d.text().length() || !isCode(d, at)) {
                continue;
            }
            char c = d.text().charAt(at);
            int partner = OPEN.indexOf(c) >= 0 ? forward(d, at) : CLOSE.indexOf(c) >= 0 ? backward(d, at) : -1;
            if (partner >= 0) {
                return new int[]{at, partner};
            }
        }
        return null;
    }

    private static boolean isCode(CodeDocument d, int offset) {
        TokenKind k = d.tokens().kindAt(offset);
        return k != TokenKind.STRING && k != TokenKind.COMMENT;
    }

    private static int forward(CodeDocument d, int at) {
        String s = d.text();
        char open = s.charAt(at);
        char close = CLOSE.charAt(OPEN.indexOf(open));
        int depth = 0;
        for (int i = at; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == open && isCode(d, i)) {
                depth++;
            } else if (c == close && isCode(d, i) && --depth == 0) {
                return i;
            }
        }
        return -1;
    }

    private static int backward(CodeDocument d, int at) {
        String s = d.text();
        char close = s.charAt(at);
        char open = OPEN.charAt(CLOSE.indexOf(close));
        int depth = 0;
        for (int i = at; i >= 0; i--) {
            char c = s.charAt(i);
            if (c == close && isCode(d, i)) {
                depth++;
            } else if (c == open && isCode(d, i) && --depth == 0) {
                return i;
            }
        }
        return -1;
    }

    // ------------------------------------------------------------------ the same name elsewhere

    /** Starts of every place with the same name as the one at an offset; empty when it stands alone or is a keyword. */
    public static int[] occurrences(CodeDocument d, int offset) {
        int[] w = wordAt(d.text(), offset);
        if (w == null || w[1] - w[0] < 2 || Character.isDigit(d.text().charAt(w[0]))) {
            return NONE;
        }
        TokenKind kind = d.tokens().kindAt(w[0]);
        if (kind == TokenKind.KEYWORD || !isCode(d, w[0])) {
            return NONE;
        }
        String s = d.text();
        String word = s.substring(w[0], w[1]);
        int[] found = new int[16];
        int n = 0;
        for (int i = s.indexOf(word); i >= 0 && n < TextFinder.LIMIT; i = s.indexOf(word, i + word.length())) {
            int end = i + word.length();
            if ((i == 0 || !isWord(s.charAt(i - 1))) && (end == s.length() || !isWord(s.charAt(end))) && isCode(d, i)) {
                if (n == found.length) {
                    found = Arrays.copyOf(found, n * 2);
                }
                found[n++] = i;
            }
        }
        return n < 2 ? NONE : Arrays.copyOf(found, n);
    }

    // ------------------------------------------------------------------ where am I

    /**
     * First lines of the blocks around a place that has scrolled out of view: the class, the method.
     * They are pinned to the top edge, and because they cover lines there, the answer depends on
     * itself; three rounds are enough for it to settle.
     *
     * @param topRow first row on screen
     * @param max    most lines to pin; the innermost ones win
     */
    public static List<Integer> pinned(CodeDocument d, RowMap rows, int topRow, int max) {
        List<Integer> lines = List.of();
        for (int round = 0; round < 3; round++) {
            int row = Math.min(rows.rows() - 1, topRow + lines.size());
            List<Integer> next = around(d, rows, rows.line(row), topRow);
            if (next.size() > max) {
                next = next.subList(next.size() - max, next.size());
            }
            if (next.equals(lines)) {
                break;
            }
            lines = next;
        }
        return lines;
    }

    private static List<Integer> around(CodeDocument d, RowMap rows, int line, int topRow) {
        List<Integer> out = new ArrayList<>();
        for (Fold f : d.folds()) {
            if (f.first() >= line) {
                break;
            }
            if (f.last() >= line && f.kind() == Fold.Kind.BLOCK) {
                int head = declaration(d, f.first());
                if (head >= 0 && rows.row(head) < topRow + out.size() && (out.isEmpty() || out.get(out.size() - 1) != head)) {
                    out.add(head);
                }
            }
        }
        return out;
    }

    /** The line that names a block; for a '{' on a line of its own the one before. -1 for loops and conditions. */
    private static int declaration(CodeDocument d, int first) {
        int l = first;
        String text = d.lines().line(l).strip();
        while (text.equals("{") && l > 0) {
            text = d.lines().line(--l).strip();
        }
        return text.isEmpty() || NOT_A_DECLARATION.matcher(text).matches() ? -1 : l;
    }

    // ------------------------------------------------------------------ folds

    /** Opens whatever hides a line; true when something changed. */
    public static boolean unfold(CodeDocument d, BitSet closed, int line) {
        boolean changed = false;
        for (int i = closed.nextSetBit(0); i >= 0; i = closed.nextSetBit(i + 1)) {
            Fold f = d.folds().get(i);
            if (f.first() < line && f.last() >= line) {
                closed.clear(i);
                changed = true;
            }
        }
        return changed;
    }

    /** The innermost block that starts on or holds a line, or -1. */
    public static int foldAround(CodeDocument d, int line) {
        int best = -1;
        for (int i = 0; i < d.folds().size() && d.folds().get(i).first() <= line; i++) {
            if (d.folds().get(i).last() >= line) {
                best = i;
            }
        }
        return best;
    }

    /** The same blocks collapsed in another text of the same class, found by the text of their first line. */
    public static BitSet carry(CodeDocument from, BitSet closed, CodeDocument to) {
        BitSet out = new BitSet();
        if (closed.isEmpty()) {
            return out;
        }
        List<String> heads = new ArrayList<>();
        closed.stream().forEach(i -> heads.add(from.lines().line(from.folds().get(i).first()).strip()));
        for (int i = 0; i < to.folds().size(); i++) {
            if (heads.contains(to.lines().line(to.folds().get(i).first()).strip())) {
                out.set(i);
            }
        }
        return out;
    }
}

package com.javalens.ui.common.text;

/** Colours files in which every line stands for itself: properties, manifests, YAML, INI and Markdown. */
final class LineLexer {
    private final String s;
    private final Tokens.Builder out;
    private final Language language;
    /** The line goes on with the value of the one before (properties ending with a backslash). */
    private boolean continued;
    private boolean fence;

    LineLexer(String text, Tokens.Builder out, Language language) {
        this.s = text;
        this.out = out;
        this.language = language;
    }

    void run() {
        int from = 0;
        while (from <= s.length()) {
            int to = s.indexOf('\n', from);
            to = to < 0 ? s.length() : to;
            int i = from;
            while (i < to && s.charAt(i) <= ' ') {
                i++;
            }
            if (i < to) {
                switch (language) {
                    case MARKDOWN -> markdown(i, to);
                    case MANIFEST -> manifest(from, to);
                    case YAML -> yaml(i, to);
                    case INI -> ini(i, to);
                    default -> properties(i, to);
                }
            }
            from = to + 1;
        }
    }

    private void properties(int i, int to) {
        if (continued) {
            continued = endsWithBackslash(i, to);
            return;
        }
        char c = s.charAt(i);
        if (c == '#' || c == '!') {
            out.add(i, to, TokenKind.COMMENT);
            return;
        }
        int e = i;
        while (e < to && s.charAt(e) != '=' && s.charAt(e) != ':' && s.charAt(e) > ' ') {
            e += s.charAt(e) == '\\' ? 2 : 1;
        }
        e = Math.min(e, to);
        if (e < to) { // a line without a value is a list entry, such as a class name
            out.add(i, e, TokenKind.FIELD);
        }
        continued = endsWithBackslash(i, to);
    }

    private boolean endsWithBackslash(int from, int to) {
        int n = 0;
        while (to - 1 - n >= from && s.charAt(to - 1 - n) == '\\') {
            n++;
        }
        return n % 2 == 1;
    }

    private void manifest(int from, int to) {
        int colon = s.indexOf(':', from);
        if (s.charAt(from) != ' ' && colon > from && colon < to) {
            out.add(from, colon, TokenKind.FIELD);
        }
    }

    private void ini(int i, int to) {
        char c = s.charAt(i);
        if (c == '#' || c == ';') {
            out.add(i, to, TokenKind.COMMENT);
        } else if (c == '[') {
            out.add(i, to, TokenKind.KEYWORD);
        } else {
            int e = s.indexOf('=', i);
            if (e > i && e < to) {
                out.add(i, e, TokenKind.FIELD);
                value(e + 1, to);
            }
        }
    }

    private void yaml(int from, int to) {
        int i = from;
        while (i + 1 < to && s.charAt(i) == '-' && s.charAt(i + 1) == ' ') {
            i += 2;
        }
        if (s.charAt(i) == '#') {
            out.add(i, to, TokenKind.COMMENT);
            return;
        }
        int e = i;
        while (e < to && !(s.charAt(e) == ':' && (e + 1 == to || s.charAt(e + 1) <= ' ')) && s.charAt(e) != '"' && s.charAt(e) != '#') {
            e++;
        }
        if (e < to && s.charAt(e) == ':') {
            out.add(i, e, TokenKind.FIELD);
            value(e + 1, to);
        } else {
            value(i, to);
        }
    }

    private void value(int from, int to) {
        int i = from;
        while (i < to) {
            char c = s.charAt(i);
            if (c == '"' || c == '\'') {
                int e = s.indexOf(c, i + 1);
                e = e < 0 || e >= to ? to : e + 1;
                out.add(i, e, TokenKind.STRING);
                i = e;
            } else if (c == '#' && s.charAt(i - 1) <= ' ') {
                out.add(i, to, TokenKind.COMMENT);
                return;
            } else if (Character.isLetterOrDigit(c)) {
                int e = i;
                while (e < to && s.charAt(e) > ' ' && s.charAt(e) != ',' && s.charAt(e) != ']') {
                    e++;
                }
                String w = s.substring(i, e);
                if (w.equals("true") || w.equals("false") || w.equals("null")) {
                    out.add(i, e, TokenKind.KEYWORD);
                } else if (w.chars().allMatch(x -> x >= '0' && x <= '9' || x == '.')) {
                    out.add(i, e, TokenKind.NUMBER);
                }
                i = e;
            } else {
                i++;
            }
        }
    }

    private void markdown(int i, int to) {
        if (s.startsWith("```", i)) {
            fence = !fence;
            out.add(i, to, TokenKind.STRING);
        } else if (fence) {
            out.add(i, to, TokenKind.STRING);
        } else if (s.charAt(i) == '#') {
            out.add(i, to, TokenKind.KEYWORD);
        } else if (s.charAt(i) == '>') {
            out.add(i, to, TokenKind.COMMENT);
        } else {
            int open = s.indexOf('`', i);
            while (open >= 0 && open < to) {
                int end = s.indexOf('`', open + 1);
                if (end < 0 || end >= to) {
                    return;
                }
                out.add(open, end + 1, TokenKind.STRING);
                open = s.indexOf('`', end + 1);
            }
        }
    }
}

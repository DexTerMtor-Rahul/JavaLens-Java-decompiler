package com.javalens.ui.common.text;

/** Colours XML, HTML, JSP and DTD: tags, attributes, values, comments, and the code inside scripts and JSP blocks. */
final class MarkupLexer {
    private final String s;
    private final Tokens.Builder out;
    private final Language language;

    MarkupLexer(String text, Tokens.Builder out, Language language) {
        this.s = text;
        this.out = out;
        this.language = language;
    }

    void run() {
        int n = s.length();
        int i = 0;
        while (i < n) {
            int at = next(i, n);
            if (at < 0) {
                return;
            }
            i = s.charAt(at) == '&' ? entity(at) : markup(at);
        }
    }

    /** The next '<' or '&'. */
    private int next(int from, int n) {
        for (int i = from; i < n; i++) {
            char c = s.charAt(i);
            if (c == '<' || c == '&') {
                return i;
            }
        }
        return -1;
    }

    private int entity(int at) {
        int e = at + 1;
        while (e < s.length() && e - at < 12 && (Character.isLetterOrDigit(s.charAt(e)) || s.charAt(e) == '#')) {
            e++;
        }
        if (e < s.length() && s.charAt(e) == ';' && e > at + 1) {
            out.add(at, e + 1, TokenKind.NUMBER);
            return e + 1;
        }
        return at + 1;
    }

    private int markup(int at) {
        if (s.startsWith("<!--", at)) {
            return piece(at, "-->", TokenKind.COMMENT);
        }
        if (s.startsWith("<![CDATA[", at)) {
            return piece(at, "]]>", TokenKind.STRING);
        }
        if (s.startsWith("<%--", at)) {
            return piece(at, "--%>", TokenKind.COMMENT);
        }
        if (language == Language.JSP && s.startsWith("<%", at)) {
            return jsp(at);
        }
        if (s.startsWith("<?", at)) {
            return piece(at, "?>", TokenKind.ANNOTATION);
        }
        if (s.startsWith("<!", at)) {
            int e = s.indexOf(language == Language.DTD || s.indexOf('[', at) < 0 ? '>' : '[', at);
            e = e < 0 ? s.length() : e + 1;
            tag(at, at + 2, e);
            return e;
        }
        int name = at + 1 < s.length() && s.charAt(at + 1) == '/' ? at + 2 : at + 1;
        if (name >= s.length() || !Character.isLetter(s.charAt(name)) && s.charAt(name) != '_') {
            return at + 1; // "a < b" in a text
        }
        int e = tag(at, name, s.length());
        return name == at + 1 && s.charAt(e - 1) == '>' && s.charAt(e - 2) != '/' ? inside(name, e) : e;
    }

    private int piece(int at, String end, TokenKind kind) {
        int e = s.indexOf(end, at + 2);
        e = e < 0 ? s.length() : e + end.length();
        out.add(at, e, kind);
        return e;
    }

    /** {@code <%@ page … %>} is a tag, everything else in {@code <% … %>} is Java. */
    private int jsp(int at) {
        int e = s.indexOf("%>", at);
        int end = e < 0 ? s.length() : e;
        int from = at + 2;
        if (from < end && s.charAt(from) == '@') {
            while (from < end && (s.charAt(from) == '@' || s.charAt(from) == ' ')) {
                from++;
            }
            out.add(at, at + 3, TokenKind.ANNOTATION);
            tag(from, from, end);
        } else {
            if (from < end && (s.charAt(from) == '=' || s.charAt(from) == '!')) {
                from++;
            }
            out.add(at, from, TokenKind.ANNOTATION);
            new ScriptLexer(s, out, ScriptLexer.Words.of(Language.JAVA)).run(from, end);
        }
        if (e >= 0) {
            out.add(e, e + 2, TokenKind.ANNOTATION);
            return e + 2;
        }
        return end;
    }

    /** Colours a tag from its name on; returns the offset after its '>'. */
    private int tag(int at, int name, int limit) {
        int i = name;
        while (i < limit && isName(s.charAt(i))) {
            i++;
        }
        out.add(Math.min(at, name), i, TokenKind.KEYWORD);
        while (i < limit) {
            char c = s.charAt(i);
            if (c == '>') {
                out.add(i, i + 1, TokenKind.KEYWORD);
                return i + 1;
            }
            if (c == '/' && i + 1 < limit && s.charAt(i + 1) == '>') {
                out.add(i, i + 2, TokenKind.KEYWORD);
                return i + 2;
            }
            if (c == '"' || c == '\'') {
                int e = s.indexOf(c, i + 1);
                e = e < 0 || e >= limit ? limit : e + 1;
                out.add(i, e, TokenKind.STRING);
                i = e;
            } else if (isName(c)) {
                int start = i;
                while (i < limit && isName(s.charAt(i))) {
                    i++;
                }
                out.add(start, i, TokenKind.FIELD);
            } else if (c == '<') {
                return i; // the tag before was never closed
            } else {
                i++;
            }
        }
        return limit;
    }

    private static boolean isName(char c) {
        return Character.isLetterOrDigit(c) || c == ':' || c == '-' || c == '_' || c == '.' || c == '#';
    }

    /** What stands in {@code <script>} and {@code <style>} is another language. */
    private int inside(int name, int from) {
        if (language != Language.HTML && language != Language.JSP) {
            return from;
        }
        for (String t : new String[]{"script", "style"}) {
            if (s.regionMatches(true, name, t, 0, t.length()) && !isName(s.charAt(name + t.length()))) {
                int e = from;
                while (e < s.length() && !s.regionMatches(true, e, "</" + t, 0, t.length() + 2)) {
                    e++;
                }
                if (language == Language.HTML || s.indexOf("<%", from) < 0 || s.indexOf("<%", from) > e) {
                    new ScriptLexer(s, out, ScriptLexer.Words.of(t.equals("style") ? Language.CSS : Language.JAVASCRIPT)).run(from, e);
                    return e;
                }
            }
        }
        return from;
    }
}

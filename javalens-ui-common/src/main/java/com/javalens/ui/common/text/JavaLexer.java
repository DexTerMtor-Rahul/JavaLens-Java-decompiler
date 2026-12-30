package com.javalens.ui.common.text;

import java.util.Set;

/**
 * Splits Java source into coloured pieces in one pass. It reads decompiler output and original
 * sources, so it never fails on broken code: whatever it doesn't recognise stays plain text.
 */
public final class JavaLexer {
    /** Words that are always keywords, plus the literals {@code true}, {@code false} and {@code null}. */
    private static final Set<String> KEYWORDS = Set.of(
            "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const", "continue",
            "default", "do", "double", "else", "enum", "extends", "final", "finally", "float", "for", "goto", "if",
            "implements", "import", "instanceof", "int", "interface", "long", "native", "new", "package", "private",
            "protected", "public", "return", "short", "static", "strictfp", "super", "switch", "synchronized", "this",
            "throw", "throws", "transient", "try", "void", "volatile", "while", "true", "false", "null");
    /** Words that are keywords only where they start a declaration or statement; elsewhere they are names. */
    private static final Set<String> CONTEXTUAL = Set.of("record", "sealed", "permits", "yield", "var", "module",
            "requires", "exports", "opens", "uses", "provides", "with", "to", "when");
    private static final Set<String> PRIMITIVES = Set.of(
            "boolean", "byte", "char", "double", "float", "int", "long", "short", "void");

    private final String s;
    private final int limit;
    private final Tokens.Builder out;

    /** What came before the current name, to tell declarations, fields and calls apart. */
    private enum Prev { NONE, NAME, TYPE_END, PRIMITIVE, KEYWORD, NEW, DOT, THIS, THIS_DOT, OTHER }

    private JavaLexer(String text, int limit) {
        this.s = text;
        this.limit = Math.min(limit, text.length());
        this.out = new Tokens.Builder(this.limit / 12 + 16);
    }

    public static Tokens lex(String text) {
        return lex(text, text.length());
    }

    /** Reads only the first {@code limit} characters (a piece that starts before the limit is complete). */
    public static Tokens lex(String text, int limit) {
        return new JavaLexer(text, limit).run();
    }

    private Tokens run() {
        int n = s.length();
        int i = 0;
        Prev prev = Prev.NONE;
        while (i < limit) {
            char c = s.charAt(i);
            if (c <= ' ') {
                i++;
            } else if (c == '/' && i + 1 < n && s.charAt(i + 1) == '/') {
                int e = endOfLine(i);
                out.add(i, e, TokenKind.COMMENT);
                i = e;
            } else if (c == '/' && i + 1 < n && s.charAt(i + 1) == '*') {
                int e = s.indexOf("*/", i + 2);
                e = e < 0 ? n : e + 2;
                out.add(i, e, TokenKind.COMMENT);
                i = e;
            } else if (c == '"') {
                int e = s.startsWith("\"\"\"", i) ? endOfTextBlock(i) : endOfQuoted(i, '"');
                out.add(i, e, TokenKind.STRING);
                i = e;
                prev = Prev.OTHER;
            } else if (c == '\'') {
                int e = endOfQuoted(i, '\'');
                out.add(i, e, TokenKind.STRING);
                i = e;
                prev = Prev.OTHER;
            } else if (c >= '0' && c <= '9' || c == '.' && i + 1 < n && isDigit(s.charAt(i + 1))) {
                int e = endOfNumber(i);
                out.add(i, e, TokenKind.NUMBER);
                i = e;
                prev = Prev.OTHER;
            } else if (c == '@' && i + 1 < n && Character.isJavaIdentifierStart(s.charAt(i + 1))) {
                int e = endOfName(i + 1);
                if (s.startsWith("interface", i + 1) && e == i + 10) {
                    out.add(i, e, TokenKind.KEYWORD);
                    prev = Prev.KEYWORD;
                } else {
                    while (e + 1 < n && s.charAt(e) == '.' && Character.isJavaIdentifierStart(s.charAt(e + 1))) {
                        e = endOfName(e + 1);
                    }
                    out.add(i, e, TokenKind.ANNOTATION);
                    prev = Prev.OTHER;
                }
                i = e;
            } else if (Character.isJavaIdentifierStart(c)) {
                int e = endOfName(i);
                prev = name(i, e, prev);
                i = e;
            } else {
                prev = c == '.' ? prev == Prev.THIS ? Prev.THIS_DOT : Prev.DOT
                        : c == '>' || c == ']' ? Prev.TYPE_END
                        : c == '[' && (prev == Prev.NAME || prev == Prev.PRIMITIVE) ? prev : Prev.OTHER;
                i++;
            }
        }
        return out.build();
    }

    private Prev name(int start, int end, Prev prev) {
        String w = s.substring(start, end);
        if (KEYWORDS.contains(w)) {
            out.add(start, end, TokenKind.KEYWORD);
            return w.equals("this") ? Prev.THIS : w.equals("new") ? Prev.NEW : PRIMITIVES.contains(w) ? Prev.PRIMITIVE : Prev.KEYWORD;
        }
        if (CONTEXTUAL.contains(w) && isContextualKeyword(w, end, prev)) {
            out.add(start, end, TokenKind.KEYWORD);
            return Prev.KEYWORD;
        }
        boolean call = next(end) == '(';
        if (call) {
            // "Order place(" and "void place(" declare a method; "new Order(" and "x.place(" do not.
            if (prev == Prev.NAME || prev == Prev.TYPE_END || prev == Prev.PRIMITIVE) {
                out.add(start, end, TokenKind.METHOD_DECL);
                return Prev.OTHER;
            }
        } else if (prev == Prev.THIS_DOT) {
            out.add(start, end, TokenKind.FIELD);
            return Prev.NAME;
        }
        if (looksLikeType(w)) {
            out.add(start, end, TokenKind.TYPE);
        }
        return Prev.NAME;
    }

    /** Java naming: starts with a capital and isn't a constant. A single capital is a type parameter. */
    private static boolean looksLikeType(String w) {
        if (!Character.isUpperCase(w.charAt(0))) {
            return false;
        }
        if (w.length() == 1) {
            return true;
        }
        for (int i = 1; i < w.length(); i++) {
            if (Character.isLowerCase(w.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    /** {@code record Point(}, {@code sealed interface}, {@code var x}: followed by a name, not by '.', '=' or '('. */
    private boolean isContextualKeyword(String w, int end, Prev prev) {
        if (prev == Prev.DOT || prev == Prev.THIS_DOT || prev == Prev.NAME && !w.equals("permits") && !w.equals("when")
                && !w.equals("to") && !w.equals("with")) {
            return false;
        }
        char c = next(end);
        if (w.equals("yield")) {
            return c != '=' && c != '.' && c != '(' && c != ')' && c != ';' && c != ',';
        }
        if (w.equals("var") || w.equals("record") || w.equals("sealed") || w.equals("permits")) {
            return Character.isJavaIdentifierStart(c);
        }
        // The module words and "when" are common names; only their own files and patterns use them as keywords.
        return moduleFile() && Character.isJavaIdentifierStart(c);
    }

    private Boolean module;

    private boolean moduleFile() {
        if (module == null) {
            int i = s.indexOf("module ");
            module = i >= 0 && !s.contains("class ") && s.indexOf('{', i) > 0;
        }
        return module;
    }

    /** The next character that isn't white space, or 0. */
    private char next(int i) {
        while (i < s.length()) {
            char c = s.charAt(i++);
            if (c > ' ') {
                return c;
            }
        }
        return 0;
    }

    private int endOfName(int i) {
        int n = s.length();
        while (i < n && Character.isJavaIdentifierPart(s.charAt(i))) {
            i++;
        }
        return i;
    }

    private int endOfLine(int i) {
        int e = s.indexOf('\n', i);
        return e < 0 ? s.length() : e;
    }

    /** After the closing quote, or at the end of the line when it is missing. */
    private int endOfQuoted(int i, char quote) {
        int n = s.length();
        int k = i + 1;
        while (k < n) {
            char c = s.charAt(k);
            if (c == '\\') {
                k += 2;
            } else if (c == quote) {
                return k + 1;
            } else if (c == '\n') {
                return k;
            } else {
                k++;
            }
        }
        return n;
    }

    private int endOfTextBlock(int i) {
        int n = s.length();
        int k = i + 3;
        while (k < n) {
            char c = s.charAt(k);
            if (c == '\\') {
                k += 2;
            } else if (c == '"' && s.startsWith("\"\"\"", k)) {
                return k + 3;
            } else {
                k++;
            }
        }
        return n;
    }

    /** Decimal, hex, octal, binary and floating point, with '_' and suffixes; "1..2" and "a[0].b" stop at the dot. */
    private int endOfNumber(int i) {
        int n = s.length();
        boolean hex = s.charAt(i) == '0' && i + 1 < n && (s.charAt(i + 1) | 32) == 'x';
        int k = i;
        while (k < n) {
            char c = s.charAt(k);
            if ((c == '+' || c == '-') && k > i) {
                char e = (char) (s.charAt(k - 1) | 32);
                if (!(hex ? e == 'p' : e == 'e')) {
                    break;
                }
            } else if (c == '.') {
                if (k + 1 < n && !isDigit(s.charAt(k + 1)) && !isExponentOrSuffix(s.charAt(k + 1), k + 2)) {
                    return s.charAt(k + 1) == '.' || Character.isJavaIdentifierStart(s.charAt(k + 1)) ? k : k + 1;
                }
            } else if (!Character.isLetterOrDigit(c) && c != '_') {
                break;
            }
            k++;
        }
        return k;
    }

    /** "1.f", "1.e5": the letter after the dot belongs to the number only when no name goes on after it. */
    private boolean isExponentOrSuffix(char c, int after) {
        char l = (char) (c | 32);
        boolean nameGoesOn = after < s.length() && Character.isJavaIdentifierPart(s.charAt(after));
        return (l == 'f' || l == 'd') && !nameGoesOn || l == 'e' && after < s.length() && isDigit(s.charAt(after));
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }
}

package com.javalens.ui.common.text;

import java.util.Set;

/** Colours the text form of bytecode: instructions, labels, descriptors, numbers, strings and comments. */
final class BytecodeLexer {
    private static final Set<String> MODIFIERS = Set.of("public", "private", "protected", "static", "final", "abstract", "synchronized",
            "class", "interface", "enum", "extends", "implements", "synthetic", "bridge", "varargs", "transient", "volatile", "native",
            "deprecated", "record", "default");

    private final String s;
    private final Tokens.Builder out;

    BytecodeLexer(String text, Tokens.Builder out) {
        this.s = text;
        this.out = out;
    }

    void run() {
        int from = 0;
        while (from <= s.length()) {
            int to = s.indexOf('\n', from);
            to = to < 0 ? s.length() : to;
            line(from, to);
            from = to + 1;
        }
    }

    private void line(int from, int to) {
        // Members are indented by two, instructions by four.
        boolean member = to - from > 2 && s.charAt(from) == ' ' && s.charAt(from + 1) == ' ' && s.charAt(from + 2) != ' ';
        boolean first = true;
        int i = from;
        while (i < to) {
            char c = s.charAt(i);
            int start = i;
            if (c == '/' && i + 1 < to && s.charAt(i + 1) == '/') {
                out.add(i, to, TokenKind.COMMENT);
                return;
            } else if (c == '"') {
                i = quoted(i, to);
                out.add(start, i, TokenKind.STRING);
            } else if (c == '(' || c == '[' && i + 1 < to && Character.isUpperCase(s.charAt(i + 1))) {
                while (i < to && s.charAt(i) != ' ' && s.charAt(i) != ',') {
                    i++;
                }
                out.add(start, i, TokenKind.TYPE); // a descriptor: (Lcom/acme/Order;)V
            } else if (Character.isDigit(c) || c == '-' && i + 1 < to && Character.isDigit(s.charAt(i + 1))) {
                i++;
                while (i < to && (Character.isLetterOrDigit(s.charAt(i)) || s.charAt(i) == '.')) {
                    i++;
                }
                out.add(start, i, TokenKind.NUMBER);
            } else if (Character.isJavaIdentifierStart(c) || c == '<' || c == '@') {
                i++;
                while (i < to && isName(s.charAt(i))) {
                    i++;
                }
                TokenKind k = kind(start, i, first, member, to);
                if (k != null) {
                    out.add(start, i, k);
                }
            } else {
                i++;
                if (c == ' ') {
                    continue;
                }
            }
            first = false;
        }
    }

    private TokenKind kind(int start, int end, boolean first, boolean member, int lineEnd) {
        if (s.charAt(start) == '@') {
            return TokenKind.ANNOTATION;
        }
        if (first && isInstruction(start, end)) {
            return TokenKind.KEYWORD;
        }
        if (isLabel(start, end)) {
            return TokenKind.ANNOTATION;
        }
        if (MODIFIERS.contains(s.substring(start, end))) {
            return TokenKind.KEYWORD;
        }
        if (member && end < lineEnd && s.charAt(end) == '(') {
            return TokenKind.METHOD_DECL;
        }
        return null;
    }

    private static boolean isName(char c) {
        return Character.isJavaIdentifierPart(c) || c == '/' || c == '.' || c == '<' || c == '>' || c == ';';
    }

    private boolean isInstruction(int start, int end) {
        for (int i = start; i < end; i++) {
            char c = s.charAt(i);
            if (!(c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_')) {
                return false;
            }
        }
        return end - start > 1 && !isLabel(start, end);
    }

    /** L0, L12 … */
    private boolean isLabel(int start, int end) {
        if (s.charAt(start) != 'L' || end - start < 2) {
            return false;
        }
        for (int i = start + 1; i < end; i++) {
            if (!Character.isDigit(s.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private int quoted(int from, int to) {
        int i = from + 1;
        while (i < to && s.charAt(i) != '"') {
            i += s.charAt(i) == '\\' ? 2 : 1;
        }
        return Math.min(to, i + 1);
    }
}

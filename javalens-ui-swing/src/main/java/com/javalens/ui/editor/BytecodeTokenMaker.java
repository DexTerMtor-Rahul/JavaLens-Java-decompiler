package com.javalens.ui.editor;

import org.fife.ui.rsyntaxtextarea.AbstractTokenMaker;
import org.fife.ui.rsyntaxtextarea.Token;
import org.fife.ui.rsyntaxtextarea.TokenMap;
import org.fife.ui.rsyntaxtextarea.TokenTypes;

import javax.swing.text.Segment;

/**
 * Highlighting for ASM Textifier output: mnemonics as keywords, numbers, labels, descriptors
 * and comments.
 */
public class BytecodeTokenMaker extends AbstractTokenMaker {

    @Override
    public TokenMap getWordsToHighlight() {
        return new TokenMap();
    }

    @Override
    public Token getTokenList(Segment text, int initialTokenType, int startOffset) {
        resetTokenList();
        char[] a = text.array;
        int off = text.offset;
        int end = off + text.count;
        int newStart = startOffset - off;
        int i = off;
        boolean firstWord = true;
        while (i < end) {
            char c = a[i];
            int s = i;
            if (c == ' ' || c == '\t') {
                while (i < end && (a[i] == ' ' || a[i] == '\t')) {
                    i++;
                }
                addToken(text, s, i - 1, TokenTypes.WHITESPACE, newStart + s);
                continue;
            }
            if (c == '/' && i + 1 < end && a[i + 1] == '/') {
                addToken(text, s, end - 1, TokenTypes.COMMENT_EOL, newStart + s);
                i = end;
                break;
            }
            if (c == '"') {
                i++;
                while (i < end && a[i] != '"') {
                    if (a[i] == '\\') {
                        i++;
                    }
                    i++;
                }
                i = Math.min(end, i + 1);
                addToken(text, s, i - 1, TokenTypes.LITERAL_STRING_DOUBLE_QUOTE, newStart + s);
                continue;
            }
            if (c == '(' || c == '[' && i + 1 < end && (a[i + 1] == 'L' || a[i + 1] == '[' || Character.isUpperCase(a[i + 1]))) {
                // A descriptor: (Lfoo/Bar;)V or [Ljava/lang/String;
                while (i < end && a[i] != ' ' && a[i] != ',') {
                    i++;
                }
                addToken(text, s, i - 1, TokenTypes.PREPROCESSOR, newStart + s);
                firstWord = false;
                continue;
            }
            if (Character.isDigit(c) || c == '-' && i + 1 < end && Character.isDigit(a[i + 1])) {
                i++;
                while (i < end && (Character.isLetterOrDigit(a[i]) || a[i] == '.')) {
                    i++;
                }
                addToken(text, s, i - 1, TokenTypes.LITERAL_NUMBER_DECIMAL_INT, newStart + s);
                firstWord = false;
                continue;
            }
            if (Character.isJavaIdentifierStart(c) || c == '<') {
                i++;
                while (i < end && (Character.isJavaIdentifierPart(a[i]) || a[i] == '/' || a[i] == '.' || a[i] == '$'
                        || a[i] == '<' || a[i] == '>' || a[i] == ';')) {
                    i++;
                }
                int type = TokenTypes.IDENTIFIER;
                String w = new String(a, s, i - s);
                if (firstWord && isMnemonic(w)) {
                    type = TokenTypes.RESERVED_WORD;
                } else if (firstWord && w.matches("L\\d+")) {
                    type = TokenTypes.PREPROCESSOR;
                } else if (w.matches("L\\d+")) {
                    type = TokenTypes.PREPROCESSOR;
                } else if (isModifier(w)) {
                    type = TokenTypes.RESERVED_WORD_2;
                }
                addToken(text, s, i - 1, type, newStart + s);
                firstWord = false;
                continue;
            }
            i++;
            addToken(text, s, s, TokenTypes.OPERATOR, newStart + s);
        }
        addNullToken();
        return firstToken;
    }

    private static boolean isMnemonic(String w) {
        if (w.length() < 2) {
            return false;
        }
        for (int i = 0; i < w.length(); i++) {
            char c = w.charAt(i);
            if (!(Character.isUpperCase(c) || Character.isDigit(c) || c == '_')) {
                return false;
            }
        }
        return true;
    }

    private static boolean isModifier(String w) {
        return switch (w) {
            case "public", "private", "protected", "static", "final", "abstract", "synchronized", "class",
                    "interface", "enum", "extends", "implements", "synthetic", "bridge", "varargs", "transient",
                    "volatile", "native", "deprecated", "record" -> true;
            default -> false;
        };
    }
}

package com.javalens.ui.editor;

import org.fife.ui.rsyntaxtextarea.Token;
import org.fife.ui.rsyntaxtextarea.TokenTypes;
import org.fife.ui.rsyntaxtextarea.modes.JavaTokenMaker;

import javax.swing.text.Segment;

/**
 * Java highlighting plus IDE touches: lines whose first non-blank character is {@link CodeArea#HINT_MARK} are
 * code-vision hints drawn faint and italic; method names before '(' in declarations and calls
 * are coloured as functions; {@code this.x} fields are coloured as fields.
 */
public class JavaHintTokenMaker extends JavaTokenMaker {

    @Override
    public Token getTokenList(Segment text, int initialTokenType, int startOffset) {
        int mark = hintMarkAt(text);
        if (mark >= 0) {
            // Hint line: indentation (a whitespace token, so indent guides run through), then the hint.
            resetTokenList();
            int end = text.offset + text.count - 1;
            if (mark > 0) {
                addToken(text.array, text.offset, text.offset + mark - 1, TokenTypes.WHITESPACE, startOffset);
            }
            addToken(text.array, text.offset + mark, end, TokenTypes.COMMENT_MARKUP, startOffset + mark);
            addNullToken();
            return firstToken;
        }
        Token first = super.getTokenList(text, initialTokenType, startOffset);
        recolor(first);
        return first;
    }

    /** Index (relative to the segment) of the hint mark after leading indentation, or -1. */
    private static int hintMarkAt(Segment text) {
        int i = 0;
        while (i < text.count && (text.array[text.offset + i] == ' ' || text.array[text.offset + i] == '\t')) {
            i++;
        }
        return i < text.count && text.array[text.offset + i] == CodeArea.HINT_MARK ? i : -1;
    }

    /** Re-types identifiers: declarations ("Type name(") as functions, "this.name" as fields. */
    private static void recolor(Token first) {
        Token prevSig = null;
        Token prevPrevSig = null;
        for (Token t = first; t != null && t.isPaintable(); t = t.getNextToken()) {
            if (t.isWhitespace()) {
                continue;
            }
            if (t.getType() == TokenTypes.FUNCTION && !isCallOrDecl(t)) {
                // RSyntaxTextArea marks well-known JDK classes (Date, HashMap) as functions: show them as types.
                t.setType(TokenTypes.IDENTIFIER);
            }
            if (t.getType() == TokenTypes.IDENTIFIER) {
                Token next = nextSignificant(t);
                boolean call = next != null && next.isSingleChar('(');
                if (call && prevSig != null && (prevSig.getType() == TokenTypes.IDENTIFIER
                        || prevSig.getType() == TokenTypes.DATA_TYPE || prevSig.isSingleChar('>')
                        || prevSig.isSingleChar(']') || prevSig.getType() == TokenTypes.RESERVED_WORD
                        && (prevSig.is(TokenTypes.RESERVED_WORD, "void")))) {
                    // "Order placeOrder(" or "void validate(": a declaration
                    t.setType(TokenTypes.FUNCTION);
                } else if (!call && prevSig != null && prevSig.isSingleChar('.') && prevPrevSig != null
                        && prevPrevSig.is(TokenTypes.RESERVED_WORD, "this")) {
                    t.setType(TokenTypes.VARIABLE);
                }
            }
            prevPrevSig = prevSig;
            prevSig = t;
        }
    }

    private static boolean isCallOrDecl(Token t) {
        Token next = nextSignificant(t);
        return next != null && next.isSingleChar('(');
    }

    private static Token nextSignificant(Token t) {
        Token n = t.getNextToken();
        while (n != null && n.isPaintable() && n.isWhitespace()) {
            n = n.getNextToken();
        }
        return n != null && n.isPaintable() ? n : null;
    }
}

package com.javalens.ui.common.text;

/** Colours for every {@link Language}. No lexer fails on broken text; what it doesn't know stays plain. */
public final class Lexers {
    private Lexers() {
    }

    public static Tokens lex(Language language, String text) {
        Tokens.Builder out = new Tokens.Builder(text.length() / 16 + 16);
        switch (language) {
            case PLAIN -> {
                return Tokens.NONE;
            }
            case JAVA -> {
                return JavaLexer.lex(text);
            }
            case BYTECODE -> new BytecodeLexer(text, out).run();
            case XML, HTML, JSP, DTD -> new MarkupLexer(text, out, language).run();
            case PROPERTIES, MANIFEST, YAML, INI, MARKDOWN -> new LineLexer(text, out, language).run();
            default -> new ScriptLexer(text, out, ScriptLexer.Words.of(language)).run(0, text.length());
        }
        return out.build();
    }
}

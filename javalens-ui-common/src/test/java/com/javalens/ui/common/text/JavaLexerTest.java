package com.javalens.ui.common.text;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class JavaLexerTest {

    /** "KIND:text" for every coloured piece. */
    private static List<String> lex(String src) {
        Tokens t = JavaLexer.lex(src);
        List<String> out = new ArrayList<>();
        int last = 0;
        for (int i = 0; i < t.size(); i++) {
            assertThat(t.start(i)).as("pieces are in order and don't overlap").isGreaterThanOrEqualTo(last);
            last = t.end(i);
            out.add(t.kind(i) + ":" + src.substring(t.start(i), t.end(i)));
        }
        return out;
    }

    @Test
    void declarationsCallsAndFields() {
        assertThat(lex("private Order place(int n) { this.total = n; return new Order(this.map.get(n)); }")).containsExactly(
                "KEYWORD:private", "TYPE:Order", "METHOD_DECL:place", "KEYWORD:int", "KEYWORD:this", "FIELD:total",
                "KEYWORD:return", "KEYWORD:new", "TYPE:Order", "KEYWORD:this", "FIELD:map");
    }

    @Test
    void genericAndArrayReturnTypesDeclareMethods() {
        assertThat(lex("List<String> names() {} byte[] data() {} void run() {}")).contains(
                "METHOD_DECL:names", "METHOD_DECL:data", "METHOD_DECL:run");
        assertThat(lex("if (ready()) other.names();")).doesNotContain("METHOD_DECL:ready", "METHOD_DECL:names");
    }

    @Test
    void stringsCharsAndTextBlocks() {
        assertThat(lex("a = \"x\\\"y // no\"; c = '\\'';")).containsExactly("STRING:\"x\\\"y // no\"", "STRING:'\\''");
        assertThat(lex("s = \"\"\"\n  one \"two\"\n  \"\"\";")).containsExactly("STRING:\"\"\"\n  one \"two\"\n  \"\"\"");
        assertThat(lex("s = \"open\nint x;")).containsExactly("STRING:\"open", "KEYWORD:int");
    }

    @Test
    void comments() {
        assertThat(lex("// one\n/* two\n three */ int x; /* open")).containsExactly(
                "COMMENT:// one", "COMMENT:/* two\n three */", "KEYWORD:int", "COMMENT:/* open");
    }

    @Test
    void numbers() {
        assertThat(lex("0x1F 1_000L 1.5e-3f .5 0b101 1.0 a[0].b 0x1.8p-2 1.")).containsExactly("NUMBER:0x1F", "NUMBER:1_000L",
                "NUMBER:1.5e-3f", "NUMBER:.5", "NUMBER:0b101", "NUMBER:1.0", "NUMBER:0", "NUMBER:0x1.8p-2", "NUMBER:1.");
        assertThat(lex("x = 1-2;")).containsExactly("NUMBER:1", "NUMBER:2");
    }

    @Test
    void annotations() {
        assertThat(lex("@Override @javax.ejb.EJB(name = \"x\") @interface A")).containsExactly("ANNOTATION:@Override",
                "ANNOTATION:@javax.ejb.EJB", "STRING:\"x\"", "KEYWORD:@interface", "TYPE:A");
    }

    @Test
    void contextualKeywordsStayNamesElsewhere() {
        assertThat(lex("record Point(int x) {}")).startsWith("KEYWORD:record");
        assertThat(lex("var x = record.get(); sealed interface S permits A {}")).containsExactly("KEYWORD:var",
                "KEYWORD:sealed", "KEYWORD:interface", "TYPE:S", "KEYWORD:permits", "TYPE:A");
        assertThat(lex("int record = 1; module.open(to, with);")).containsExactly("KEYWORD:int", "NUMBER:1");
        assertThat(lex("module a.b { requires java.base; }")).containsExactly("KEYWORD:module", "KEYWORD:requires");
    }

    @Test
    void constantsAreNotTypes() {
        assertThat(lex("T x = MAX_VALUE + Integer.MAX_VALUE;")).containsExactly("TYPE:T", "TYPE:Integer");
    }

    @Test
    void lookupByOffset() {
        String src = "int x; // c";
        Tokens t = JavaLexer.lex(src);
        assertThat(t.kindAt(0)).isEqualTo(TokenKind.KEYWORD);
        assertThat(t.kindAt(2)).isEqualTo(TokenKind.KEYWORD);
        assertThat(t.kindAt(3)).isNull();
        assertThat(t.kindAt(src.length() - 1)).isEqualTo(TokenKind.COMMENT);
        assertThat(t.kindAt(src.length())).isNull();
    }
}

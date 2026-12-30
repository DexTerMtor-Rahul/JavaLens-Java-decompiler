package com.javalens.ui.common.text;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LexersTest {
    /** "KIND text" of every coloured piece. */
    private static List<String> pieces(Language l, String text) {
        Tokens t = Lexers.lex(l, text);
        List<String> out = new java.util.ArrayList<>();
        int before = 0;
        for (int i = 0; i < t.size(); i++) {
            assertThat(t.start(i)).as("pieces don't overlap").isGreaterThanOrEqualTo(before);
            before = t.end(i);
            out.add(t.kind(i) + " " + text.substring(t.start(i), t.end(i)));
        }
        return out;
    }

    @Test
    void theNameOfAFileGivesItsLanguage() {
        assertThat(Language.of("WEB-INF/web.xml")).isEqualTo(Language.XML);
        assertThat(Language.of("META-INF/MANIFEST.MF")).isEqualTo(Language.MANIFEST);
        assertThat(Language.of("META-INF/services/com.acme.Service")).isEqualTo(Language.PROPERTIES);
        assertThat(Language.of("a/Dockerfile")).isEqualTo(Language.DOCKERFILE);
        assertThat(Language.of("README")).isEqualTo(Language.PLAIN);
        assertThat(Language.of("logo.unknown")).isEqualTo(Language.PLAIN);
    }

    @Test
    void xmlTagsAttributesValuesAndComments() {
        assertThat(pieces(Language.XML, "<?xml version=\"1.0\"?><!-- c --><a:b id=\"1\" x='>'>t &amp; u</a:b><c/>")).containsExactly(
                "ANNOTATION <?xml version=\"1.0\"?>", "COMMENT <!-- c -->", "KEYWORD <a:b", "FIELD id", "STRING \"1\"", "FIELD x", "STRING '>'",
                "KEYWORD >", "NUMBER &amp;", "KEYWORD </a:b", "KEYWORD >", "KEYWORD <c", "KEYWORD />");
        assertThat(pieces(Language.XML, "<a b=\"never closed")).containsExactly("KEYWORD <a", "FIELD b", "STRING \"never closed");
        assertThat(pieces(Language.XML, "1 < 2 & 3 <")).isEmpty();
    }

    @Test
    void jspAndHtmlHoldOtherLanguages() {
        assertThat(pieces(Language.JSP, "<%@ page import=\"x\" %><%-- c --%><p><% if (a) { %></p>")).contains(
                "ANNOTATION <%@", "FIELD import", "STRING \"x\"", "COMMENT <%-- c --%>", "KEYWORD <p", "KEYWORD if", "KEYWORD </p");
        assertThat(pieces(Language.HTML, "<script>var a = 'b'; // c\n</script><b>")).containsSequence(
                "KEYWORD var", "STRING 'b'", "COMMENT // c", "KEYWORD </script");
    }

    @Test
    void propertiesManifestAndYaml() {
        assertThat(pieces(Language.PROPERTIES, "# note\nkey = value\nlong=a\\\n  b=c\ncom.acme.Impl")).containsExactly(
                "COMMENT # note", "FIELD key", "FIELD long");
        assertThat(pieces(Language.MANIFEST, "Main-Class: com.acme.App\nClass-Path: a.jar\n b:c.jar")).containsExactly("FIELD Main-Class", "FIELD Class-Path");
        assertThat(pieces(Language.YAML, "a:\n  - b: \"x\" # note\n    c: 12\n    d: http://x")).containsExactly(
                "FIELD a", "FIELD b", "STRING \"x\"", "COMMENT # note", "FIELD c", "NUMBER 12", "FIELD d");
    }

    @Test
    void jsonKeysAndSqlWords() {
        assertThat(pieces(Language.JSON, "{\"a\" : \"b\", \"c\": [1, true]}")).containsExactly(
                "FIELD \"a\"", "STRING \"b\"", "FIELD \"c\"", "NUMBER 1", "KEYWORD true");
        assertThat(pieces(Language.SQL, "SELECT a FROM t WHERE x = 'it''s' -- note\nAND 1")).containsExactly(
                "KEYWORD SELECT", "KEYWORD FROM", "KEYWORD WHERE", "STRING 'it'", "STRING 's'", "COMMENT -- note", "KEYWORD AND", "NUMBER 1");
        assertThat(pieces(Language.CSS, "a:hover { color: #fff; margin-top: 1px }")).containsExactly(
                "FIELD color", "NUMBER #fff", "FIELD margin-top", "NUMBER 1px");
    }

    @Test
    void bytecodeOfAMethod() {
        String text = "// class version 65.0 (65)\npublic class com/acme/A {\n\n  public run(I)V\n   L0\n    LINENUMBER 3 L0\n"
                + "    LDC \"x y\"\n    INVOKEVIRTUAL com/acme/A.go (Ljava/lang/String;)V\n    RETURN\n    MAXSTACK = 2\n}";
        assertThat(pieces(Language.BYTECODE, text)).containsSubsequence("COMMENT // class version 65.0 (65)", "KEYWORD public", "KEYWORD class",
                "METHOD_DECL run", "TYPE (I)V", "ANNOTATION L0", "KEYWORD LINENUMBER", "NUMBER 3", "KEYWORD LDC", "STRING \"x y\"",
                "KEYWORD INVOKEVIRTUAL", "TYPE (Ljava/lang/String;)V", "KEYWORD RETURN");
        List<Fold> folds = CodeDocument.of(Language.BYTECODE, text, new int[0]).folds();
        assertThat(folds).containsExactly(new Fold(3, 9, Fold.Kind.BLOCK, 1));
    }

    @Test
    void elementsAndBracketsCollapse() {
        assertThat(CodeDocument.of(Language.XML, "<a>\n<b\n x='1'>\n t\n</b>\n<c/>\n</a>\n", new int[0]).folds())
                .extracting(Fold::first, Fold::last).containsExactly(org.assertj.core.groups.Tuple.tuple(0, 6), org.assertj.core.groups.Tuple.tuple(1, 4));
        assertThat(CodeDocument.of(Language.HTML, "<p>\n<br>\n</p>\n</x>", new int[0]).folds()).extracting(Fold::first).containsExactly(0);
        assertThat(CodeDocument.of(Language.JSON, "{\n \"a\": [\n 1 ]\n}", new int[0]).folds()).extracting(Fold::first).containsExactly(0, 1);
    }

    /** Half a file, or one with another ending, must not break the viewer. */
    @Test
    void noTextBreaksALexer() {
        String all = "<%@ <!-- \"'` /* // # @ $ % { } [ ] < > & : = \\ \n\t<a b='<% \"\"\" -- :: ### \u00e4\u4e00\ud83d\ude00 L0 (I)V 12.5e3 <![CDATA[ ]] rem ";
        for (Language l : Language.values()) {
            for (int from = 0; from < all.length(); from++) {
                pieces(l, all.substring(from));
                pieces(l, all.substring(0, from));
                CodeDocument.of(l, all.substring(from), new int[0]);
            }
        }
    }
}

package com.javalens.ui.common.text;

import org.junit.jupiter.api.Test;

import java.util.BitSet;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class CodeDocumentTest {
    private static final String SRC = String.join("\n",
            "package a;",                        // 0
            "import java.util.List;",            // 1
            "import java.util.Map;",             // 2
            "/**",                               // 3
            " * Doc { not a block }",            // 4
            " */",                               // 5
            "class A {",                         // 6
            "   void one() {",                   // 7
            "      if (x) {",                    // 8
            "         s = \"{\";",               // 9
            "      } else {",                    // 10
            "         y();",                     // 11
            "      }",                           // 12
            "   }",                              // 13
            "   int two() { return 2; }",        // 14
            "}");                                // 15

    private static BitSet closed(int... folds) {
        BitSet b = new BitSet();
        IntStream.of(folds).forEach(b::set);
        return b;
    }

    @Test
    void lines() {
        LineIndex l = new LineIndex("ab\r\nc\n\nd");
        assertThat(IntStream.range(0, l.lines()).mapToObj(l::line)).containsExactly("ab", "c", "", "d");
        assertThat(l.lineOf(0)).isZero();
        assertThat(l.lineOf(3)).isZero();
        assertThat(l.lineOf(4)).isEqualTo(1);
        assertThat(l.lineOf(99)).isEqualTo(3);
        assertThat(l.longest()).isEqualTo(2);
        assertThat(new LineIndex("").lines()).isEqualTo(1);
    }

    @Test
    void findsBlocksCommentsAndImports() {
        List<Fold> folds = CodeDocument.java(SRC, new int[0]).folds();
        assertThat(folds).extracting(f -> f.kind() + " " + f.first() + "-" + f.last()).containsExactly(
                "IMPORTS 1-2", "COMMENT 3-5", "BLOCK 6-15", "BLOCK 7-13", "BLOCK 8-9", "BLOCK 10-12");
    }

    @Test
    void rowsWithoutHintsOrFoldsAreTheLines() {
        RowMap m = new RowMap(5, new int[0], List.of(), closed());
        assertThat(m.rows()).isEqualTo(5);
        assertThat(m.row(3)).isEqualTo(3);
        assertThat(m.line(3)).isEqualTo(3);
        assertThat(m.isVisible(3)).isTrue();
    }

    @Test
    void hintsAddRowsAndFoldsHideLines() {
        CodeDocument d = CodeDocument.java(SRC, new int[0]);
        int[] hints = {7, 14};
        RowMap open = new RowMap(16, hints, d.folds(), closed());
        assertThat(open.rows()).isEqualTo(18);
        assertThat(open.isHint(7)).isTrue();
        assertThat(open.hint(7)).isZero();
        assertThat(open.line(7)).as("a hint belongs to the line below it").isEqualTo(7);
        assertThat(open.row(7)).isEqualTo(8);

        RowMap method = new RowMap(16, hints, d.folds(), closed(3, 4)); // one() and the if inside it
        assertThat(method.rows()).isEqualTo(18 - 6);
        assertThat(method.isVisible(7)).isTrue();
        assertThat(method.isVisible(8)).isFalse();
        assertThat(method.row(11)).as("a hidden line shows as its block").isEqualTo(method.row(7));
        assertThat(method.line(method.row(7) + 2)).isEqualTo(14);
        assertThat(method.isHint(method.row(7) + 1)).isTrue();

        RowMap whole = new RowMap(16, hints, d.folds(), closed(2, 3));
        assertThat(whole.rows()).as("hints inside a collapsed block hide too").isEqualTo(7);
        assertThat(whole.row(15)).isEqualTo(6);
    }

    @Test
    void indentUnitIsTheStepBetweenLines() {
        assertThat(CodeDocument.java(SRC, new int[0]).indentUnit()).isEqualTo(3);
        assertThat(CodeDocument.java("class A {\n    int x;\n\n    void y() {\n        z();\n    }\n}", new int[0]).indentUnit()).isEqualTo(4);
        assertThat(CodeDocument.java("a {\n  b {\n    c;\n  }\n}", new int[0]).indentUnit()).isEqualTo(2);
        assertThat(CodeDocument.java("", new int[0]).indentUnit()).isEqualTo(4);
        assertThat(CodeDocument.java("/**\n * one\n */\nclass A { }", new int[0]).indentUnit()).as("comments don't count").isEqualTo(4);
    }

    @Test
    void previewColoursOnlyTheStart() {
        String big = "int x;\n".repeat(20_000);
        assertThat(CodeDocument.needsPreview(big)).isTrue();
        CodeDocument p = CodeDocument.javaPreview(big, new int[0]);
        assertThat(p.lines().lines()).isEqualTo(20_001);
        assertThat(p.tokens().size()).isBetween(1_000, 10_000);
        assertThat(p.tokens().kindAt(0)).isEqualTo(TokenKind.KEYWORD);
    }
}

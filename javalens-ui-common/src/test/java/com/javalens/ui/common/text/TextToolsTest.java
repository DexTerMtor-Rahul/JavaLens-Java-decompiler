package com.javalens.ui.common.text;

import org.junit.jupiter.api.Test;

import java.util.BitSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TextToolsTest {
    private static final String CLASS = """
            package demo;

            import java.util.List;
            import java.util.Map;

            public class Shop {
               private int count;

               int add(int n) {
                  if (n > 0) {
                     count = count + n; // count (
                  }
                  return count;
               }

               String name() {
                  return "count)";
               }
            }
            """;
    private static final CodeDocument DOC = CodeDocument.java(CLASS, new int[0]);

    private static int line(String part) {
        return DOC.lines().lineOf(CLASS.indexOf(part));
    }

    @Test
    void wordsAreFoundInsideAndJustBehindThem() {
        String s = "a.foo (x)";
        assertThat(TextTools.wordAt(s, 3)).containsExactly(2, 5);
        assertThat(TextTools.wordAt(s, 5)).containsExactly(2, 5);
        assertThat(TextTools.wordAt(s, 6)).as("between a space and a bracket").isNull();
        assertThat(TextTools.nextWord(s, 2)).as("over the word and the space").isEqualTo(6);
        assertThat(TextTools.previousWord(s, 6)).isEqualTo(2);
        assertThat(TextTools.nextWord("ab\ncd", 2)).as("a line break is a step of its own").isEqualTo(3);
        assertThat(TextTools.previousWord("ab", 0)).isZero();
        assertThat(TextTools.nextWord("ab", 2)).isEqualTo(2);
    }

    @Test
    void bracketsMatchButNotThoseInTextAndComments() {
        int open = CLASS.indexOf('{', CLASS.indexOf("add"));
        int close = CLASS.indexOf("}\n\n   String");
        assertThat(TextTools.brackets(DOC, open)).containsExactly(open, close);
        assertThat(TextTools.brackets(DOC, close + 1)).as("just behind it").containsExactly(close, open);
        assertThat(TextTools.brackets(DOC, CLASS.indexOf("// count (") + 9)).isNull();
        assertThat(TextTools.brackets(DOC, CLASS.indexOf("count)\"") + 6)).isNull();
    }

    @Test
    void theSameNameIsFoundElsewhereButNotInTextAndComments() {
        int[] at = TextTools.occurrences(DOC, CLASS.indexOf("count;"));
        assertThat(at).hasSize(4);
        assertThat(at).satisfies(all -> java.util.Arrays.stream(all).forEach(o -> assertThat(CLASS.startsWith("count", o)).isTrue()));
        assertThat(TextTools.occurrences(DOC, CLASS.indexOf("return"))).as("a keyword").isEmpty();
        assertThat(TextTools.occurrences(DOC, CLASS.indexOf("Shop"))).as("only once in the text").isEmpty();
    }

    @Test
    void theTopEdgeKeepsTypeAndMethodButNoConditions() {
        RowMap rows = new RowMap(DOC.lines().lines(), new int[0], DOC.folds(), new BitSet());
        assertThat(TextTools.pinned(DOC, rows, line("count = count"), 3)).containsExactly(line("class Shop"), line("int add"));
        assertThat(TextTools.pinned(DOC, rows, line("count = count"), 1)).as("the innermost when there is room for one").hasSize(1);
        assertThat(TextTools.pinned(DOC, rows, line("import java.util.List"), 3)).isEmpty();
    }

    @Test
    void foldsOpenForALineAndSurviveNewText() {
        BitSet closed = new BitSet();
        int method = TextTools.foldAround(DOC, line("return count"));
        closed.set(method);
        assertThat(DOC.folds().get(method).first()).isEqualTo(line("int add"));
        CodeDocument longer = CodeDocument.java(CLASS.replace("package demo;", "// by another engine\npackage demo;"), new int[0]);
        BitSet kept = TextTools.carry(DOC, closed, longer);
        assertThat(kept.cardinality()).isEqualTo(1);
        assertThat(longer.lines().line(longer.folds().get(kept.nextSetBit(0)).first())).contains("int add");
        assertThat(TextTools.unfold(DOC, closed, line("return count"))).isTrue();
        assertThat(closed.isEmpty()).isTrue();
        assertThat(TextTools.unfold(DOC, closed, line("return count"))).isFalse();
    }

    @Test
    void oddTextIsNoProblem() {
        for (String s : List.of("", "\n", "(", "}{", "\"", "/*")) {
            CodeDocument d = CodeDocument.java(s, new int[0]);
            for (int i = 0; i <= s.length(); i++) {
                TextTools.brackets(d, i);
                TextTools.occurrences(d, i);
                assertThat(TextTools.nextWord(s, i)).isBetween(i, s.length());
                assertThat(TextTools.previousWord(s, i)).isBetween(0, i);
            }
        }
    }
}

package com.javalens.ui.common.compare;

import com.javalens.api.decompile.LineMap;
import com.javalens.core.SourceDocument;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class OutputTest {
    /** @param lines each "original line|text", with 0 for none */
    private static Output output(String... lines) {
        int[] originals = new int[lines.length];
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            originals[i] = Integer.parseInt(lines[i].substring(0, lines[i].indexOf('|')));
            text.append(lines[i].substring(lines[i].indexOf('|') + 1)).append('\n');
        }
        return new Output(new SourceDocument(null, null, "a/B", text.toString(), new LineMap(originals), "x", "X", 1, false, List.of(), 65, true));
    }

    private final Output a = output("0|class B {", "0|  void m() {", "10|    this.x = y;", "11|    foo((String) z);", "11|      .bar();", "12|  }", "0|", "20|    end();");
    private final Output b = output("0|class B", "0|{", "0|  void m()", "0|  {", "10|    this.x  =  y;", "11|    foo(z).bar();", "15|    other();", "20|    end();");

    @Test
    void linesThatComeFromTheSamePlaceLieBesideEachOther() {
        assertThat(b.beside(a, 3)).as("both know line 10").isEqualTo(5);
        assertThat(b.beside(a, 1)).as("two lines above it").isEqualTo(3);
        assertThat(a.beside(b, 1)).as("not above the top").isEqualTo(1);
        assertThat(b.beside(a, 6)).as("line 12 is only in one, 11 is the closest").isEqualTo(6);
        assertThat(b.beside(a, 7)).isEqualTo(7);
        assertThat(b.beside(a, 9)).as("after the last one").isZero();
        assertThat(a.lineOf(9)).isZero();
        assertThat(a.originalOf(99)).isZero();
    }

    @Test
    void onlyWhatBothHaveCanDiffer() {
        assertThat(Output.differences(a, b)).as("white space is no difference").containsExactly(11);
        assertThat(Output.differences(a, a)).isEmpty();
        assertThat(a.linesOf(List.of(11)).stream().toArray()).containsExactly(3, 4);
        assertThat(b.linesOf(List.of(11)).stream().toArray()).containsExactly(5);
    }

    @Test
    void aClassWithoutLineNumbersCanNotBeAligned() {
        Output none = output("0|class B {", "0|}");
        assertThat(none.hasLines()).isFalse();
        assertThat(a.hasLines()).isTrue();
        assertThat(Output.differences(a, none)).isEmpty();
        assertThat(none.beside(a, 3)).isZero();
        assertThat(a.beside(none, 1)).isZero();
    }

    @Test
    void anInstructionKnowsItsLabel() {
        Output code = output("0|   L0", "10|    LINENUMBER 10 L0", "10|    ALOAD 0", "0|   L12", "11|    LINENUMBER 11 L12", "11|    RETURN");
        assertThat(code.labelAt(3)).isEqualTo("L0");
        assertThat(code.labelAt(6)).isEqualTo("L12");
        assertThat(output("0|// class version").labelAt(1)).isEmpty();
    }
}

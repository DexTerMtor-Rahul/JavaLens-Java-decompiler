package com.javalens.core;

import com.javalens.api.decompile.LineMap;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LineRealignerTest {

    @Test
    void mappedLinesLandOnTheirOriginalNumbersAndHeadersStayWithTheirBodies() {
        String text = String.join("\n",
                "package a;",                 // 1
                "",                           // 2
                "public class A {",           // 3
                "   @Override",               // 4
                "   public void run() {",     // 5
                "      foo();",               // 6 -> original 20
                "      bar();",               // 7 -> original 21
                "   }",                       // 8
                "   void late() { x(); }",    // 9 -> original 40
                "}");                         // 10
        LineMap map = new LineMap(new int[]{0, 0, 0, 0, 0, 20, 21, 0, 40, 0});
        LineRealigner.Result r = LineRealigner.realign(text, map);
        String[] out = r.text().split("\n", -1);
        assertThat(out[20 - 1]).isEqualTo("      foo();");
        assertThat(out[21 - 1]).isEqualTo("      bar();");
        assertThat(out[40 - 1]).isEqualTo("   void late() { x(); }");
        // The annotation and signature moved down with the body, not left behind above blank lines.
        assertThat(out[19 - 1]).isEqualTo("   public void run() {");
        assertThat(out[18 - 1]).isEqualTo("   @Override");
        assertThat(r.lineMap().originalLineOf(20)).isEqualTo(20);
        assertThat(r.lineMap().outputLineOf(40)).isEqualTo(40);
        assertThat(r.padded()).isEqualTo(31); // 14 before foo(), 17 before late()
    }

    @Test
    void codeOutOfOrderStaysAndHugeGapsAreNotPadded() {
        String text = "a();\nb();\nc();";
        LineMap map = new LineMap(new int[]{10, 5, 99_999});
        LineRealigner.Result r = LineRealigner.realign(text, map);
        String[] out = r.text().split("\n", -1);
        assertThat(out[9]).isEqualTo("a();");
        assertThat(out[10]).isEqualTo("b();"); // cannot move up to 5: stays right after
        assertThat(out).hasSize(12); // 99,999 is beyond MAX_GAP: not padded
        assertThat(LineRealigner.realign("x", LineMap.EMPTY).text()).isEqualTo("x");
    }
}

package com.javalens.ui.common.text;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.PatternSyntaxException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TextFinderTest {
    private static TextFinder.Query q(String text) {
        return new TextFinder.Query(text, false, false, false);
    }

    private static TextFinder.Matches find(String text, TextFinder.Query q) {
        return TextFinder.find(text, q, () -> false);
    }

    /** The Swing UI searched from the end of the match, so the next letter left it behind. */
    @Test
    void oneMoreLetterStaysOnTheSameMatch() {
        String text = "x order y orders z order";
        TextFinder f = new TextFinder();
        f.startAt(0);
        for (String typed : new String[]{"o", "or", "ord", "orde", "order"}) {
            f.show(find(text, q(typed)), true);
            assertThat(f.start()).as(typed).isEqualTo(2);
        }
        f.show(find(text, q("orders")), true);
        assertThat(f.start()).isEqualTo(10);
        f.show(find(text, q("order")), true);
        assertThat(f.start()).as("taking the letter back returns").isEqualTo(2);
        assertThat(f.step(true)).isTrue();
        assertThat(f.start()).isEqualTo(10);
        f.show(find(text, q("orders")), true);
        assertThat(f.start()).as("after F3 it goes on from there").isEqualTo(10);
    }

    @Test
    void stepsGoRoundAndCountFromTheCaret() {
        TextFinder f = new TextFinder();
        f.startAt(5);
        f.show(find("a a a a a", q("a")), false);
        assertThat(f.summary()).isEqualTo("5 matches");
        assertThat(f.step(true)).isTrue();
        assertThat(f.summary()).isEqualTo("4 of 5");
        f.step(true);
        f.step(true);
        assertThat(f.summary()).isEqualTo("1 of 5");
        f.step(false);
        assertThat(f.summary()).isEqualTo("5 of 5");
        f.startAt(5);
        f.step(false);
        assertThat(f.start()).as("backwards from the caret").isEqualTo(4);
        f.show(find("b", q("a")), true);
        assertThat(f.step(true)).isFalse();
        assertThat(f.summary()).isEqualTo("No matches");
    }

    @Test
    void caseWordsAndExpressions() {
        String text = "Order order $order orders";
        assertThat(find(text, q("ORDER")).size()).isEqualTo(4);
        assertThat(find(text, new TextFinder.Query("order", true, false, false)).size()).isEqualTo(3);
        assertThat(find(text, new TextFinder.Query("order", true, true, false)).size()).isEqualTo(1);
        assertThat(find(text, new TextFinder.Query("o\\w+s|O.", true, false, true)).size()).isEqualTo(2);
        assertThat(find("abc", new TextFinder.Query("x*", true, false, true)).size()).isZero();
        assertThatThrownBy(() -> find("abc", new TextFinder.Query("(", true, false, true))).isInstanceOf(PatternSyntaxException.class);
    }

    @Test
    void manyMatchesAreCutAndASlowExpressionCanBeStopped() {
        TextFinder.Matches m = find("a".repeat(TextFinder.LIMIT + 1), q("a"));
        assertThat(m.size()).isEqualTo(TextFinder.LIMIT);
        assertThat(m.cut()).isTrue();
        assertThat(find("a".repeat(TextFinder.LIMIT), q("a")).cut()).isFalse();
        AtomicInteger asked = new AtomicInteger();
        assertThat(TextFinder.find("a".repeat(100), new TextFinder.Query("a+b", true, false, true), () -> asked.incrementAndGet() > 50)).isNull();
    }
}

package com.javalens.core.search;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class QueryWordsTest {

    private static List<List<String>> b(String text, boolean regex, boolean anyTerm) {
        List<String[]> r = QueryWords.branches(text, regex, false, anyTerm);
        return r == null ? null : r.stream().map(a -> Arrays.stream(a).sorted().toList()).toList();
    }

    @Test
    void keywordsPunctuationNumbersAndDecompilerNamesAreNotRequired() {
        assertThat(b("return repository.save(order);", false, false)).containsExactly(List.of("order", "repository", "save"));
        assertThat(b("new BigDecimal(\"0.95\")", false, false)).containsExactly(List.of("bigdecimal"));
        assertThat(b("int var1 = arg0 + 100L;", false, false)).isNull();
        assertThat(b("return null;", false, false)).isNull();
        assertThat(b("} catch (", false, false)).isNull();
        assertThat(b("@Override", false, false)).isNull();
    }

    @Test
    void quotedStringTextAndDottedNamesSplitIntoWords() {
        assertThat(b("\"jms/MESSAGE_GENERATE_Q\"", false, false)).containsExactly(List.of("jms", "message_generate_q"));
        assertThat(b("com.acme.Order", false, false)).containsExactly(List.of("acme", "com", "order"));
        assertThat(b("Outer$Inner", false, false)).containsExactly(List.of("outer$inner"));
    }

    @Test
    void escapesAreSkippedAndWordsInsideLongerOnesDropped() {
        assertThat(b("\"a\\nfoo\\u00e9bar\"", false, false)).containsExactly(List.of("bar", "foo"));
        assertThat(b("order orderService", false, false)).containsExactly(List.of("orderservice"));
    }

    @Test
    void lettersWithCaseFormsOutsideAsciiEndAWordUnlessMatchCase() {
        assertThat(b("Größenwert", false, false)).containsExactly(List.of("enwert", "gr"));
        assertThat(QueryWords.branches("Größenwert", false, true, false).get(0)).containsExactly("größenwert");
        // no case forms (Arabic): kept as one word either way
        assertThat(b("مرحبا", false, false)).containsExactly(List.of("مرحبا"));
    }

    @Test
    void regexLiteralsAreRequiredButOptionalPartsAreNot() {
        assertThat(b("placeOrder\\(\\w+\\)", true, false)).containsExactly(List.of("placeorder"));
        assertThat(b("colou?r", true, false)).containsExactly(List.of("colo", "r"));
        assertThat(b("ab+cd", true, false)).containsExactly(List.of("ab", "cd"));
        assertThat(b("foo(bar|baz)qux", true, false)).containsExactly(List.of("foo", "qux"));
        assertThat(b("[A-Z]+_QUEUE", true, false)).containsExactly(List.of("_queue"));
        assertThat(b("\\QOrder.save(\\E", true, false)).containsExactly(List.of("order", "save"));
        assertThat(b("x{0,3}yz", true, false)).containsExactly(List.of("yz"));
        assertThat(b("writeToJMSQ|MESSAGE_GENERATE_Q", true, false))
                .containsExactly(List.of("writetojmsq"), List.of("message_generate_q"));
        assertThat(b("return\\s+null", true, false)).isNull();
        assertThat(b(".*", true, false)).isNull();
        assertThat(b("foo|.*", true, false)).isNull();
    }

    @Test
    void anyTermGivesOneBranchPerTerm() {
        assertThat(b("placeOrder | priceOf\nOrderGateway", false, true))
                .containsExactly(List.of("placeorder"), List.of("priceof"), List.of("ordergateway"));
        assertThat(b("placeOrder | return", false, true)).isNull();
        assertThat(QueryWords.terms(" a | b\n\nc|a ")).containsExactly("a", "b", "c");
    }
}

package com.javalens.ui.common.text;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class HexTextTest {
    private static final byte[] CLASS = {(byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE, 0, 0, 0, 65, 'O', 'r', 'd', 'e', 'r', 0, 'o', 'r', 'd', 'e', 'r'};

    @Test
    void bytesAreCopiedInRowsOfSixteen() {
        assertThat(HexText.copy(CLASS, 0, 4)).isEqualTo("CA FE BA BE");
        assertThat(HexText.copy(CLASS, 0, CLASS.length)).contains("6F 72\n64 65 72").doesNotEndWith(" ");
        assertThat(HexText.copy(CLASS, 2, 2)).isEmpty();
        assertThat(HexText.rows(0)).isEqualTo(1);
        assertThat(HexText.rows(16)).isEqualTo(1);
        assertThat(HexText.rows(17)).isEqualTo(2);
        assertThat(HexText.offset(31)).isEqualTo("0000001F");
        assertThat(HexText.letter((byte) 200)).isEqualTo('.');
    }

    @Test
    void whatIsTypedIsBytesOrText() {
        assertThat(HexText.parse("CA FE ba be")).containsExactly(0xCA, 0xFE, 0xBA, 0xBE);
        assertThat(HexText.parse("0xCAFE")).containsExactly(0xCA, 0xFE);
        assertThat(HexText.parse("order")).isEqualTo("order".getBytes(StandardCharsets.UTF_8));
        assertThat(HexText.parse("\"face\"")).isEqualTo("face".getBytes(StandardCharsets.UTF_8));
        assertThat(HexText.parse("CAF")).as("half a byte is text").hasSize(3);
    }

    @Test
    void findsTextWithAndWithoutCase() {
        byte[] order = HexText.parse("order");
        assertThat(HexText.find(CLASS, order, false).starts()).containsExactly(8, 14);
        assertThat(HexText.find(CLASS, order, true).starts()).containsExactly(14);
        assertThat(HexText.find(CLASS, new byte[0], true).size()).isZero();
        TextFinder.Matches many = HexText.find(new byte[20_000], new byte[1], true);
        assertThat(many.size()).isEqualTo(TextFinder.LIMIT);
        assertThat(many.cut()).isTrue();
    }

    @Test
    void positionsAreHexOrDecimal() {
        assertThat(HexText.parseOffset("1F0", 1000)).isEqualTo(0x1F0);
        assertThat(HexText.parseOffset("0x1f0", 1000)).isEqualTo(0x1F0);
        assertThat(HexText.parseOffset("#496", 1000)).isEqualTo(496);
        assertThat(HexText.parseOffset("FFFFFFFFFF", 1000)).isEqualTo(-1);
        assertThat(HexText.parseOffset("-1", 1000)).isEqualTo(-1);
        assertThat(HexText.parseOffset("x", 1000)).isEqualTo(-1);
    }
}

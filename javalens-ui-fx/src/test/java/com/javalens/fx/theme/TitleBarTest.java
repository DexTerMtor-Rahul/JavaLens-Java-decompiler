package com.javalens.fx.theme;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TitleBarTest {
    @Test
    void windowsWantsBlueFirst() {
        assertThat(TitleBar.bgr(0x112233)).isEqualTo(0x332211);
        assertThat(TitleBar.bgr(0xFF112233)).as("without the opacity").isEqualTo(0x332211);
    }
}

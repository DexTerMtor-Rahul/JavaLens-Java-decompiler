package com.javalens.fx.components.code;

import com.javalens.fx.Fx;
import com.javalens.fx.theme.AppTheme;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class HexViewTest {
    private static HexView view() {
        HexView v = new HexView(AppTheme.codeColors(AppTheme.palette()));
        v.setData(new byte[16 * 1000]);
        return v;
    }

    /** A file often opens at a place before its view has a size. */
    @Test
    void aSelectionMadeBeforeTheViewIsShownScrollsOnlyAsFarAsItMust() {
        Fx.run(() -> {
            HexView near = view();
            near.select(20, 24);
            HexView far = view();
            far.select(16 * 500, 16 * 500 + 1);
            Fx.show(new StackPane(near), 800, 400);
            Fx.show(new StackPane(far), 800, 400);
            assertThat(near.topRow()).as("row 1 is already in sight").isZero();
            assertThat(far.topRow()).as("row 500 is in sight").isBetween(480, 500);
        });
    }

    @Test
    void theRowTheUserLeftWinsOverTheSelection() {
        Fx.run(() -> {
            HexView v = view();
            v.select(16 * 300, 16 * 300 + 1);
            v.setTopRow(295);
            Fx.show(new StackPane(v), 800, 400);
            assertThat(v.topRow()).isEqualTo(295);
        });
    }
}

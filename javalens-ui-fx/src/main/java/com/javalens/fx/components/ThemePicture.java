package com.javalens.fx.components;

import com.javalens.fx.theme.AppTheme;
import com.javalens.ui.common.theme.ColorToken;
import com.javalens.ui.common.theme.DesignTokens;
import com.javalens.ui.common.theme.ThemePalette;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;

/** What JavaLens looks like in a theme, small: a panel, some code with a selection, and a button. */
public final class ThemePicture extends Canvas {
    private static final int WIDTH = 128;
    private static final int HEIGHT = 80;
    private static final int PANEL = 34;
    private static final int LINE = 12;

    private final ThemePalette theme;
    private final GraphicsContext g = getGraphicsContext2D();

    public ThemePicture(ThemePalette theme) {
        super(WIDTH, HEIGHT);
        this.theme = theme;
        double round = 2 * DesignTokens.RADIUS_ROW;
        fill(ColorToken.BORDER_STRONG);
        g.fillRoundRect(0, 0, WIDTH, HEIGHT, round, round);
        fill(ColorToken.WINDOW_BG);
        g.fillRoundRect(1, 1, WIDTH - 2, HEIGHT - 2, round - 2, round - 2);
        fill(ColorToken.EDITOR_BG);
        g.fillRect(PANEL, 10, WIDTH - PANEL - 1, HEIGHT - 20);
        fill(ColorToken.BORDER);
        g.fillRect(PANEL - 1, 10, 1, HEIGHT - 20);
        for (int i = 0; i < 4; i++) {
            bar(i == 1 ? ColorToken.TEXT : ColorToken.TEXT_FAINT, 6 + (i > 1 ? 5 : 0), 18 + i * LINE, 16);
        }
        fill(ColorToken.SYN_SELECTION);
        g.fillRect(PANEL + 12, 14 + 2 * LINE, 52, 10);
        line(0, 0, ColorToken.SYN_KEYWORD, 16, ColorToken.SYN_TYPE, 30);
        line(1, 8, ColorToken.SYN_TYPE, 18, ColorToken.SYN_METHOD_DECL, 26, ColorToken.SYN_DEFAULT, 10);
        line(2, 16, ColorToken.SYN_DEFAULT, 22, ColorToken.SYN_STRING, 20);
        line(3, 16, ColorToken.SYN_KEYWORD, 16, ColorToken.SYN_NUMBER, 10);
        line(4, 8, ColorToken.SYN_COMMENT, 54);
        fill(ColorToken.ACCENT);
        g.fillRect(PANEL, 9, 34, 2);
    }

    private void fill(ColorToken t) {
        g.setFill(AppTheme.color(theme, t));
    }

    private void bar(ColorToken t, double x, double y, double width) {
        fill(t);
        g.fillRoundRect(x, y, width, 4, 4, 4);
    }

    /** Colours and the lengths of the words in them. */
    private void line(int row, double indent, Object... colorsAndWidths) {
        double x = PANEL + 8 + indent;
        for (int i = 0; i < colorsAndWidths.length; i += 2) {
            int width = (Integer) colorsAndWidths[i + 1];
            bar((ColorToken) colorsAndWidths[i], x, 17 + row * LINE, width);
            x += width + 4;
        }
    }
}

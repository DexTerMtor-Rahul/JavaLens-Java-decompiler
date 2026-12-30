package com.javalens.fx.components.code;

import javafx.scene.text.Font;
import javafx.scene.text.FontPosture;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;

import java.util.HashMap;
import java.util.Map;

/** A monospaced font with its measurements. One character is {@link #charWidth} wide unless it is a tab or not Latin. */
final class CodeFont {
    static final int TAB = 4;

    final Font regular;
    final Font italic;
    final double charWidth;
    final double rowHeight;
    final double baseline;
    private final Map<Character, Double> widths = new HashMap<>();

    CodeFont(String family, double size, double scale) {
        regular = Font.font(family, size);
        italic = Font.font(family, FontWeight.NORMAL, FontPosture.ITALIC, size);
        Text t = new Text("0".repeat(100));
        t.setFont(regular);
        charWidth = t.getLayoutBounds().getWidth() / 100;
        double h = t.getLayoutBounds().getHeight();
        // Whole device pixels, so every row's text sits on the same part of a pixel and stays sharp.
        rowHeight = Math.ceil((h + 2) * scale) / scale;
        baseline = Math.round(((rowHeight - h) / 2 + t.getBaselineOffset()) * scale) / scale;
    }

    /** True for characters that take exactly one column. */
    static boolean isSimple(char c) {
        return c >= ' ' && c < 0x7f || c >= 0xa1 && c < 0x250;
    }

    double width(char c) {
        if (isSimple(c)) {
            return charWidth;
        }
        return widths.computeIfAbsent(c, k -> {
            Text t = new Text(String.valueOf(k));
            t.setFont(regular);
            return t.getLayoutBounds().getWidth();
        });
    }
}

package com.javalens.fx.components;

import com.javalens.ui.common.icons.Glyph;
import com.javalens.ui.common.icons.IconPaths;
import com.javalens.ui.common.theme.DesignTokens;
import javafx.scene.AccessibleRole;
import javafx.scene.layout.Region;
import javafx.scene.shape.SVGPath;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;
import javafx.scene.transform.Scale;

/** A line icon in the tone of the active theme. */
public final class Icon extends Region {
    private final SVGPath path = new SVGPath();
    private String tone = "";

    public Icon(String name) {
        this(name, DesignTokens.ICON, Glyph.Tone.NORMAL);
    }

    public Icon(String name, Glyph.Tone tone) {
        this(name, DesignTokens.ICON, tone);
    }

    public Icon(String name, int size, Glyph.Tone tone) {
        getStyleClass().add("jl-icon");
        setAccessibleRole(AccessibleRole.IMAGE_VIEW);
        path.getStyleClass().add("shape");
        path.setManaged(false);
        path.setStrokeWidth(IconPaths.STROKE);
        path.setStrokeLineCap(StrokeLineCap.ROUND);
        path.setStrokeLineJoin(StrokeLineJoin.ROUND);
        path.getTransforms().add(new Scale(size / IconPaths.GRID, size / IconPaths.GRID, 0, 0));
        setMinSize(size, size);
        setPrefSize(size, size);
        setMaxSize(size, size);
        setMouseTransparent(true);
        getChildren().add(path);
        show(name, tone);
    }

    /** In the size of the activity bar. */
    public static Icon large(String name) {
        return new Icon(name, DesignTokens.ICON_BAR, Glyph.Tone.NORMAL);
    }

    /** Shows another icon in the same place. */
    public void show(String name, Glyph.Tone t) {
        path.setContent(IconPaths.of(name));
        getStyleClass().remove(tone);
        tone = t.id();
        getStyleClass().add(tone);
    }
}

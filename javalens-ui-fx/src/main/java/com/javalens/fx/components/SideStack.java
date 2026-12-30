package com.javalens.fx.components;

import javafx.beans.property.DoubleProperty;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.layout.StackPane;

import java.util.List;
import java.util.function.ObjIntConsumer;
import java.util.function.ToIntFunction;

/**
 * Panels one above the other, with a line to drag between them. Each keeps its share of the height
 * when the window grows, unlike the sides themselves, which keep their width.
 *
 * @param <T> what a panel stands for
 */
public final class SideStack<T> extends StackPane {
    private static final int LEAST = 80;

    private final String name;
    private final ToIntFunction<T> share;
    private final ObjIntConsumer<T> shareChanged;

    /**
     * @param share        percent of the height that a panel takes from what is left for it and those below
     * @param shareChanged called when the user moved the line below a panel
     */
    public SideStack(String name, ToIntFunction<T> share, ObjIntConsumer<T> shareChanged) {
        this.name = name;
        this.share = share;
        this.shareChanged = shareChanged;
        setMinSize(0, 0);
    }

    /** Shows these panels, the first one on top. None hides the stack. */
    public void show(List<T> ids, java.util.function.Function<T, Node> panel) {
        // Take the nodes out of the old boxes first; a node can only be in one place.
        getChildren().clear();
        setVisible(!ids.isEmpty());
        if (!ids.isEmpty()) {
            getChildren().setAll(build(ids, panel));
        }
    }

    private Node build(List<T> ids, java.util.function.Function<T, Node> panel) {
        T top = ids.get(0);
        if (ids.size() == 1) {
            return panel.apply(top);
        }
        SplitBox box = new SplitBox("the panels at the " + name, Orientation.VERTICAL, panel.apply(top),
                build(ids.subList(1, ids.size()), panel), true, LEAST, LEAST);
        DoubleProperty size = box.sizeProperty();
        boolean[] fitting = {false};
        box.heightProperty().addListener((o, was, now) -> {
            fitting[0] = true;
            size.set(now.doubleValue() * share.applyAsInt(top) / 100);
            fitting[0] = false;
        });
        size.addListener((o, was, now) -> {
            if (!fitting[0] && box.getHeight() > 0) {
                shareChanged.accept(top, (int) Math.round(100 * now.doubleValue() / box.getHeight()));
            }
        });
        return box;
    }
}

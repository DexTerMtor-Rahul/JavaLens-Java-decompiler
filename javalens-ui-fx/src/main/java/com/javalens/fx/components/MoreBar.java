package com.javalens.fx.components;

import javafx.scene.layout.HBox;

/** Below a list that was cut short: how much is missing, and more of it. */
public final class MoreBar extends HBox {
    /** @param more shows the next part, or null when that is all there will be */
    public MoreBar(long shown, long total, Runnable more) {
        this(shown, Texts.count(total), more);
    }

    /** @param total how many there are, in words when that isn't known exactly: "more than 5,000" */
    public MoreBar(long shown, String total, Runnable more) {
        getStyleClass().add("jl-more");
        getChildren().add(Texts.caption("First " + Texts.count(shown) + " of " + total + " shown"));
        if (more != null) {
            getChildren().add(Buttons.link("Show more", more));
        }
    }
}

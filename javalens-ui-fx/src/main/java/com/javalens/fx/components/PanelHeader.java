package com.javalens.fx.components;

import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

import java.util.List;
import java.util.function.Supplier;

/** Top of every panel: title, count, its actions, "more" and hide, always in this order. */
public final class PanelHeader extends HBox {
    private final Label count = new Label();

    public PanelHeader(String title, List<? extends Node> actions, List<? extends MenuItem> more, Runnable hide) {
        getStyleClass().add("jl-panel-header");
        Label t = Texts.title(title);
        t.setMinWidth(24);
        count.getStyleClass().add("jl-count");
        count.setMinWidth(Region.USE_PREF_SIZE);
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        getChildren().addAll(t, count, space);
        getChildren().addAll(actions);
        if (!more.isEmpty()) {
            getChildren().add(Buttons.iconMenu("ellipsis", title + ": more actions", more));
        }
        if (hide != null) {
            getChildren().add(Buttons.icon("hide", "Hide " + title, "Shift+Esc", hide));
        }
    }

    /**
     * @param more asked for each time the menu opens, so check marks are always right
     * @param key  shortcut that hides the panel, or null
     */
    public PanelHeader(String title, List<? extends Node> actions, Supplier<List<MenuItem>> more, String key, Runnable hide) {
        this(title, actions, List.of(), null);
        getChildren().addAll(Buttons.iconMenu("ellipsis", title + ": more actions", more), Buttons.icon("hide", "Hide " + title, key, hide));
    }

    /** For example "62 matches in 46 files"; null for none. */
    public void setCount(String text) {
        count.setText(text == null ? "" : text);
    }
}

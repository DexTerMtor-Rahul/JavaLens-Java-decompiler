package com.javalens.fx.components;

import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;

/** Small facts in a rounded frame: a scope, a status, a key. */
public final class Chips {
    private Chips() {
    }

    public static Label chip(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("jl-chip");
        l.setMinWidth(Region.USE_PREF_SIZE);
        return l;
    }

    public static Label chip(String text, Tone tone) {
        return tone.on(chip(text));
    }

    /** A shortcut as key caps: {@code Ctrl+Shift+F}, {@code Shift Shift}. */
    public static HBox keys(String shortcut) {
        HBox box = new HBox();
        box.getStyleClass().add("jl-keys");
        for (String key : shortcut.split("(?<=.)[+ ]")) {
            Label l = new Label(key);
            l.getStyleClass().add("jl-keycap");
            l.setMinWidth(Region.USE_PREF_SIZE);
            box.getChildren().add(l);
        }
        box.setAccessibleText(shortcut);
        return box;
    }
}

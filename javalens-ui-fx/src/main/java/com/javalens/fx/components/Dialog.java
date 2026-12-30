package com.javalens.fx.components;

import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

/**
 * A question that needs an answer before anything else. Shown by {@link Overlay}. Esc answers with
 * the cancel button; Enter with the main one, except when that would destroy something.
 */
public final class Dialog extends VBox {
    private final HBox buttons = new HBox();
    private Runnable close = () -> { };
    private Runnable cancel = () -> close.run();
    private Runnable enter = () -> { };
    private Node start;
    private Button main;

    /** @param body text or controls between the title and the buttons */
    public Dialog(String title, Node body) {
        getStyleClass().addAll("jl-popup", "jl-dialog");
        setAccessibleText(title);
        buttons.getStyleClass().add("jl-dialog-buttons");
        getChildren().addAll(Texts.wrapped(Texts.dialog(title)), body, buttons);
        setMaxHeight(USE_PREF_SIZE);
    }

    /** Room for a report with long lines. */
    public Dialog wide() {
        getStyleClass().add("jl-dialog-wide");
        return this;
    }

    /** The way out that changes nothing. */
    public Dialog cancel(String text) {
        Button b = Buttons.normal(text, () -> close.run());
        cancel = b::fire;
        buttons.getChildren().add(b);
        if (start == null) {
            start = b;
        }
        return this;
    }

    public Dialog primary(String text, Runnable action) {
        Button b = Buttons.primary(text, () -> {
            close.run();
            action.run();
        });
        enter = b::fire;
        main = b;
        start = b;
        buttons.getChildren().add(b);
        return this;
    }

    /** Has the keyboard when the dialog opens, instead of a button. */
    public Dialog startAt(Node n) {
        start = n;
        return this;
    }

    /** Why the main button can't be used yet, or null when it can. */
    public void setBlocked(String reason) {
        Availability.set(main, reason);
    }

    /** The action can't be undone: it needs a click, and the focus starts on cancel. */
    public Dialog danger(String text, Runnable action) {
        buttons.getChildren().add(Buttons.danger(text, () -> {
            close.run();
            action.run();
        }));
        return this;
    }

    /** For a row in it that leads elsewhere. */
    public void close() {
        close.run();
    }

    void opened(Runnable closer) {
        close = closer;
        if (start != null) {
            start.requestFocus();
        }
    }

    void escape() {
        cancel.run();
    }

    void enter() {
        enter.run();
    }
}

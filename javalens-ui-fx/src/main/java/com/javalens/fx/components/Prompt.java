package com.javalens.fx.components;

import com.javalens.ui.common.theme.DesignTokens;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;

import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Asks for one short text over the window, such as a line number, and answers while it is typed.
 * Enter takes it, Esc or a click elsewhere gives up.
 */
public final class Prompt extends VBox {
    private static final int WIDTH = 360;

    /**
     * What to say about the text so far.
     *
     * @param fits false when Enter must not take it
     */
    public record Reply(String text, boolean fits) {
    }

    private final TextField field;
    private final Label help = Texts.caption("");
    private final Function<String, Reply> typed;
    private final Runnable cancel;
    private Popup popup;
    private boolean taken;

    /**
     * @param typed  called for every change, also to show a preview behind the box
     * @param done   takes the text; only called when the last reply said it fits
     * @param cancel undoes the preview
     */
    public Prompt(String name, String start, Function<String, Reply> typed, Consumer<String> done, Runnable cancel) {
        this.typed = typed;
        this.cancel = cancel;
        getStyleClass().addAll("jl-popup", "jl-prompt");
        field = Fields.text(name, null);
        field.setText(start);
        getChildren().addAll(Texts.strong(name), field, help);
        setPrefWidth(WIDTH);
        reply(start);
        field.textProperty().addListener((o, was, now) -> reply(now));
        field.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ENTER) {
                if (reply(field.getText()).fits()) {
                    taken = true;
                    popup.hide();
                    done.accept(field.getText());
                }
                e.consume();
            } else if (e.getCode() == KeyCode.ESCAPE) {
                popup.hide();
                e.consume();
            }
        });
    }

    private Reply reply(String text) {
        Reply r = typed.apply(text);
        help.setText(r.text());
        Fields.invalid(field, r.fits() || text.isBlank() ? null : r.text());
        return r;
    }

    /** Shows it in the upper middle of a part of the window. */
    public void show(Node over) {
        var b = over.localToScreen(over.getBoundsInLocal());
        popup = Popups.at(this, over, b.getMinX() + (b.getWidth() - WIDTH) / 2, b.getMinY() + DesignTokens.SPACE_6);
        popup.setOnHidden(e -> {
            if (!taken) {
                cancel.run();
            }
        });
        field.requestFocus();
        field.selectAll();
    }
}

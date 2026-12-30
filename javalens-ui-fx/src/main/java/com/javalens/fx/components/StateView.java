package com.javalens.fx.components;

import com.javalens.ui.common.icons.Glyph;
import com.javalens.ui.common.theme.DesignTokens;
import javafx.animation.PauseTransition;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.List;

/**
 * A panel's content, or why there is none. Panels are never blank: they show what to do when they
 * are empty, what is loading when that takes longer than a moment, and what failed with a way to
 * try again.
 */
public final class StateView extends StackPane {
    private final Node content;
    private boolean failed;
    private final PauseTransition wait = new PauseTransition(Duration.millis(DesignTokens.LOADING_DELAY_MS));

    public StateView(Node content) {
        this.content = content;
        getChildren().add(content);
        setMinSize(0, 0);
    }

    public void showContent() {
        show(content);
    }

    /** Nothing here yet: one sentence and, if there is one, the action that changes it. */
    public void showEmpty(String icon, String text, String actionLabel, Runnable action) {
        show(empty(icon, text, actionLabel, action));
    }

    /** The same with several ways on; made with {@link Buttons#normal}. */
    public void showEmpty(String icon, String text, List<? extends Node> actions) {
        VBox box = (VBox) empty(icon, text, null, null);
        if (!actions.isEmpty()) {
            HBox row = new HBox(DesignTokens.SPACE_2);
            row.setAlignment(Pos.CENTER);
            row.getChildren().addAll(actions);
            box.getChildren().add(row);
        }
        show(box);
    }

    /** Something failed: the reason in plain words and a way to try again. */
    public void showError(String text, Runnable retry) {
        show(error(text, retry));
    }

    /**
     * The same with other ways on, for example another view of the file.
     *
     * @param details one line for each cause, or none
     * @param others  made with {@link Buttons#normal}
     */
    public void showError(String text, List<String> details, Runnable retry, List<? extends Node> others) {
        VBox box = (VBox) error(text, retry);
        details.forEach(d -> box.getChildren().add(box.getChildren().size() - 1, Texts.caption(d)));
        if (!others.isEmpty()) {
            HBox row = new HBox(DesignTokens.SPACE_2);
            row.setAlignment(Pos.CENTER);
            Node again = box.getChildren().remove(box.getChildren().size() - 1);
            row.getChildren().add(again);
            row.getChildren().addAll(others);
            box.getChildren().add(row);
        }
        show(box);
    }

    /** Appears only when the wait is long enough to notice; until then the old content stays. */
    public void showLoading(String text, Runnable stop) {
        wait.stop();
        wait.setOnFinished(e -> show(loading(text, stop)));
        wait.playFromStart();
    }

    /** The content could not be read. */
    public boolean isFailed() {
        return failed;
    }

    private void show(Node state) {
        wait.stop();
        failed = state.getStyleClass().contains(Tone.DANGER.style());
        if (getChildren().equals(List.of(state))) {
            return;
        }
        boolean focused = hasKeyboard(this);
        getChildren().setAll(state);
        setAccessibleText(state == content ? null : state.getAccessibleText());
        if (focused) {
            // JavaFX would give the keyboard to some other control of the window.
            Node button = state == content ? null : state.lookup(".button");
            if (button != null) {
                button.requestFocus();
            } else {
                requestFocus();
            }
        }
    }

    /**
     * The keyboard is in a control, or will be when the user comes back to the window. JavaFX calls
     * nothing focused while another program is in front, and a long wait is when people go there.
     */
    public static boolean hasKeyboard(Node in) {
        Node at = in.getScene() == null ? null : in.getScene().getFocusOwner();
        while (at != null && at != in) {
            at = at.getParent();
        }
        return at != null;
    }

    /** Goes to the content, or waits here for it. */
    @Override
    public void requestFocus() {
        if (content.getParent() == this) {
            content.requestFocus();
        } else {
            super.requestFocus();
        }
    }

    // ------------------------------------------------------------------ the looks

    public static Node empty(String icon, String text, String actionLabel, Runnable action) {
        VBox box = box(new Icon(icon, DesignTokens.ICON_CARD, Glyph.Tone.MUTED), text);
        if (actionLabel != null) {
            box.getChildren().add(Buttons.normal(actionLabel, action));
        }
        return box;
    }

    public static Node error(String text, Runnable retry) {
        VBox box = Tone.DANGER.on(box(Tone.DANGER.icon(DesignTokens.ICON_CARD), text));
        if (retry != null) {
            box.getChildren().add(Buttons.normal("Try again", "refresh", retry));
        }
        return box;
    }

    public static Node loading(String text, Runnable stop) {
        ProgressBar bar = new ProgressBar(ProgressBar.INDETERMINATE_PROGRESS);
        bar.setPrefWidth(160);
        bar.setAccessibleText(text);
        VBox box = box(bar, text);
        if (stop != null) {
            box.getChildren().add(Buttons.normal("Stop", stop));
        }
        return box;
    }

    private static VBox box(Node top, String text) {
        VBox box = new VBox(top, new Label(text));
        box.getStyleClass().add("jl-state");
        box.setAccessibleText(text); // it can have the keyboard while there is nothing else
        return box;
    }
}

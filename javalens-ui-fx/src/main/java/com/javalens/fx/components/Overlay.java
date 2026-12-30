package com.javalens.fx.components;

import com.javalens.ui.common.theme.DesignTokens;
import javafx.animation.FadeTransition;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ListView;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.function.Consumer;

/** The root of a window: its content, with dialogs and short messages on top. */
public final class Overlay extends StackPane {
    private static final int MOST_TOASTS = 3;

    private final VBox toasts = new VBox();
    private final StackPane scrim = new StackPane();
    private Dialog dialog;
    private Node focusBefore;

    public Overlay(Node content) {
        toasts.getStyleClass().add("jl-toasts");
        toasts.setPickOnBounds(false);
        scrim.getStyleClass().add("jl-scrim");
        scrim.setVisible(false);
        getChildren().addAll(content, scrim, toasts);
        addEventFilter(KeyEvent.KEY_PRESSED, this::keys);
        sceneProperty().addListener((o, was, now) -> {
            if (now != null) {
                now.focusOwnerProperty().addListener((x, a, b) -> keepFocus(b));
            }
        });
    }

    // ------------------------------------------------------------------ dialogs

    public void show(Dialog d) {
        if (dialog == null) {
            focusBefore = getScene() == null ? null : getScene().getFocusOwner();
        }
        dialog = d;
        scrim.getChildren().setAll(d);
        scrim.setVisible(true);
        fade(scrim, 0, 1, null);
        d.opened(this::closeDialog);
    }

    /** True while a dialog waits for an answer; nothing else may happen then. */
    public boolean isAsking() {
        return dialog != null;
    }

    private void closeDialog() {
        dialog = null;
        scrim.setVisible(false);
        scrim.getChildren().clear();
        if (focusBefore != null) {
            focusBefore.requestFocus();
            focusBefore = null;
        }
    }

    private void keys(KeyEvent e) {
        if (dialog == null) {
            return;
        }
        if (e.getCode() == KeyCode.ESCAPE) {
            dialog.escape();
            e.consume();
        } else if (e.getCode() == KeyCode.ENTER && !(e.getTarget() instanceof Button) && !(e.getTarget() instanceof TextArea)
                && !(e.getTarget() instanceof ListView)) {
            dialog.enter();
            e.consume();
        }
    }

    /** Tab stays inside an open dialog. */
    private void keepFocus(Node now) {
        if (dialog == null || now == null || isInside(now, dialog)) {
            return;
        }
        Dialog d = dialog;
        Platform.runLater(() -> {
            if (dialog == d) {
                d.lookupAll("*").stream().filter(n -> n.isFocusTraversable() && n.isVisible()).findFirst().ifPresent(Node::requestFocus);
            }
        });
    }

    private static boolean isInside(Node n, Node box) {
        for (Node p = n; p != null; p = p.getParent()) {
            if (p == box) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ toasts

    public void toast(Tone tone, String text) {
        toast(tone, text, null, null);
    }

    /** A short message at the bottom right. It leaves by itself, but not while the pointer is on it. */
    public void toast(Tone tone, String text, String actionLabel, Runnable action) {
        HBox box = toastNode(tone, text, actionLabel, action, this::hideToast);
        if (toasts.getChildren().size() == MOST_TOASTS) {
            toasts.getChildren().remove(0);
        }
        toasts.getChildren().add(box);
        fade(box, 0, 1, null);
        PauseTransition stay = new PauseTransition(Duration.millis(DesignTokens.TOAST_MS));
        stay.setOnFinished(e -> hideToast(box));
        box.hoverProperty().addListener((o, was, now) -> {
            if (now) {
                stay.stop();
            } else {
                stay.playFromStart();
            }
        });
        stay.play();
    }

    /** The toast itself, also for the gallery. */
    public static HBox toastNode(Tone tone, String text, String actionLabel, Runnable action, Consumer<Node> hide) {
        Label l = Texts.wrapped(new Label(text));
        l.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(l, Priority.ALWAYS);
        HBox box = new HBox(tone.icon(), l);
        box.getStyleClass().addAll("jl-popup", "jl-toast");
        box.setAccessibleText(text);
        if (actionLabel != null) {
            Button b = Buttons.link(actionLabel, () -> {
                hide.accept(box);
                action.run();
            });
            b.setMinWidth(USE_PREF_SIZE);
            box.getChildren().add(b);
        }
        Button close = Buttons.icon("close", "Dismiss", () -> hide.accept(box));
        close.setFocusTraversable(false);
        box.getChildren().add(close);
        return box;
    }

    private void hideToast(Node box) {
        fade(box, box.getOpacity(), 0, () -> toasts.getChildren().remove(box));
    }

    private static void fade(Node n, double from, double to, Runnable then) {
        n.setOpacity(from);
        FadeTransition f = new FadeTransition(Duration.millis(DesignTokens.FADE_MS), n);
        f.setToValue(to);
        if (then != null) {
            f.setOnFinished(e -> then.run());
        }
        f.play();
    }
}

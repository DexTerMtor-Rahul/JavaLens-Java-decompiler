package com.javalens.fx.components;

import com.javalens.ui.common.theme.DesignTokens;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

import java.util.List;

/** A message about what is shown below it, with the actions that answer it. Those without room are in a menu; the first ones stay longest. */
public final class InfoBar extends HBox {
    /** The text gets this much before the second action gets a place, and at least the smaller part before the first does. */
    private static final int TEXT = 320;
    private static final int LEAST = 200;

    private final Label text;
    private final List<Button> actions;
    private final List<MenuItem> items;
    private final MenuButton menu;

    /**
     * @param actions made with {@link Buttons#link}
     * @param close   hides the bar, or null when it must stay
     */
    public InfoBar(Tone tone, String text, List<Button> actions, Runnable close) {
        getStyleClass().add("jl-info-bar");
        tone.on(this);
        this.actions = List.copyOf(actions);
        Label l = new Label(text);
        this.text = l;
        l.setMinWidth(80);
        l.setMaxWidth(Double.MAX_VALUE);
        Tips.set(l, text);
        HBox.setHgrow(l, Priority.ALWAYS);
        getChildren().addAll(tone.icon(), l);
        for (Button b : actions) {
            b.setMinWidth(USE_PREF_SIZE);
            getChildren().add(b);
        }
        items = actions.stream().map(b -> Menus.item(null, b.getText(), null, b::fire)).toList();
        menu = Buttons.iconMenu("ellipsis", "More actions", items);
        getChildren().add(menu);
        show(menu, false);
        if (close != null) {
            getChildren().add(Buttons.icon("close", "Dismiss", close));
        }
        widthProperty().addListener(o -> fit());
    }

    private void fit() {
        double wanted = text.prefWidth(-1);
        double room = getWidth() - 4 * DesignTokens.ROW; // icon, close button and what is between them
        double links = actions.stream().mapToDouble(this::width).sum();
        int shown = actions.size();
        if (links > room - Math.min(TEXT, wanted)) {
            room -= DesignTokens.ROW + getSpacing(); // the menu
            while (shown > 0 && links > room - Math.min(shown == 1 ? LEAST : TEXT, wanted)) {
                links -= width(actions.get(--shown));
            }
        }
        for (int i = 0; i < actions.size(); i++) {
            show(actions.get(i), i < shown);
        }
        if (shown < actions.size()) {
            menu.getItems().setAll(items.subList(shown, items.size()));
        }
        show(menu, shown < actions.size());
    }

    private double width(Button b) {
        return b.prefWidth(-1) + getSpacing();
    }

    private static void show(Node n, boolean on) {
        n.setVisible(on);
        n.setManaged(on);
    }
}

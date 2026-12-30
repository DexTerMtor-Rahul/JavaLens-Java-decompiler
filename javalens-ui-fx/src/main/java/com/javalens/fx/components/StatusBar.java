package com.javalens.fx.components;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

import java.util.List;
import java.util.function.Supplier;

/** The bottom line: messages and tasks at the left, facts at the right. */
public final class StatusBar extends HBox {
    private final HBox left = new HBox();
    private final HBox right = new HBox();

    public StatusBar() {
        getStyleClass().add("jl-status-bar");
        left.setAlignment(Pos.CENTER_LEFT);
        right.setAlignment(Pos.CENTER_RIGHT);
        left.setMinWidth(0);
        HBox.setHgrow(left, Priority.ALWAYS);
        getChildren().addAll(left, right);
    }

    /** The message at the left end. */
    public static Label message(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("jl-status");
        return l;
    }

    public void addLeft(Node n) {
        left.getChildren().add(n);
    }

    public void addRight(Segment s) {
        right.getChildren().add(s);
    }

    /** One fact with its own divider, so none is left behind when it hides. */
    public static final class Segment extends HBox {
        private final Labeled content;

        private Segment(Labeled content) {
            this.content = content;
            setAlignment(Pos.CENTER_LEFT);
            Region divider = new Region();
            divider.getStyleClass().add("jl-status-divider");
            getChildren().addAll(divider, content);
            setMinWidth(USE_PREF_SIZE);
        }

        public static Segment text(String text, String tip) {
            Label l = message(text);
            Tips.set(l, tip);
            return new Segment(l);
        }

        /** Clicking it does something, which {@code tip} says. */
        public static Segment action(String text, String tip, Runnable action) {
            Button b = Buttons.quiet(text, null, action);
            Tips.set(b, tip);
            return new Segment(b);
        }

        public static Segment menu(String text, String name, List<? extends MenuItem> items) {
            MenuButton b = Buttons.dropDown(text, null, name, items);
            b.getStyleClass().add("flat");
            return new Segment(b);
        }

        /** The same for a menu that is different each time it opens. */
        public static Segment menu(String text, String name, Supplier<? extends List<? extends MenuItem>> items) {
            MenuButton b = Buttons.dropDown(text, null, name, items.get());
            b.setOnShowing(e -> b.getItems().setAll(items.get()));
            b.getStyleClass().add("flat");
            return new Segment(b);
        }

        public void setText(String text, String tip) {
            setText(text);
            Tips.set(content, tip);
        }

        /** Changes the text; an empty one hides the segment. */
        public void setText(String text) {
            boolean show = text != null && !text.isEmpty();
            setVisible(show);
            setManaged(show);
            if (show) {
                content.setText(text);
            }
        }
    }
}

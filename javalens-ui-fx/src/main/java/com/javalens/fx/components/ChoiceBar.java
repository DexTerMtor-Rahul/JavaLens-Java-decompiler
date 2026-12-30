package com.javalens.fx.components;

import com.javalens.ui.common.icons.Glyph;
import com.javalens.ui.common.theme.DesignTokens;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Exactly one of a few choices, all visible. Three looks: {@link #segments} for views of the same
 * thing (Source, Bytecode, Hex), {@link #kinds} for kinds of results with their counts,
 * {@link #pictures} for what has to be seen. Tab reaches
 * the bar once; the arrow keys move inside it.
 */
public final class ChoiceBar<T> extends StackPane {
    private final Map<T, ToggleButton> buttons = new LinkedHashMap<>();
    private final Map<T, Label> counts = new LinkedHashMap<>();
    private final ObjectProperty<T> value = new SimpleObjectProperty<>();
    private final Pane bar;
    private final String name;

    private ChoiceBar(String name, Pane bar) {
        this.name = name;
        this.bar = bar;
        setAccessibleRole(AccessibleRole.TOOL_BAR);
        setAccessibleText(name);
        setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        getChildren().add(bar);
        value.addListener((o, was, now) -> show(now));
        addEventFilter(KeyEvent.KEY_PRESSED, this::arrows);
    }

    /** Connected segments in one frame. */
    public static <T> ChoiceBar<T> segments(String name) {
        HBox box = new HBox();
        box.getStyleClass().add("jl-segments");
        box.setMaxWidth(USE_PREF_SIZE);
        return new ChoiceBar<>(name, box);
    }

    /** Pills that wrap when there is no room for one row. */
    public static <T> ChoiceBar<T> kinds(String name) {
        FlowPane box = new FlowPane();
        box.getStyleClass().add("jl-kinds");
        ChoiceBar<T> bar = new ChoiceBar<>(name, box);
        HBox.setHgrow(bar, Priority.ALWAYS); // a FlowPane asks for 400 pixels, whatever is in it
        return bar;
    }

    /** A picture over each name, for example of a theme. */
    public static <T> ChoiceBar<T> pictures(String name) {
        FlowPane box = new FlowPane();
        box.getStyleClass().add("jl-pictures");
        return new ChoiceBar<>(name, box);
    }

    public ChoiceBar<T> add(T choice, Node picture, String text) {
        add(choice, text, null, null);
        ToggleButton b = buttons.get(choice);
        VBox both = new VBox(DesignTokens.SPACE_2, picture, b.getGraphic());
        both.setAlignment(javafx.geometry.Pos.CENTER);
        b.setGraphic(both);
        return this;
    }

    public ChoiceBar<T> add(T choice, String text) {
        return add(choice, text, null, null);
    }

    public ChoiceBar<T> add(T choice, String text, Glyph glyph, String shortcut) {
        ToggleButton b = new ToggleButton(text);
        b.setMnemonicParsing(false);
        b.getStyleClass().add("flat");
        b.setAccessibleRole(AccessibleRole.RADIO_BUTTON);
        Label count = new Label();
        count.getStyleClass().add("jl-count");
        count.setVisible(false);
        count.setManaged(false);
        HBox graphic = new HBox(DesignTokens.SPACE_2);
        graphic.setAlignment(javafx.geometry.Pos.CENTER);
        if (glyph != null) {
            graphic.getChildren().add(new GlyphView(glyph));
        }
        Label label = new Label(text);
        label.textFillProperty().bind(b.textFillProperty());
        graphic.getChildren().addAll(label, count);
        b.setGraphic(graphic);
        b.setContentDisplay(javafx.scene.control.ContentDisplay.GRAPHIC_ONLY);
        if (shortcut != null) {
            Tips.set(b, text, shortcut);
        }
        b.setOnAction(e -> {
            value.set(choice);
            b.setSelected(true); // clicking the chosen one again must not switch it off
        });
        buttons.put(choice, b);
        counts.put(choice, count);
        bar.getChildren().add(b);
        if (value.get() == null) {
            value.set(choice);
        }
        show(value.get());
        return this;
    }

    /** Number of results of a kind; -1 when it is not known. */
    public void setCount(T choice, long n) {
        Label l = counts.get(choice);
        l.setText(n < 0 ? "" : Texts.count(n));
        l.setVisible(n >= 0);
        l.setManaged(n >= 0);
        buttons.get(choice).setAccessibleText(n < 0 ? null : buttons.get(choice).getText() + ", " + Texts.count(n));
    }

    public ObjectProperty<T> valueProperty() {
        return value;
    }

    public T getValue() {
        return value.get();
    }

    public void setValue(T v) {
        if (!buttons.containsKey(v)) {
            throw new IllegalArgumentException(name + " has no choice " + v);
        }
        value.set(v);
    }

    /** The button of a choice, to make it unavailable with {@link Availability}. */
    public ToggleButton button(T choice) {
        return buttons.get(choice);
    }

    private void show(T chosen) {
        buttons.forEach((c, b) -> {
            b.setSelected(c.equals(chosen));
            b.setFocusTraversable(c.equals(chosen));
        });
    }

    private void arrows(KeyEvent e) {
        int step = switch (e.getCode()) {
            case RIGHT, DOWN -> 1;
            case LEFT, UP -> -1;
            default -> 0;
        };
        boolean ends = e.getCode() == KeyCode.HOME || e.getCode() == KeyCode.END;
        if (step == 0 && !ends) {
            return;
        }
        List<T> can = new ArrayList<>();
        buttons.forEach((c, b) -> {
            if (Availability.isAvailable(b)) {
                can.add(c);
            }
        });
        int at = can.indexOf(value.get());
        int next = ends ? e.getCode() == KeyCode.HOME ? 0 : can.size() - 1 : at + step;
        if (next >= 0 && next < can.size()) {
            value.set(can.get(next));
            Node b = buttons.get(can.get(next));
            b.requestFocus();
        }
        e.consume();
    }
}

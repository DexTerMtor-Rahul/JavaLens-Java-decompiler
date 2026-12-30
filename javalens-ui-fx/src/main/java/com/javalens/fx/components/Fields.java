package com.javalens.fx.components;

import atlantafx.base.controls.ToggleSwitch;
import com.javalens.ui.common.theme.DesignTokens;
import javafx.css.PseudoClass;
import javafx.event.ActionEvent;
import javafx.geometry.HorizontalDirection;
import javafx.geometry.Pos;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ListCell;
import javafx.scene.control.Spinner;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.HBox;
import javafx.util.StringConverter;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/** Controls that hold a value. Every one has a name for screen readers. */
public final class Fields {
    private static final PseudoClass INVALID = PseudoClass.getPseudoClass("invalid");

    private Fields() {
    }

    public static TextField text(String name, String prompt) {
        TextField f = new TextField();
        f.setPromptText(prompt);
        f.setAccessibleText(name);
        return f;
    }

    /**
     * A text that counts when it is complete: on Enter or when the field is left.
     *
     * @param refuse what is wrong with a text, or null. A wrong text is marked and not taken.
     */
    public static <F extends TextInputControl> F complete(F f, Function<String, String> refuse, Consumer<String> done) {
        String[] last = {f.getText()};
        Runnable take = () -> {
            String now = f.getText();
            String wrong = refuse.apply(now);
            invalid(f, wrong);
            if (wrong == null && !now.equals(last[0])) {
                last[0] = now;
                done.accept(now);
            }
        };
        f.focusedProperty().addListener((o, was, now) -> {
            if (was) {
                take.run();
            } else {
                last[0] = f.getText();
            }
        });
        if (f instanceof TextField t) {
            t.setOnAction(e -> take.run());
        }
        return f;
    }

    /** Some lines to type into. */
    public static TextArea area(String name, String text, int rows) {
        TextArea a = new TextArea(text);
        a.setWrapText(true);
        a.setPrefRowCount(rows);
        a.setAccessibleText(name);
        a.getStyleClass().add("jl-code");
        return a;
    }

    /** Red outline and the reason in the tooltip; null when the text is fine again. */
    public static void invalid(TextInputControl f, String reason) {
        f.pseudoClassStateChanged(INVALID, reason != null);
        f.setAccessibleHelp(reason);
        Tips.set(f, reason);
    }

    /** Text to read and copy, such as a stack trace or a report, in the code font. */
    public static TextArea report(String name, String text) {
        TextArea a = new TextArea(text);
        a.setEditable(false);
        a.setAccessibleText(name);
        a.getStyleClass().add("jl-code");
        a.setPrefColumnCount(80);
        a.setPrefRowCount(Math.max(4, Math.min(24, (int) text.lines().count())));
        return a;
    }

    /** An on/off setting that takes effect at once. */
    public static ToggleSwitch onOff(String name, boolean on, Consumer<Boolean> changed) {
        ToggleSwitch s = new ToggleSwitch();
        s.setLabelPosition(HorizontalDirection.RIGHT);
        s.setSelected(on);
        s.setAccessibleText(name);
        s.selectedProperty().addListener((o, was, now) -> changed.accept(now));
        return s;
    }

    /** An option beside others, for example in the search station. */
    public static CheckBox check(String text, boolean on, Consumer<Boolean> changed) {
        CheckBox c = new CheckBox(text);
        c.setMnemonicParsing(false);
        c.setSelected(on);
        c.selectedProperty().addListener((o, was, now) -> changed.accept(now));
        return c;
    }

    /** One of a few values. {@code label} gives the words people see; ids are never shown. */
    public static <T> ComboBox<T> choice(String name, List<T> values, T selected, Function<T, String> label, Consumer<T> changed) {
        ComboBox<T> c = new ComboBox<>();
        c.getItems().setAll(values);
        c.setValue(selected);
        c.setAccessibleText(name);
        c.setCellFactory(v -> labelled(label));
        c.setButtonCell(labelled(label));
        c.valueProperty().addListener((o, was, now) -> changed.accept(now));
        return c;
    }

    private static <T> ListCell<T> labelled(Function<T, String> label) {
        return new ListCell<>() {
            @Override
            protected void updateItem(T item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : label.apply(item));
            }
        };
    }

    /** A whole number with its unit beside it. The arrow keys and the wheel change it too. */
    public static Number number(String name, int min, int max, int value, int step, String unit, Consumer<Integer> changed) {
        Spinner<Integer> s = new Spinner<>(min, max, value, step);
        s.setEditable(true);
        s.setPrefWidth(96);
        s.setAccessibleText(unit == null ? name : name + ", in " + unit);
        s.getEditor().setAccessibleText(s.getAccessibleText());
        s.getValueFactory().setConverter(limited(s, min, max));
        s.valueProperty().addListener((o, was, now) -> changed.accept(now));
        // The spinner takes the typed number on Enter and when the field is left. If it wasn't a
        // number, nothing changed, and the last good one is shown again.
        s.getEditor().addEventHandler(ActionEvent.ACTION, e -> {
            s.commitValue();
            s.getEditor().setText(String.valueOf(s.getValue()));
        });
        s.getEditor().focusedProperty().addListener((o, was, now) -> {
            if (!now) {
                s.getEditor().setText(String.valueOf(s.getValue()));
            }
        });
        s.addEventFilter(ScrollEvent.SCROLL, e -> {
            if (s.isFocused() || s.getEditor().isFocused()) {
                s.increment(e.getDeltaY() > 0 ? 1 : -1);
                e.consume();
            }
        });
        return new Number(s, unit);
    }

    /** See {@link #number}. */
    public static final class Number extends HBox {
        private final Spinner<Integer> spinner;

        private Number(Spinner<Integer> s, String unit) {
            super(DesignTokens.SPACE_2, s);
            spinner = s;
            if (unit != null) {
                getChildren().add(Texts.muted(unit));
            }
            setAlignment(Pos.CENTER_LEFT);
        }

        public void setValue(int v) {
            spinner.getValueFactory().setValue(v);
        }
    }

    /** JavaFX's own converter throws on a text that is no number and lets one through that is too large. */
    private static StringConverter<Integer> limited(Spinner<Integer> s, int min, int max) {
        return new StringConverter<>() {
            @Override
            public String toString(Integer v) {
                return v == null ? "" : v.toString();
            }

            @Override
            public Integer fromString(String text) {
                try {
                    return Math.max(min, Math.min(max, Integer.parseInt(text.strip())));
                } catch (NumberFormatException e) {
                    return s.getValue();
                }
            }
        };
    }
}

package com.javalens.fx.components;

import atlantafx.base.controls.CustomTextField;
import javafx.beans.property.BooleanProperty;
import javafx.scene.control.Button;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;

import java.util.EnumMap;
import java.util.Map;

/**
 * The one search and filter box: an icon at the left; the clear button and the ways to match at the
 * right. Esc clears it first and only then reaches the panel around it.
 */
public final class SearchField extends CustomTextField {
    /** Ways to match the text, each a small switch inside the field. */
    public enum Match {
        CASE("case-sensitive", "Match case", "Alt+C"),
        WORD("whole-word", "Whole words", "Alt+W"),
        REGEX("regex", "Regular expression", "Alt+R"),
        ANY_WORD("list", "Any of these words", "Alt+A");

        private final String icon;
        private final String label;
        private final String shortcut;

        Match(String icon, String label, String shortcut) {
            this.icon = icon;
            this.label = label;
            this.shortcut = shortcut;
        }

        private KeyCode key() {
            return KeyCode.getKeyCode(shortcut.substring(shortcut.length() - 1));
        }
    }

    private final Map<Match, ToggleButton> switches = new EnumMap<>(Match.class);

    public SearchField(String name, String prompt, Match... ways) {
        this("search", name, prompt, ways);
    }

    private SearchField(String icon, String name, String prompt, Match... ways) {
        setPromptText(prompt);
        setAccessibleText(name);
        setLeft(new Icon(icon, com.javalens.ui.common.icons.Glyph.Tone.MUTED));
        HBox tools = new HBox();
        tools.getStyleClass().add("jl-field-tools");
        Button clear = Buttons.mark("close", "Clear", () -> {
            clear();
            requestFocus();
        });
        clear.visibleProperty().bind(textProperty().isNotEmpty());
        clear.managedProperty().bind(clear.visibleProperty());
        tools.getChildren().add(clear);
        for (Match m : ways) {
            ToggleButton b = Buttons.toggle(m.icon, m.label, m.shortcut);
            b.setFocusTraversable(false); // reached with its key; Tab goes on to the results
            switches.put(m, b);
            tools.getChildren().add(b);
        }
        setRight(tools);
        addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ESCAPE && !getText().isEmpty()) {
                clear();
                e.consume();
            } else if (e.isAltDown() && !e.isControlDown()) {
                switches.forEach((m, b) -> {
                    if (m.key() == e.getCode()) {
                        if (Availability.isAvailable(b)) {
                            b.setSelected(!b.isSelected());
                        }
                        e.consume();
                    }
                });
            }
        });
    }

    /** A box that narrows the list below it. */
    public static SearchField filter(String name, String prompt) {
        return new SearchField("filter", name, prompt);
    }

    public BooleanProperty matching(Match m) {
        ToggleButton b = switches.get(m);
        if (b == null) {
            throw new IllegalArgumentException("This field has no switch for " + m);
        }
        return b.selectedProperty();
    }

    /** Dims a switch that makes no difference now and says why; null makes it available again. */
    public void setUnavailable(Match m, String reason) {
        Availability.set(switches.get(m), reason);
    }

    /** Red outline with the reason, for example for a regular expression that doesn't parse. */
    public void setInvalid(String reason) {
        Fields.invalid(this, reason);
    }
}

package com.javalens.fx.components;

import com.javalens.ui.common.theme.DesignTokens;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.TextInputControl;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/** Settings and options: label and help at the left, all controls on one right edge. */
public final class Form extends VBox {
    /**
     * A row or something else in the form.
     *
     * @param words what a search finds it by
     * @param find  for a list: shows only what fits and returns how much that is. Null for one thing.
     * @param with  true when it belongs to the part before it and is shown together with that
     */
    private record Part(Node node, String words, ToIntFunction<Predicate<String>> find, boolean with) {
    }

    private final List<Part> parts = new ArrayList<>();
    private String section = "";

    public Form section(String text) {
        Label l = Texts.section(text);
        VBox.setMargin(l, new Insets(getChildren().isEmpty() ? 0 : DesignTokens.SPACE_4, DesignTokens.SPACE_3,
                DesignTokens.SPACE_1, DesignTokens.SPACE_3));
        getChildren().add(l);
        section = text;
        parts.add(null);
        return this;
    }

    /**
     * One setting.
     *
     * @param help what it does and when it takes effect, or null
     */
    public Form row(String label, String help, Node control) {
        return row(label, help == null ? null : Texts.caption(help), control);
    }

    /** The same with a help text that changes, for example a folder. */
    public Form liveRow(String label, ObservableValue<String> help, Node control) {
        Label l = Texts.caption(help.getValue());
        l.textProperty().bind(help);
        return row(label, l, control);
    }

    private Form row(String label, Label help, Node control) {
        Label l = Texts.wrapped(Texts.body(label));
        l.setLabelFor(control);
        VBox text = new VBox(l);
        text.getStyleClass().add("jl-form-text");
        if (help != null) {
            text.getChildren().add(Texts.wrapped(help));
        }
        text.setMinWidth(120);
        text.setPrefWidth(120); // it gets what the control leaves, so all controls have their full width
        HBox.setHgrow(text, Priority.ALWAYS);
        HBox row = new HBox(text, control);
        row.getStyleClass().add("jl-form-row");
        if (control instanceof Region r) {
            r.setMinWidth(control instanceof TextInputControl ? 120 : Region.USE_PREF_SIZE);
        }
        return add(row, label + " " + (help == null ? "" : help.getText()), null, false);
    }

    /** Other words people may look for the last row with. */
    public Form alsoFoundBy(String words) {
        Part p = parts.remove(parts.size() - 1);
        parts.add(new Part(p.node(), p.words() + " " + words, p.find(), p.with()));
        return this;
    }

    /** More about the row before it, over the whole width. */
    public Form note(String text) {
        return add(padded(Texts.wrapped(Texts.caption(text))), "", null, true);
    }

    /** Something wider than a control, such as pictures to choose from. */
    public Form wide(String words, Node n) {
        return add(padded(n), words, null, false);
    }

    /**
     * A list in the form.
     *
     * @param find shows only the rows whose words fit and returns how many those are
     */
    public Form list(Node n, ToIntFunction<Predicate<String>> find) {
        return add(n, "", find, false);
    }

    private static Node padded(Node n) {
        VBox.setMargin(n, new Insets(DesignTokens.SPACE_1, DesignTokens.SPACE_3, DesignTokens.SPACE_2, DesignTokens.SPACE_3));
        return n;
    }

    private Form add(Node n, String words, ToIntFunction<Predicate<String>> find, boolean with) {
        parts.add(new Part(n, section + " " + words, find, with));
        getChildren().add(n);
        return this;
    }

    /** Shows only the rows whose words fit, with the titles over them. Returns how many those are. */
    public int filter(Predicate<String> fits) {
        int all = 0;
        int inSection = 0;
        Node title = null;
        boolean before = false;
        for (int i = 0; i < parts.size(); i++) {
            Part p = parts.get(i);
            if (p == null) {
                show(title, inSection > 0);
                title = getChildren().get(i);
                inSection = 0;
                before = false;
                continue;
            }
            int here = p.with() ? 0 : p.find() != null ? p.find().applyAsInt(fits) : fits.test(p.words()) ? 1 : 0;
            before = p.with() ? before : here > 0;
            show(p.node(), before);
            inSection += here;
            all += here;
        }
        show(title, inSection > 0);
        return all;
    }

    private static void show(Node n, boolean on) {
        if (n != null) {
            n.setVisible(on);
            n.setManaged(on);
        }
    }
}

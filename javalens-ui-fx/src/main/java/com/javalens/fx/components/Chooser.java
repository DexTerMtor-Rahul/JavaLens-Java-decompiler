package com.javalens.fx.components;

import com.javalens.fx.theme.AppTheme;
import com.javalens.ui.common.theme.DesignTokens;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import javafx.stage.Window;

import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * A box to type in and the things that fit, for quick search, recent files, file structure and go
 * to implementation. The keys work from the box: the arrows move through the list and keep the
 * selection in view.
 */
public final class Chooser<T> extends VBox {
    private static final int WIDTH = 560;
    private static final int ROWS = 12;

    private final SearchField field;
    private final ListView<T> list;
    private final StackPane middle;
    private final Function<String, List<T>> find;
    private final String nothing;
    private Popup popup;

    /**
     * @param find    what fits a text; called on every key, so it must be quick
     * @param nothing what to say when nothing fits
     * @param open    opens a row
     * @param beside  opens a row in a split, or null when that makes no sense
     */
    public Chooser(String name, String prompt, Function<String, List<T>> find, Function<T, RowContent> content, String nothing,
                   Predicate<T> open, Predicate<T> beside) {
        this.find = find;
        this.nothing = nothing;
        getStyleClass().addAll("jl-popup", "jl-chooser");
        field = new SearchField(name, prompt);
        RowActions<T> actions = new RowActions<T>().onOpen(t -> pick(open, t)).onEscape(this::hide);
        if (beside != null) {
            actions.onOpenBeside(t -> pick(beside, t));
        }
        list = Rows.list(name, content, actions);
        list.setFocusTraversable(false);
        middle = new StackPane(list);
        HBox hints = new HBox();
        hints.getStyleClass().add("jl-chooser-hints");
        hint(hints, "Enter", "open");
        if (beside != null) {
            hint(hints, "Ctrl+Enter", "open beside");
        }
        hint(hints, "Esc", "close");
        getChildren().addAll(field, middle, hints);
        field.textProperty().addListener((o, was, now) -> refresh());
        field.addEventFilter(KeyEvent.KEY_PRESSED, this::keys);
        refresh();
    }

    private static void hint(HBox hints, String key, String does) {
        if (!hints.getChildren().isEmpty()) {
            Region gap = new Region();
            gap.setMinWidth(DesignTokens.SPACE_2);
            hints.getChildren().add(gap);
        }
        hints.getChildren().addAll(Chips.keys(key), Texts.caption(does));
    }

    /** Selects a row to start from, for example the member the caret is in. */
    public Chooser<T> startAt(T row) {
        Rows.select(list, list.getItems().indexOf(row));
        return this;
    }

    private void refresh() {
        List<T> found = find.apply(field.getText());
        list.getItems().setAll(found);
        double row = AppTheme.compact() ? DesignTokens.ROW_COMPACT : DesignTokens.ROW;
        middle.setPrefHeight(row * Math.max(3, Math.min(ROWS, found.size())) + 2 * DesignTokens.SPACE_1);
        if (found.isEmpty()) {
            middle.getChildren().setAll(Texts.muted(nothing));
        } else {
            middle.getChildren().setAll(list);
            Rows.select(list, 0);
        }
    }

    private void keys(KeyEvent e) {
        int at = list.getSelectionModel().getSelectedIndex();
        int last = list.getItems().size() - 1;
        int to = switch (e.getCode()) {
            case DOWN -> at == last ? 0 : at + 1;
            case UP -> at <= 0 ? last : at - 1;
            case PAGE_DOWN -> Math.min(last, at + ROWS - 1);
            case PAGE_UP -> Math.max(0, at - ROWS + 1);
            default -> -1;
        };
        if (to >= 0) {
            Rows.select(list, to);
            e.consume();
        } else if (e.getCode() == KeyCode.ESCAPE) {
            hide(); // at once, also when there is text in the field
            e.consume();
        } else if (e.getCode() == KeyCode.ENTER) {
            list.fireEvent(e.copyFor(list, list));
            e.consume();
        }
    }

    private boolean pick(Predicate<T> p, T t) {
        hide();
        return p.test(t);
    }

    /** Shows it in the upper middle of a window. */
    public void show(Window owner) {
        popup = Popups.box(this, owner, WIDTH);
        field.requestFocus();
        field.selectAll();
    }

    public void hide() {
        if (popup != null) {
            popup.hide();
        }
    }
}

package com.javalens.fx.components;

import javafx.scene.control.MenuItem;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * What the rows of a list do. The keys are the same in every list: Enter or a double-click opens,
 * Ctrl+Enter opens beside, Shift+F10 shows the menu, Ctrl+C copies, Esc leaves, typing filters.
 */
public final class RowActions<T> {
    Consumer<T> select = t -> { };
    Consumer<T> click = t -> { };
    Predicate<T> open = t -> false;
    Predicate<T> openBeside;
    Function<List<T>, List<MenuItem>> menu = t -> List.of();
    Function<T, String> copy;
    Consumer<List<T>> delete;
    Runnable escape;
    Consumer<String> type;
    boolean many;
    boolean oneClick;

    /** A row was selected, by click or key: show a preview. */
    public RowActions<T> onSelect(Consumer<T> c) {
        select = c;
        return this;
    }

    /** One click with the mouse: show what it stands for without going there. The arrow keys don't do this. */
    public RowActions<T> onClick(Consumer<T> c) {
        click = c;
        return this;
    }

    /** Opens a row; returns false when there is nothing to open, so a tree folds the row instead. */
    public RowActions<T> onOpen(Predicate<T> p) {
        open = p;
        return this;
    }

    /** Opens a row in a split. */
    public RowActions<T> onOpenBeside(Predicate<T> p) {
        openBeside = p;
        return this;
    }

    public RowActions<T> menu(Function<List<T>, List<MenuItem>> f) {
        menu = f;
        return this;
    }

    /** What Ctrl+C copies, when it is not the text of the row. */
    public RowActions<T> copy(Function<T, String> f) {
        copy = f;
        return this;
    }

    public RowActions<T> onDelete(Consumer<List<T>> c) {
        delete = c;
        return this;
    }

    /** Esc: normally back to the editor. */
    public RowActions<T> onEscape(Runnable r) {
        escape = r;
        return this;
    }

    /** Letters typed in the list, normally sent to the filter box. */
    public RowActions<T> onType(Consumer<String> c) {
        type = c;
        return this;
    }

    /** One click opens, for rows that are links, such as recent archives. */
    public RowActions<T> openOnClick() {
        oneClick = true;
        return this;
    }

    /** Several rows can be selected. */
    public RowActions<T> many() {
        many = true;
        return this;
    }
}

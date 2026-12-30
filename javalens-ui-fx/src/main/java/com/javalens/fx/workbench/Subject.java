package com.javalens.fx.workbench;

import com.javalens.index.Sym;
import com.javalens.ui.common.search.SearchScope;
import javafx.geometry.Bounds;

import java.util.concurrent.Callable;
import java.util.function.Supplier;

/**
 * What the user is on: the name at the caret, the selected row of a panel. Commands of one feature
 * work on it without knowing which feature it is from.
 *
 * @param symbol finds the class, method or field, in the background; it may find none. Null when there can't be one
 * @param text   the words that are selected, or null
 * @param word   the name there as it is written, or null
 * @param scope  the archive, folder or package it stands for, or null
 * @param where  where it is on the screen, for something to show beside it; null when that isn't known
 */
public record Subject(Callable<Sym> symbol, String text, String word, SearchScope scope, Supplier<Bounds> where) {
    public static final Subject NONE = new Subject(null, null, null, null, null);

    public static Subject of(Sym s, String word) {
        return new Subject(() -> s, null, word, null, null);
    }

    /** Text to look for. */
    public static Subject text(String text) {
        return new Subject(null, text == null || text.isBlank() ? null : text, null, null, null);
    }

    public static Subject in(SearchScope scope) {
        return new Subject(null, null, null, scope, null);
    }

    public Subject at(Supplier<Bounds> place) {
        return new Subject(symbol, text, word, scope, place);
    }

    /** The selected words, or else the name. */
    public String wanted() {
        return text != null ? text : word;
    }
}

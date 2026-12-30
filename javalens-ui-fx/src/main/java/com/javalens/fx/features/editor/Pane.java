package com.javalens.fx.features.editor;

import com.javalens.fx.components.SearchField;
import com.javalens.fx.components.StateView;
import com.javalens.fx.workbench.Subject;
import com.javalens.ui.common.editor.Place;
import com.javalens.ui.common.text.TextFinder;
import javafx.scene.Node;
import javafx.scene.layout.BorderPane;

import java.util.function.BooleanSupplier;

/** One way to look at a file. It can be searched and zoomed, and left and come back to. */
abstract class Pane extends BorderPane {
    static final TextFinder.Matches NO_MATCHES = new TextFinder.Matches(new int[0], new int[0], false);

    final FileEditor editor;
    final Kit kit;
    final View view;
    final StateView state;
    private final Runnable look = this::look;
    private FindBar find;
    private boolean ready;
    /** Where to go as soon as the content is there. */
    private Place pending;

    Pane(FileEditor editor, View view, Node content) {
        this.editor = editor;
        this.view = view;
        kit = editor.kit;
        state = new StateView(content);
        setCenter(state);
        setMinSize(0, 0);
        kit.look.add(look);
    }

    // ------------------------------------------------------------------ the content

    /** The content is there, or there again after a change. */
    final void ready() {
        ready = true;
        state.showContent();
        Place p = pending;
        pending = null;
        if (p != null) {
            arrive(p);
        }
        if (find != null && find.isOpen()) {
            find.again();
        }
        kit.editors().caretMoved(editor);
    }

    final boolean isReady() {
        return ready;
    }

    /** Why nothing can be done with the content, or null. */
    final String notReady() {
        return ready ? null : state.isFailed() ? "The file can't be read" : "The file is still being read";
    }

    /** The content will be another one; places wait for it. */
    final void unready() {
        ready = false;
    }

    /** Goes to a place, now or when the content is there. */
    final void go(Place p) {
        if (ready) {
            arrive(p);
        } else {
            pending = p;
        }
    }

    /** Where the user is, or will be. */
    final Place place() {
        return pending != null ? pending : ready ? here() : new Place.Left(view.name(), 1, 1, 1, 0);
    }

    /** It takes time to find a place; until then the user counts as being there. */
    final void onTheWay(Place p) {
        pending = p;
    }

    /** The place was found, or there is none; false when the user has gone elsewhere since. */
    final boolean found(Place p) {
        boolean still = pending == p;
        if (still) {
            pending = null;
        }
        return still;
    }

    abstract Place.Left here();

    abstract void arrive(Place p);

    /** The line of the original source the caret is on, to keep the place in another view; 0 when it isn't known. */
    int originalLine() {
        return 0;
    }

    /** The same place for another view, or for the same text made in another way; null when it has none. */
    Place elsewhere() {
        int line = originalLine();
        return line > 0 ? new Place.Original(line) : null;
    }

    /** What the caret is on. */
    Subject subjectOf(String selected) {
        return Subject.text(selected);
    }

    /** What the caret is on, or what the find bar looks for while the keyboard is there. */
    final Subject subject() {
        return find != null && find.isOpen() && find.isFocusWithin() ? Subject.text(find.text()) : ready ? subjectOf(selectedForFind()) : Subject.NONE;
    }

    /** What the status bar says about the caret, or null. */
    abstract String position();

    /** The settings for all editors or the theme changed. */
    abstract void look();

    /** One step larger or smaller; 0 for the normal size. */
    void zoom(int step) {
        kit.look.zoom(step);
    }

    /** Asks for a line, or a byte, to go to. */
    abstract void askWhere();

    /** Why {@link #askWhere} makes no sense, or null. */
    String cannotAskWhere() {
        return notReady();
    }

    final void focus() {
        state.requestFocus();
    }

    void closed() {
        kit.look.remove(look);
    }

    // ------------------------------------------------------------------ searching

    /** Why nothing can be searched here, or null. */
    String cannotFind() {
        return notReady();
    }

    abstract SearchField.Match[] ways();

    abstract String findPrompt();

    /** What the user has selected and most likely looks for; empty for nothing. */
    abstract String selectedForFind();

    /** Where a search starts. */
    abstract int findFrom();

    /** All matches, or null when it was stopped. In the background. */
    abstract TextFinder.Matches search(TextFinder.Query q, BooleanSupplier stop);

    abstract void mark(TextFinder.Matches m, int current);

    /** Selects the current match. */
    abstract void reveal(int from, int to);

    /** The user moved the caret: the next search starts there. */
    final void movedByHand() {
        if (find != null) {
            find.startAt(findFrom());
        }
    }

    final void find() {
        if (find == null) {
            find = new FindBar(this);
        }
        setTop(find);
        find.open(selectedForFind());
    }

    final void findNext(boolean forward) {
        if (find == null || !find.isOpen()) {
            find();
            focus(); // the key was pressed in the text and is pressed there again
        } else {
            find.step(forward);
        }
    }

    final void closeFind() {
        setTop(null);
        mark(NO_MATCHES, -1);
        focus();
    }
}

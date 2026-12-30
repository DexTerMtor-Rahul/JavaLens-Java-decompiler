package com.javalens.fx.workbench;

import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;

import java.util.List;

/** What a panel shows. The workbench draws the header around it, so all panels look the same. */
public interface ViewContent {
    Node node();

    /** Buttons in the header, at most three; the rest goes to {@link #more}. */
    default List<Node> actions() {
        return List.of();
    }

    /** The first items of the "more" menu, asked for each time it opens. */
    default List<MenuItem> more() {
        return List.of();
    }

    /** Text after the title, for example "62 matches"; null when the panel never has one. */
    default ObservableValue<String> count() {
        return null;
    }

    /** What is selected here; {@link Subject#NONE} leaves it to the editor. */
    default Subject subject() {
        return Subject.NONE;
    }

    /** Puts the keyboard where the user will want to start. */
    default void focus() {
        node().requestFocus();
    }
}

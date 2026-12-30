package com.javalens.fx.workbench;

import com.javalens.api.vfs.Entry;
import com.javalens.ui.common.editor.Place;
import com.javalens.ui.common.icons.Glyph;
import javafx.scene.Node;

/** What an editor tab shows. It tells {@link EditorArea#caretMoved} and {@link EditorArea#contentChanged} what happens in it. */
public interface Editor {
    /** What is open here. Opening something equal again goes to this tab. */
    Object input();

    Glyph glyph();

    String name();

    /** Its package or folder, shown when another open file has the same name. */
    String where();

    /** Name of its archive, shown when the package is the same too. */
    default String origin() {
        return "";
    }

    /** What its archive is in, shown when even the name of the archive is the same. */
    default String outside() {
        return "";
    }

    /** Where it is from, for the tooltip of the tab. */
    String tip();

    Node node();

    default void focus() {
        node().requestFocus();
    }

    /** False for what is no file, such as the settings or a comparison. Commands about files don't work there. */
    default boolean isFile() {
        return input() instanceof Entry;
    }

    /** True when a class is shown, which commands such as Compare Engines need. */
    default boolean isClass() {
        return false;
    }

    /** What the caret is on. */
    default Subject subject() {
        return Subject.NONE;
    }

    /** Goes to a place, or keeps it until the content is there. */
    default void show(Place p) {
    }

    /** Where the user is, to come back to. */
    default Place place() {
        return Place.START;
    }

    /** The tab was closed: stop what still runs for it. */
    default void closed() {
    }
}

package com.javalens.ui.editor;

import com.javalens.api.vfs.Entry;

import javax.swing.Icon;
import javax.swing.JComponent;

/** One editor tab: a class or a resource. */
public interface EditorTab {

    Entry entry();

    String title();

    Icon icon();

    JComponent component();

    /** Source line under the caret (1-based), for history. */
    int caretLine();

    void goToLine(int line);

    /** Breadcrumb for the status bar, e.g. {@code order-service.ear › order-web.war › OrderService}. */
    String breadcrumb();

    default void focusEditor() {
    }

    /** The source view in front (source or bytecode text), or null (hex, images). */
    default SourceView activeView() {
        return null;
    }

    /** The text area showing code, for find-in-editor; null when there is none. */
    default CodeArea textArea() {
        return null;
    }

    default void dispose() {
    }

    /** Unique key: archive location + entry path. */
    static String key(Entry e) {
        return e.archive().location() + "!/" + e.path();
    }
}

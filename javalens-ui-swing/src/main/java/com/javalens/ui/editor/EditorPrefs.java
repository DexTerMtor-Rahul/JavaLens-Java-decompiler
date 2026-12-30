package com.javalens.ui.editor;

import com.javalens.core.Settings;
import com.javalens.ui.Channel;

/**
 * Editor preferences shared by every open editor, plus a {@link Channel} that fires when they change, so open editors apply a
 * new setting at once.
 */
public final class EditorPrefs {
    public static final Channel CHANNEL = new Channel();

    private static volatile com.javalens.ui.common.editor.EditorPrefs current =
            com.javalens.ui.common.editor.EditorPrefs.of(new Settings());

    private EditorPrefs() {
    }

    public static com.javalens.ui.common.editor.EditorPrefs get() {
        return current;
    }

    /** Takes the editor fields from {@code s}; notifies open editors when something changed. */
    public static void update(Settings s) {
        com.javalens.ui.common.editor.EditorPrefs p = com.javalens.ui.common.editor.EditorPrefs.of(s);
        if (!p.equals(current)) {
            current = p;
            CHANNEL.fire();
        }
    }
}

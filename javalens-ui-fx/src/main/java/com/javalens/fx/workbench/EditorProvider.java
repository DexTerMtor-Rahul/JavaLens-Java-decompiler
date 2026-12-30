package com.javalens.fx.workbench;

import java.io.IOException;

/** Makes the editors for something a feature knows how to show. */
public interface EditorProvider {
    /**
     * What a tab for this would show: normally the same, for a nested class the class around it.
     *
     * @return null when this is for another provider
     */
    Object accept(Object input);

    /** @param accepted from {@link #accept} */
    Editor open(Object accepted);

    /** A text that stands for it after a restart, or null when it can't be opened again. */
    default String key(Object accepted) {
        return null;
    }

    /** What {@link #key} stood for, or null when it is gone. Runs in the background. */
    default Object find(String key) throws IOException {
        return null;
    }
}

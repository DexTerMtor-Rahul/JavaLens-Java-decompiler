package com.javalens.core;

import com.javalens.index.WorkspaceIndex;

/** Workspace events. Called from background threads; UI listeners must hop to their own thread. */
public interface WorkspaceListener {

    /** Archives were opened or closed. */
    default void archivesChanged() {
    }

    /**
     * Indexing progress: {@code done} of {@code total} entries, now in {@code current}. The total is
     * 0 at first, while nested archives are being opened.
     */
    default void indexProgress(int done, int total, String current) {
    }

    /** A new index is ready (after each archive finishes). */
    default void indexChanged(WorkspaceIndex index, boolean complete) {
    }

    /** A non-fatal problem worth showing in the log. */
    default void problem(String message, Throwable cause) {
    }
}

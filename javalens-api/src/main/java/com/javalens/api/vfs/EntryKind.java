package com.javalens.api.vfs;

/** What an {@link Entry} holds. */
public enum EntryKind {
    DIRECTORY,
    CLASS,
    /** A nested archive (jar, war, …) that can be opened as a child {@link Archive}. */
    ARCHIVE,
    RESOURCE
}

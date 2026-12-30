package com.javalens.index.query;

import com.javalens.api.vfs.Archive;
import com.javalens.index.IndexedArchive;

import java.util.List;

/**
 * @param limit            most hits returned
 * @param includeLibraries include dependency archives (WEB-INF/lib, JDK, …)
 * @param scope            only archives inside this workspace root (or nested in it); null for all
 * @param folders          only what is in one of these folders of {@code scope}, each ending with
 *                         {@code /}; empty for all of it. Archives in such a folder count as a whole
 */
public record SearchOptions(int limit, boolean includeLibraries, Archive scope, List<String> folders) {
    public static final SearchOptions DEFAULT = new SearchOptions(200, true);

    public SearchOptions {
        folders = List.copyOf(folders);
        if (!folders.isEmpty() && scope == null) {
            throw new IllegalArgumentException("Folders need the archive they are in");
        }
    }

    public SearchOptions(int limit, boolean includeLibraries, Archive scope) {
        this(limit, includeLibraries, scope, List.of());
    }

    public SearchOptions(int limit, boolean includeLibraries) {
        this(limit, includeLibraries, null);
    }

    /** True when {@code a} passes the library and scope filters. Of the scope itself only the folders count. */
    public boolean accepts(IndexedArchive a) {
        return (includeLibraries || !a.library() || asksForLibraries()) && (scope == null || a.within(scope))
                && (folders.isEmpty() || a.archive() == scope || inFolder(inScope(a.archive()).entryInParent().path()));
    }

    /** True when a file of an accepted archive is in the scope too. */
    public boolean accepts(IndexedArchive a, String entryPath) {
        return folders.isEmpty() || a.archive() != scope || inFolder(entryPath);
    }

    /** The archive lies directly in the scope and holds {@code a}, or is it. */
    private Archive inScope(Archive a) {
        while (a.parent() != scope) {
            a = a.parent();
        }
        return a;
    }

    private boolean inFolder(String entryPath) {
        return entryPath != null && folders.stream().anyMatch(entryPath::startsWith);
    }

    /** Whoever picks a library, or the folder they are in, wants it searched. */
    private boolean asksForLibraries() {
        return scope != null && (IndexedArchive.isLibraryLocation(scope) || folders.stream().anyMatch(IndexedArchive::isLibraryPath));
    }
}

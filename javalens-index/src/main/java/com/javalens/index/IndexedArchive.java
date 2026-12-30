package com.javalens.index;

import com.javalens.api.vfs.Archive;

/**
 * An archive together with its index segment.
 *
 * @param archive the mounted archive
 * @param segment its index
 * @param library true for dependency jars (WEB-INF/lib, BOOT-INF/lib, lib/, JDK); ranked lower
 */
public record IndexedArchive(Archive archive, Segment segment, boolean library) {

    public String name() {
        return archive.name();
    }

    /** True when this archive is {@code root} or nested (at any depth) inside it. */
    public boolean within(Archive root) {
        for (Archive a = archive; a != null; a = a.parent()) {
            if (a == root) {
                return true;
            }
        }
        return false;
    }

    /** True for archives that are libraries by their location inside the outer archive. */
    public static boolean isLibraryLocation(Archive a) {
        if (a.format() == com.javalens.api.vfs.ArchiveFormat.JRT) {
            return true;
        }
        if (a.entryInParent() == null) {
            return false;
        }
        return isLibraryPath(a.entryInParent().path()) || (a.parent() != null && isLibraryLocation(a.parent()));
    }

    /** True for paths in the folders that applications keep their libraries in. */
    public static boolean isLibraryPath(String p) {
        return p.startsWith("WEB-INF/lib/") || p.startsWith("BOOT-INF/lib/") || p.startsWith("lib/")
                || p.startsWith("libs/") || p.startsWith("APP-INF/lib/") || p.startsWith("repository/");
    }
}

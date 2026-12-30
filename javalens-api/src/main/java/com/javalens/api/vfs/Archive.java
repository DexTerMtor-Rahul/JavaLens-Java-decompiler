package com.javalens.api.vfs;

import java.io.Closeable;
import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * A mounted container: a file on disk, a nested archive inside another archive, a folder or the
 * JDK runtime. Every archive exposes its content as one {@link Entry} tree.
 */
public interface Archive extends Closeable {

    /** Display name, e.g. {@code order-web.war}. */
    String name();

    /** Location for humans: the disk path, or {@code outer.ear!/order-web.war}. */
    String location();

    ArchiveFormat format();

    Entry root();

    /** Parent archive for nested archives, otherwise {@code null}. */
    Archive parent();

    /** The entry in the parent archive this archive was opened from, otherwise {@code null}. */
    Entry entryInParent();

    /**
     * Stable fingerprint of the archive content (xxHash64 of its central directory, or of the
     * listing for folders). Used as the index cache key.
     */
    long contentHash();

    /** Total size in bytes of the archive data. */
    long size();

    /** Modification time on disk in millis; for nested archives the time of the outermost file. */
    long lastModified();

    /**
     * Entry-path prefixes from which class files are resolved by internal name, e.g.
     * {@code ""} for a JAR, {@code "WEB-INF/classes/"} for a WAR, {@code "classes/"} for a JMOD.
     */
    List<String> classRoots();

    Optional<Entry> find(String path);

    /** Opens a nested archive entry (kind {@link EntryKind#ARCHIVE}); the result is cached. */
    Archive openNested(Entry entry) throws IOException;

    /** All entries in depth-first order, excluding the root. */
    List<Entry> allEntries();

    /** Internal class name (e.g. {@code com/acme/Foo}) for a class entry, or null when outside the class roots. */
    default String internalNameOf(Entry entry) {
        if (entry.kind() != EntryKind.CLASS) {
            return null;
        }
        String p = entry.path();
        String best = null;
        for (String root : classRoots()) {
            if (p.startsWith(root) && (best == null || root.length() > best.length())) {
                best = root;
            }
        }
        if (best == null) {
            return null;
        }
        String rel = p.substring(best.length(), p.length() - ".class".length());
        return rel.startsWith("META-INF/") ? null : rel;
    }

    /** Entry for an internal class name within the class roots. */
    default Optional<Entry> findClass(String internalName) {
        for (String root : classRoots()) {
            Optional<Entry> e = find(root + internalName + ".class");
            if (e.isPresent()) {
                return e;
            }
        }
        return Optional.empty();
    }

    /** Depth of nesting: 0 for a top-level archive. */
    default int depth() {
        int d = 0;
        for (Archive a = parent(); a != null; a = a.parent()) {
            d++;
        }
        return d;
    }

    /** The outermost archive. */
    default Archive outermost() {
        Archive a = this;
        while (a.parent() != null) {
            a = a.parent();
        }
        return a;
    }

    @Override
    void close() throws IOException;
}

package com.javalens.api.vfs;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/** A file or directory inside an {@link Archive}. Paths use '/' and have no leading slash. */
public interface Entry {

    /** Last path segment, e.g. {@code OrderService.class}. */
    String name();

    /** Full path inside the owning archive, e.g. {@code WEB-INF/classes/com/acme/OrderService.class}. */
    String path();

    EntryKind kind();

    default boolean isDirectory() {
        return kind() == EntryKind.DIRECTORY;
    }

    /** Uncompressed size in bytes, or -1 for directories. */
    long size();

    Archive archive();

    Entry parent();

    /** Children sorted directories first, then by name. Empty for files. */
    List<Entry> children();

    /** Content of this entry. Inflates on demand; never extracts to disk. */
    ByteSource open() throws IOException;

    /**
     * Streams the content, inflating only as far as it is read, so reading the start of an entry
     * (a class file's constant pool) does not inflate the rest. Close it when done.
     */
    default InputStream openStream() throws IOException {
        return open().openStream();
    }
}

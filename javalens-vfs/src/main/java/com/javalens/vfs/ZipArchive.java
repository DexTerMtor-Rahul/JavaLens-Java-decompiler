package com.javalens.vfs;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.ByteSource;
import com.javalens.api.vfs.Entry;

import java.io.Closeable;
import java.io.IOException;

/** A ZIP-based archive (JAR, WAR, EAR, …) mounted over a {@link ByteSource}. */
final class ZipArchive extends TreeArchive {
    private final ByteSource source;
    private final ZipIndex index;
    private final long lastModified;

    ZipArchive(Vfs vfs, String name, String location, ByteSource source, ZipIndex index, Archive parent,
               Entry entryInParent, long lastModified) {
        super(vfs, name, location, parent, entryInParent);
        this.source = source;
        this.index = index;
        this.lastModified = lastModified;
        for (int i = 0; i < index.size(); i++) {
            add(index.name(i), index.uncompressedSize(i), i);
        }
        seal();
    }

    ZipIndex index() {
        return index;
    }

    /** Bytes of this archive's data held on the Java heap (nested archives inflated into memory). */
    long heapBytes() {
        return source instanceof com.javalens.api.vfs.ArrayByteSource ? source.size() : 0;
    }

    @Override
    ByteSource openHandle(int handle) throws IOException {
        return index.open(handle);
    }

    @Override
    java.io.InputStream openStreamHandle(int handle) throws IOException {
        return index.openLazy(handle);
    }

    @Override
    ByteSource openNestedData(Entry entry) throws IOException {
        int handle = handleOf(entry);
        NestedArchiveCache cache = vfs.nestedCache();
        if (cache != null && handle >= 0) {
            ByteSource cached = cache.open(index, handle);
            if (cached != null) {
                return cached;
            }
        }
        if (handle >= 0 && !index.fitsInMemory(handle)) {
            // Too big to inflate onto the heap and no disk cache: a scratch file, deleted on close.
            return NestedArchiveCache.extractTemporary(index, handle);
        }
        return entry.open();
    }

    @Override
    public long contentHash() {
        return index.centralDirectoryHash() ^ source.size() * 0x9E3779B97F4A7C15L;
    }

    @Override
    public long size() {
        return source.size();
    }

    @Override
    public long lastModified() {
        return lastModified;
    }

    @Override
    public void close() throws IOException {
        super.close();
        // Top-level files and nested archives read from the disk cache own their file; slices don't.
        if (source instanceof Closeable c) {
            c.close();
        }
    }
}

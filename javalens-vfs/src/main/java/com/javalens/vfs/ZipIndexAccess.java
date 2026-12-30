package com.javalens.vfs;

import com.javalens.api.vfs.ByteSource;

import java.io.IOException;

/** Exposes central-directory reading for benchmarks. */
public final class ZipIndexAccess {
    private ZipIndexAccess() {
    }

    /** Reads the central directory and returns its entry count. */
    public static int read(ByteSource source, VfsLimits limits) throws IOException {
        return ZipIndex.read(source, limits).size();
    }
}

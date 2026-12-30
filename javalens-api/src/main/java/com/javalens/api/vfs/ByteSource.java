package com.javalens.api.vfs;

import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;

/**
 * Random-access, thread-safe view of a sequence of bytes: a file, a slice of a file, or an
 * in-memory buffer. Nested archives are slices of their parent, so nothing is copied to disk.
 */
public interface ByteSource {

    long size();

    /** Reads up to {@code len} bytes at {@code position}; returns the number read, or -1 at end. */
    int read(long position, byte[] dst, int off, int len) throws IOException;

    default void readFully(long position, byte[] dst, int off, int len) throws IOException {
        int done = 0;
        while (done < len) {
            int n = read(position + done, dst, off + done, len - done);
            if (n < 0) {
                throw new EOFException("Unexpected end of data at " + (position + done));
            }
            done += n;
        }
    }

    default byte[] readBytes(long position, int len) throws IOException {
        byte[] b = new byte[len];
        readFully(position, b, 0, len);
        return b;
    }

    /** Reads the whole source; fails for sources larger than 2 GB. */
    default byte[] readAll() throws IOException {
        long s = size();
        if (s > Integer.MAX_VALUE - 16) {
            throw new IOException("Source too large to load in memory: " + s);
        }
        return readBytes(0, (int) s);
    }

    /** A view of {@code length} bytes starting at {@code offset}; no data is copied. */
    ByteSource slice(long offset, long length);

    default InputStream openStream() throws IOException {
        if (size() <= 64 * 1024) {
            return new ByteArrayInputStream(readAll());
        }
        return new ByteSourceInputStream(this);
    }

    static ByteSource of(byte[] bytes) {
        return new ArrayByteSource(bytes, 0, bytes.length);
    }
}

package com.javalens.vfs;

import com.javalens.api.vfs.ByteSource;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;
import java.util.zip.ZipException;

/**
 * One reusable raw {@link Inflater} (and input buffer) per thread. Creating an Inflater allocates
 * native zlib state, so doing it once per class file over a scan of 90,000 classes is a real cost;
 * here each thread keeps one and resets it. Taking one empties the thread's slot, so nested use on
 * the same thread simply gets a fresh one, and giving it back keeps at most one per thread.
 */
final class InflaterPool {
    private InflaterPool() {
    }

    static final class Holder {
        final Inflater inflater = new Inflater(true);
        final byte[] input = new byte[8 << 10];
    }

    private static final ThreadLocal<Holder> FREE = new ThreadLocal<>();

    static Holder take() {
        Holder h = FREE.get();
        if (h != null) {
            FREE.set(null);
            return h;
        }
        return new Holder();
    }

    static void give(Holder h) {
        h.inflater.reset();
        if (FREE.get() == null) {
            FREE.set(h);
        } else {
            h.inflater.end();
        }
    }

    /**
     * Inflates {@code compressedLength} bytes at {@code offset} of {@code source} on demand: only
     * what is read is inflated, so reading the first kilobytes of an entry costs only that.
     */
    static InputStream stream(ByteSource source, long offset, long compressedLength, long size, String name) {
        return new LazyStream(source, offset, compressedLength, size, name);
    }

    private static final class LazyStream extends InputStream {
        private final ByteSource source;
        private final long end;
        private final long size;
        private final String name;
        private long pos;
        private long produced;
        private Holder holder;

        LazyStream(ByteSource source, long offset, long compressedLength, long size, String name) {
            this.source = source;
            this.pos = offset;
            this.end = offset + compressedLength;
            this.size = size;
            this.name = name;
            this.holder = take();
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 0xFF;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (holder == null) {
                throw new IOException("Stream closed");
            }
            if (len == 0) {
                return 0;
            }
            Inflater inf = holder.inflater;
            try {
                while (true) {
                    if (inf.finished() || produced >= size) {
                        return -1;
                    }
                    int r = inf.inflate(b, off, (int) Math.min(len, size - produced));
                    if (r > 0) {
                        produced += r;
                        return r;
                    }
                    if (inf.needsDictionary()) {
                        throw new ZipException("Corrupt data in " + name + ": needs a dictionary");
                    }
                    if (inf.needsInput()) {
                        if (pos >= end) {
                            throw new EOFException("Unexpected end of compressed data in " + name);
                        }
                        int n = (int) Math.min(holder.input.length, end - pos);
                        source.readFully(pos, holder.input, 0, n);
                        pos += n;
                        inf.setInput(holder.input, 0, n);
                    }
                }
            } catch (DataFormatException e) {
                throw new ZipException("Corrupt data in " + name + ": " + e.getMessage());
            }
        }

        @Override
        public int available() {
            return (int) Math.min(Integer.MAX_VALUE, Math.max(0, size - produced));
        }

        @Override
        public void close() {
            Holder h = holder;
            holder = null;
            if (h != null) {
                give(h);
            }
        }
    }
}

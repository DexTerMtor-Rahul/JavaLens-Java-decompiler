package com.javalens.vfs;

import com.javalens.api.vfs.ByteSource;

import java.io.Closeable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.ClosedByInterruptException;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Objects;

/**
 * {@link ByteSource} over a file using positional reads, which are thread-safe on
 * {@link FileChannel}. Slices share the channel, so nested STORED archives cost no copies.
 *
 * <p>One channel per file, on purpose: on Windows a channel serialises positional reads, but
 * opening more channels per file was measured to cost far more, since opening a large archive
 * can take seconds where files are checked as they are opened.
 *
 * <p>A {@link FileChannel} is closed for every thread when any thread reading it is interrupted
 * (a decompile cancelled on time-out, a search stopped). The channel is then reopened on the
 * next read, so one cancelled task never makes a whole archive unreadable.
 */
public final class FileByteSource implements ByteSource, Closeable {
    private final Handle handle;
    private final long offset;
    private final long length;
    private final boolean owner;

    private FileByteSource(Handle handle, long offset, long length, boolean owner) {
        this.handle = handle;
        this.offset = offset;
        this.length = length;
        this.owner = owner;
    }

    public static FileByteSource open(Path path) throws IOException {
        Handle h = new Handle(path, false);
        return new FileByteSource(h, 0, h.size, true);
    }

    /**
     * Opens a scratch file that is deleted when this source is closed, or when the JVM exits.
     * (Not {@code DELETE_ON_CLOSE}: the file must outlive a channel closed by an interrupt.)
     */
    static FileByteSource openTemporary(Path path) throws IOException {
        path.toFile().deleteOnExit();
        Handle h = new Handle(path, true);
        return new FileByteSource(h, 0, h.size, true);
    }

    @Override
    public long size() {
        return length;
    }

    @Override
    public int read(long position, byte[] dst, int off, int len) throws IOException {
        if (position >= length) {
            return -1;
        }
        int n = (int) Math.min(len, length - position);
        for (int attempt = 0; ; attempt++) {
            FileChannel ch = handle.channel;
            ByteBuffer buf = ByteBuffer.wrap(dst, off, n);
            int total = 0;
            try {
                while (buf.hasRemaining()) {
                    int r = ch.read(buf, offset + position + total);
                    if (r < 0) {
                        break;
                    }
                    total += r;
                }
                return total == 0 && n > 0 ? -1 : total;
            } catch (ClosedByInterruptException e) {
                throw e; // this thread was interrupted: its task is being cancelled
            } catch (ClosedChannelException e) {
                // Another thread's interrupt closed the shared channel: reopen and read again.
                if (attempt >= 3) {
                    throw e;
                }
                handle.reopen(ch);
            }
        }
    }

    @Override
    public ByteSource slice(long off, long len) {
        Objects.checkFromIndexSize(off, len, length);
        return new FileByteSource(handle, offset + off, len, false);
    }

    @Override
    public void close() throws IOException {
        if (owner) {
            handle.close();
        }
    }

    /** The channel shared by a source and its slices. */
    private static final class Handle {
        final Path path;
        final boolean temporary;
        final long size;
        final long modified;
        volatile FileChannel channel;
        private boolean closed;

        Handle(Path path, boolean temporary) throws IOException {
            this.path = path;
            this.temporary = temporary;
            this.channel = FileChannel.open(path, StandardOpenOption.READ);
            this.size = channel.size();
            this.modified = Files.getLastModifiedTime(path).toMillis();
        }

        /** Replaces {@code dead} with a fresh channel, unless another thread already did or the source was closed. */
        synchronized void reopen(FileChannel dead) throws IOException {
            if (closed) {
                throw new ClosedChannelException();
            }
            if (channel != dead && channel.isOpen()) {
                return;
            }
            FileChannel fresh = FileChannel.open(path, StandardOpenOption.READ);
            if (fresh.size() != size || Files.getLastModifiedTime(path).toMillis() != modified) {
                fresh.close();
                throw new IOException("File changed on disk since it was opened: " + path);
            }
            channel = fresh;
        }

        synchronized void close() throws IOException {
            if (closed) {
                return;
            }
            closed = true;
            try {
                channel.close();
            } finally {
                if (temporary) {
                    Files.deleteIfExists(path);
                }
            }
        }
    }
}

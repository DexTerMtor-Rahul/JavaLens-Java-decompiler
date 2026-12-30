package com.javalens.index;

import com.javalens.index.store.Columns;
import com.javalens.index.store.FrontCodedStrings;
import com.javalens.index.store.IntColumn;
import com.javalens.index.store.Postings;
import com.javalens.index.store.StringPool;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

/**
 * Reads and writes {@link Segment}s as one immutable file (format v7). Everything in the file is
 * read in place through a memory map: the string pool is front-coded, integer columns are
 * bit-packed, trigram postings are portable Roaring bitmaps. Opening a segment costs a map call
 * and a few hundred bytes of heap, whatever its size.
 *
 * <p>Layout: {@code MAGIC, version, archiveName, contentHash, classCount}, the string pool,
 * symbol columns, trigram postings, type-graph edges, reference columns, the word index
 * ({@link WordIndex}), {@code MAGIC}.
 */
public final class SegmentIO {
    private static final int MAGIC = 0x4A4C5347; // "JLSG"

    private SegmentIO() {
    }

    public static void write(Segment s, Path file) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp" + ProcessHandle.current().pid() + "-"
                + Thread.currentThread().threadId());
        try {
            try (OutputStream fos = Files.newOutputStream(tmp);
                 DataOutputStream out = new DataOutputStream(new BufferedOutputStream(fos, 1 << 16))) {
                write(s, out);
            }
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private static void write(Segment s, DataOutputStream out) throws IOException {
        out.writeInt(MAGIC);
        out.writeInt(Segment.FORMAT_VERSION);
        writeString(out, s.archiveName);
        out.writeLong(s.contentHash);
        out.writeInt(s.classCount);

        long[] at = new long[6];
        at[0] = out.size();
        FrontCodedStrings.write(out, s.strings);
        at[1] = out.size();

        Columns.writePacked(out, s.kind);
        Columns.writePacked(out, s.name);
        Columns.writeRuns(out, s.owner);
        Columns.writePacked(out, s.desc);
        Columns.writeDict(out, s.flags);
        Columns.writeRuns(out, s.entry);
        Columns.writePacked(out, s.line);
        Columns.writeBackRef(out, s.parent);
        Columns.writePacked(out, s.byName);
        Columns.writePacked(out, s.nameStart);
        Columns.writePacked(out, s.types);
        at[2] = out.size();

        Postings.write(out, s.trigrams);
        at[3] = out.size();

        Columns.writePacked(out, s.edgeFrom);
        Columns.writePacked(out, s.edgeTo);
        Columns.writePacked(out, s.edgeKind);
        at[4] = out.size();

        Columns.writeRuns(out, s.refFrom);
        Columns.writePacked(out, s.refKind);
        Columns.writePacked(out, s.refOwner);
        Columns.writePacked(out, s.refName);
        Columns.writePacked(out, s.refDesc);
        Columns.writePacked(out, s.refLine);
        Columns.writeOrder(out, s.refsByName);
        Columns.writeOrder(out, s.refsByOwner);
        Columns.writeOrder(out, s.refsByFrom);
        at[5] = out.size();
        s.words.write(out);
        long wordEnd = out.size();
        out.writeInt(MAGIC);
        if (DEBUG && out.size() > (4 << 20)) {
            System.err.printf("  segment %-40s strings %5.1f MB · symbols %5.1f MB · trigrams %5.1f MB · refs %5.1f MB"
                            + " · words %5.1f MB (%,d strings, %,d symbols, %,d refs, %,d words)%n", s.archiveName,
                    (at[1] - at[0]) / 1e6, (at[2] - at[1]) / 1e6, (at[3] - at[2]) / 1e6, (at[5] - at[4]) / 1e6,
                    (wordEnd - at[5]) / 1e6, s.strings.size(), s.symbolCount(), s.refCount(), s.words.wordCount());
        }
    }

    private static final boolean DEBUG = Boolean.getBoolean("javalens.debugBuild");

    /** Maps a segment file. The file stays mapped (and, on Windows, locked) while the segment is reachable. */
    public static Segment read(Path file) throws IOException {
        try (FileChannel ch = FileChannel.open(file, StandardOpenOption.READ)) {
            long size = ch.size();
            if (size > Integer.MAX_VALUE) {
                throw new IOException("Index segment larger than 2 GB: " + file);
            }
            MappedByteBuffer buf = ch.map(FileChannel.MapMode.READ_ONLY, 0, size);
            return read(buf, file.toString());
        }
    }

    /**
     * Rewrites a freshly built heap segment into the compact format, held in one heap buffer.
     * Used when there is no index cache to map from; the result is several times smaller.
     */
    public static Segment compact(Segment s) {
        if (s.isCompact()) {
            return s;
        }
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(1 << 16);
            try (DataOutputStream out = new DataOutputStream(bytes)) {
                write(s, out);
            }
            return read(ByteBuffer.wrap(bytes.toByteArray()), s.archiveName);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot compact segment " + s.archiveName, e);
        }
    }

    private static Segment read(ByteBuffer buf, String where) throws IOException {
        try {
            if (buf.getInt() != MAGIC) {
                throw new IOException("Not a JavaLens index segment: " + where);
            }
            int version = buf.getInt();
            if (version != Segment.FORMAT_VERSION) {
                throw new IOException("Index segment version " + version + " is not " + Segment.FORMAT_VERSION);
            }
            String archiveName = readString(buf);
            long hash = buf.getLong();
            int classCount = buf.getInt();

            StringPool strings = FrontCodedStrings.map(buf);

            IntColumn kind = Columns.map(buf);
            IntColumn name = Columns.map(buf);
            IntColumn owner = Columns.map(buf);
            IntColumn desc = Columns.map(buf);
            IntColumn flags = Columns.map(buf);
            IntColumn entry = Columns.map(buf);
            IntColumn line = Columns.map(buf);
            IntColumn parent = Columns.map(buf);
            IntColumn byName = Columns.map(buf);
            IntColumn nameStart = Columns.map(buf);
            IntColumn types = Columns.map(buf);

            Postings trigrams = Postings.map(buf);

            IntColumn edgeFrom = Columns.map(buf);
            IntColumn edgeTo = Columns.map(buf);
            IntColumn edgeKind = Columns.map(buf);

            IntColumn refFrom = Columns.map(buf);
            IntColumn refKind = Columns.map(buf);
            IntColumn refOwner = Columns.map(buf);
            IntColumn refName = Columns.map(buf);
            IntColumn refDesc = Columns.map(buf);
            IntColumn refLine = Columns.map(buf);
            IntColumn refsByName = Columns.map(buf);
            IntColumn refsByOwner = Columns.map(buf);
            IntColumn refsByFrom = Columns.map(buf);
            WordIndex words = WordIndex.map(buf);
            if (buf.getInt() != MAGIC) {
                throw new IOException("Truncated index segment: " + where);
            }
            int symbols = kind.size();
            for (IntColumn c : new IntColumn[]{name, owner, desc, flags, entry, line, parent, byName}) {
                if (c.size() != symbols) {
                    throw new IOException("Inconsistent symbol columns in " + where);
                }
            }
            if (nameStart.size() != strings.size() + 1) {
                throw new IOException("Inconsistent name index in " + where);
            }
            return new Segment(archiveName, hash, classCount, strings, kind, name, owner, desc, flags, entry, line, parent,
                    byName, nameStart, types, trigrams, refFrom, refKind, refOwner, refName, refDesc, refLine, refsByName, refsByOwner,
                    refsByFrom, edgeFrom, edgeTo, edgeKind, words, Math.max(1, buf.capacity()));
        } catch (RuntimeException e) {
            throw new IOException("Corrupt index segment " + where + ": " + e, e);
        }
    }

    private static void writeString(DataOutputStream out, String s) throws IOException {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        out.writeInt(b.length);
        out.write(b);
    }

    private static String readString(ByteBuffer buf) {
        int len = buf.getInt();
        byte[] b = new byte[len];
        buf.get(b);
        return new String(b, StandardCharsets.UTF_8);
    }
}

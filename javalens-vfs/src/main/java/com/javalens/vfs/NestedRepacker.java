package com.javalens.vfs;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Shrinks an extracted nested archive whose entries are STORED (uncompressed) by writing a copy
 * with each entry DEFLATED on its own, so it stays randomly readable. A web archive of UI XML,
 * HTML and JavaScript (FCJNeoWeb.war: 1.5 GB extracted) becomes a fraction of its size in the
 * disk cache, instead of crowding everything else out of the cache budget.
 *
 * <p>Nested archives and already-compressed media stay STORED, so jars inside are still read in
 * place. The copy is deterministic (same order, level and timestamps), so re-creating it after
 * the cache was trimmed gives the same bytes and the index cache still matches.
 */
final class NestedRepacker {
    /** Only archives at least this big are considered; smaller ones are cheap to keep as they are. */
    static final long MIN_SIZE = 64L << 20;
    /** Repack only when at least this share of the archive is STORED, compressible data. */
    private static final double MIN_COMPRESSIBLE_SHARE = 0.5;
    private static final LocalDateTime FIXED_TIME = LocalDateTime.of(2000, 1, 1, 0, 0);
    private static final Set<String> INCOMPRESSIBLE = Set.of(
            "jar", "war", "ear", "rar", "aar", "zip", "jmod", "gz", "tgz", "bz2", "xz", "7z",
            "png", "jpg", "jpeg", "gif", "webp", "ico", "woff", "woff2", "mp3", "mp4", "pdf");

    private NestedRepacker() {
    }

    /**
     * True when most of {@code index} is compressible data that was not compressed: STORED entries,
     * or "DEFLATED" ones that did not shrink (level 0, as in FCJNeoWeb.war). A repacked copy is
     * then much smaller.
     */
    static boolean worthRepacking(ZipIndex index, long fileSize) {
        long compressible = 0;
        for (int i = 0; i < index.size(); i++) {
            long size = index.uncompressedSize(i);
            boolean uncompressed = index.method(i) == ZipIndex.STORED || index.compressedSize(i) * 10 >= size * 9;
            if (uncompressed && !index.isDirectory(i) && !keepStored(index.name(i))) {
                compressible += size;
            }
        }
        return compressible >= fileSize * MIN_COMPRESSIBLE_SHARE;
    }

    /**
     * Writes the compact copy of {@code index} to {@code target}. Throws (and leaves no file) on
     * anything unexpected, such as a CRC mismatch; the caller then keeps the plain extraction.
     */
    static void repack(ZipIndex index, Path target) throws IOException {
        byte[] buf = new byte[1 << 16];
        Set<String> seen = new HashSet<>();
        try (OutputStream file = new BufferedOutputStream(Files.newOutputStream(target), 1 << 16);
             ZipOutputStream out = new ZipOutputStream(file)) {
            out.setLevel(Deflater.BEST_SPEED);
            for (int i = 0; i < index.size(); i++) {
                String name = index.name(i);
                if (!seen.add(name)) {
                    continue; // duplicate names: the reader keeps the first one too
                }
                ZipEntry e = new ZipEntry(name);
                e.setTimeLocal(FIXED_TIME);
                if (index.isDirectory(i)) {
                    out.putNextEntry(e);
                    out.closeEntry();
                    continue;
                }
                if (keepStored(name)) {
                    e.setMethod(ZipEntry.STORED);
                    e.setSize(index.uncompressedSize(i));
                    e.setCompressedSize(index.uncompressedSize(i));
                    e.setCrc(index.crc(i) & 0xFFFFFFFFL);
                }
                out.putNextEntry(e);
                try (InputStream in = index.openStream(i)) {
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                    }
                }
                out.closeEntry(); // checks size and CRC of STORED entries
            }
        } catch (IOException | RuntimeException ex) {
            Files.deleteIfExists(target);
            throw ex;
        }
    }

    private static boolean keepStored(String name) {
        int slash = name.lastIndexOf('/');
        int dot = name.lastIndexOf('.');
        if (dot <= slash) {
            return false;
        }
        String ext = name.substring(dot + 1).toLowerCase(Locale.ROOT);
        return INCOMPRESSIBLE.contains(ext) || com.javalens.api.vfs.ArchiveExtensions.isArchiveExtension(ext);
    }
}

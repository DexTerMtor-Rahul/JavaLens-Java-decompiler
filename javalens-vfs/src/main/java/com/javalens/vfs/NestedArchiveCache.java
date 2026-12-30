package com.javalens.vfs;

import com.javalens.api.vfs.ByteSource;
import net.openhft.hashing.LongHashFunction;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.zip.CRC32;

/**
 * Disk cache for compressed nested archives (a jar DEFLATED inside an EAR). Each one is streamed
 * out once to {@code <dir>/<key>.jar} and then read from that file, so its bytes never sit on the
 * Java heap and reopening the outer archive does not inflate it again. STORED nested archives
 * don't need this: they are read in place as a slice of their parent.
 *
 * <p>A big archive that is mostly uncompressed inside (a WAR of UI XML) is kept as a compact
 * {@code <key>.packed.jar} copy instead, see {@link NestedRepacker}, so it does not take over the
 * cache size limit.
 *
 * <p>The key comes from the entry's CRC-32, sizes and name, so the same jar inside different
 * EARs is extracted once. Each use refreshes the file's modification time, which the cache
 * cleanup uses to remove the least recently used files first.
 */
public final class NestedArchiveCache {
    /** Smaller compressed nested archives stay in memory: not worth a file each. */
    public static final long MIN_SIZE = 256 * 1024;

    private final Path dir;
    private final long minSize;
    private final long repackMinSize;

    public NestedArchiveCache(Path dir) {
        this(dir, MIN_SIZE);
    }

    NestedArchiveCache(Path dir, long minSize) {
        this(dir, minSize, NestedRepacker.MIN_SIZE);
    }

    NestedArchiveCache(Path dir, long minSize, long repackMinSize) {
        this.dir = dir;
        this.minSize = minSize;
        this.repackMinSize = repackMinSize;
    }

    public Path dir() {
        return dir;
    }

    /** Opens entry {@code i} of {@code index} through the cache, or returns null when it should stay in memory. */
    ByteSource open(ZipIndex index, int i) throws IOException {
        if (dir == null || index.method(i) != ZipIndex.DEFLATED || index.uncompressedSize(i) < minSize) {
            return null;
        }
        long size = index.uncompressedSize(i);
        String key = key(index, i);
        Path file = dir.resolve(key + ".jar");
        // A compact copy of a big, mostly uncompressed archive (see NestedRepacker). It only ever
        // appears through an atomic move, so if it exists it is complete.
        Path packed = dir.resolve(key + PACKED_SUFFIX);
        if (Files.isRegularFile(packed)) {
            touch(packed);
            return FileByteSource.open(packed);
        }
        if (Files.isRegularFile(file) && Files.size(file) == size) {
            touch(file);
            return FileByteSource.open(file);
        }
        Files.createDirectories(dir);
        String tmpSuffix = ".tmp" + ProcessHandle.current().pid() + "-" + Thread.currentThread().threadId();
        Path tmp = dir.resolve(file.getFileName() + tmpSuffix);
        if (!extract(index, i, tmp)) {
            return null; // corrupt or unusual entry: fall back to inflating in memory
        }
        try {
            if (repack(index, tmp, size, packed, tmpSuffix)) {
                return FileByteSource.open(packed);
            }
            install(tmp, file, p -> Files.size(p) == size);
        } finally {
            Files.deleteIfExists(tmp);
        }
        return FileByteSource.open(file);
    }

    /** File name suffix of repacked nested archives. */
    static final String PACKED_SUFFIX = ".packed.jar";

    /**
     * Replaces the plain extraction {@code raw} with a compact copy at {@code packed} when the
     * archive is big and mostly uncompressed. False (plain extraction kept) when it isn't worth it
     * or anything goes wrong.
     */
    private boolean repack(ZipIndex outer, Path raw, long size, Path packed, String tmpSuffix) throws IOException {
        if (size < repackMinSize) {
            return false;
        }
        Path tmp = dir.resolve(packed.getFileName() + tmpSuffix);
        try (FileByteSource src = FileByteSource.open(raw)) {
            ZipIndex inner = ZipIndex.read(src, outer.limits());
            if (!NestedRepacker.worthRepacking(inner, size)) {
                return false;
            }
            NestedRepacker.repack(inner, tmp);
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(tmp);
            return false; // not a readable ZIP, odd content or no space: keep the plain extraction
        }
        try {
            install(tmp, packed, Files::isRegularFile);
        } finally {
            Files.deleteIfExists(tmp);
        }
        return true;
    }

    private interface Check {
        boolean ok(Path p) throws IOException;
    }

    /** Moves a finished temp file into place atomically; if another process got there first, keeps theirs. */
    private static void install(Path tmp, Path target, Check valid) throws IOException {
        try {
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (FileAlreadyExistsException | AtomicMoveNotSupportedException e) {
            // Another thread or process extracted it first, or no atomic move here: use what is there.
            if (!Files.isRegularFile(target) || !valid.ok(target)) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            if (!(Files.isRegularFile(target) && valid.ok(target))) {
                throw e;
            }
        }
    }

    /**
     * Extracts entry {@code i} to a temporary file that is deleted when the returned source is
     * closed. For nested archives too big to inflate into memory when there is no disk cache.
     */
    static ByteSource extractTemporary(ZipIndex index, int i) throws IOException {
        Path tmp = Files.createTempFile("javalens-nested-", ".jar");
        try {
            if (!extract(index, i, tmp)) {
                throw new java.util.zip.ZipException("Corrupt nested archive " + index.name(i) + " (size or CRC mismatch)");
            }
            return FileByteSource.openTemporary(tmp);
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(tmp);
            throw e;
        }
    }

    /** Disk space left free after an extraction, so a big archive never fills the drive. */
    private static final long DISK_RESERVE = 256L << 20;

    /**
     * Streams entry {@code i} to {@code target}; true when the size and CRC-32 match the central
     * directory. Deletes {@code target} on failure or mismatch.
     */
    private static boolean extract(ZipIndex index, int i, Path target) throws IOException {
        long size = index.uncompressedSize(i);
        Path parent = target.toAbsolutePath().getParent();
        long free = Files.getFileStore(parent).getUsableSpace();
        if (free < size + DISK_RESERVE) {
            throw new IOException("Not enough free disk space to extract " + index.name(i) + ": needs "
                    + mb(size) + " in " + parent + ", " + mb(free) + " free");
        }
        CRC32 crc = new CRC32();
        long written = 0;
        try (InputStream in = index.openStream(i); OutputStream out = Files.newOutputStream(target)) {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                crc.update(buf, 0, n);
                written += n;
                if (written > size) {
                    break; // never trust a central directory blindly
                }
            }
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(target);
            throw e;
        }
        if (written != size || (int) crc.getValue() != index.crc(i)) {
            Files.deleteIfExists(target);
            return false;
        }
        return true;
    }

    private static String mb(long bytes) {
        return (bytes + (1 << 19)) / (1 << 20) + " MB";
    }

    static String key(ZipIndex index, int i) {
        String id = index.name(i) + '|' + index.crc(i) + '|' + index.compressedSize(i) + '|' + index.uncompressedSize(i);
        String hex = Long.toHexString(LongHashFunction.xx().hashBytes(id.getBytes(StandardCharsets.UTF_8)));
        String base = index.name(i);
        base = base.substring(base.lastIndexOf('/') + 1).replaceAll("[^A-Za-z0-9._-]", "_");
        if (base.endsWith(".jar") || base.endsWith(".war") || base.endsWith(".zip")) {
            base = base.substring(0, base.length() - 4); // fixed list: changing it would orphan cached files
        }
        if (base.length() > 60) {
            base = base.substring(0, 60);
        }
        return base + "-" + "0".repeat(16 - hex.length()) + hex;
    }

    private static void touch(Path file) {
        try {
            Files.setLastModifiedTime(file, FileTime.fromMillis(System.currentTimeMillis()));
        } catch (IOException ignored) {
            // only affects cleanup order
        }
    }
}

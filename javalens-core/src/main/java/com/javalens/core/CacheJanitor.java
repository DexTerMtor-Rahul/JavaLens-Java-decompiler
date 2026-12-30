package com.javalens.core;

import com.javalens.index.Segment;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Keeps the cache folders ({@code index/}, {@code nested/}, {@code decompiled/}) under the size
 * limit from Settings › Storage. Files are removed least recently used first, by modification
 * time: every cache touches a file when it reuses it. Files used since this session started are
 * never removed, and files the OS refuses to delete (on Windows, index segments memory-mapped by
 * the open workspace) are skipped and retried next time.
 *
 * <p>It also removes what no current version reads: index segments of older formats, abandoned
 * temp files, and the cache folders that older versions kept directly in {@code ~/.javalens}.
 */
public final class CacheJanitor {
    private static final long TEMP_GRACE_MILLIS = 60L * 60 * 1000;

    private final JavaLensHome home;
    private final long sessionStart;

    public CacheJanitor(JavaLensHome home, long sessionStart) {
        this.home = home;
        this.sessionStart = sessionStart;
    }

    /** Bytes per cache folder. */
    public record Usage(long index, long nested, long decompiled) {
        public long total() {
            return index + nested + decompiled;
        }
    }

    /** What a cleanup did. */
    public record Result(long bytesFreed, int filesDeleted, int filesKept) {
    }

    public Usage usage() {
        return new Usage(size(home.indexDir()), size(home.nestedDir()), size(home.decompiledDir()));
    }

    /** Removes stale files, then trims to {@code limitBytes}. */
    public Result run(long limitBytes) {
        Result stale = removeStale();
        Result trim = trim(limitBytes);
        return new Result(stale.bytesFreed() + trim.bytesFreed(), stale.filesDeleted() + trim.filesDeleted(),
                trim.filesKept());
    }

    /** Old index formats, temp files older than an hour, and the legacy folders in the home. */
    public Result removeStale() {
        long freed = 0;
        int deleted = 0;
        String current = "v" + Segment.FORMAT_VERSION + "-";
        long now = System.currentTimeMillis();
        for (CacheFile f : list(home.indexDir())) {
            String n = f.path().getFileName().toString();
            boolean oldFormat = n.endsWith(".seg") && !n.startsWith(current);
            if ((oldFormat || isTemp(n) && now - f.modified() > TEMP_GRACE_MILLIS) && delete(f.path())) {
                freed += f.size();
                deleted++;
            }
        }
        for (Path dir : List.of(home.nestedDir(), home.decompiledDir())) {
            for (CacheFile f : list(dir)) {
                if (isTemp(f.path().getFileName().toString()) && now - f.modified() > TEMP_GRACE_MILLIS && delete(f.path())) {
                    freed += f.size();
                    deleted++;
                }
            }
        }
        for (Path legacy : List.of(home.legacyIndexDir(), home.legacyDecompiledDir())) {
            if (isLegacy(legacy)) {
                for (CacheFile f : list(legacy)) {
                    if (delete(f.path())) {
                        freed += f.size();
                        deleted++;
                    }
                }
                deleteEmptyDirs(legacy);
                delete(legacy);
            }
        }
        return new Result(freed, deleted, 0);
    }

    /** A legacy folder is only removed when it is not one of the folders in use now. */
    private boolean isLegacy(Path legacy) {
        Path l = legacy.toAbsolutePath().normalize();
        Path cache = home.cacheRoot().toAbsolutePath().normalize();
        return Files.isDirectory(l) && !l.startsWith(cache) && !cache.startsWith(l);
    }

    /** Deletes least recently used files until the caches total at most {@code limitBytes}. */
    public Result trim(long limitBytes) {
        List<CacheFile> all = new ArrayList<>();
        for (Path dir : List.of(home.indexDir(), home.nestedDir(), home.decompiledDir())) {
            all.addAll(list(dir));
        }
        long total = all.stream().mapToLong(CacheFile::size).sum();
        if (total <= limitBytes) {
            return new Result(0, 0, 0);
        }
        all.sort(Comparator.comparingLong(CacheFile::modified));
        long freed = 0;
        int deleted = 0;
        int kept = 0;
        for (CacheFile f : all) {
            if (total - freed <= limitBytes) {
                break;
            }
            if (f.modified() >= sessionStart) {
                kept++; // used by this session
                continue;
            }
            if (delete(f.path())) {
                freed += f.size();
                deleted++;
            } else {
                kept++;
            }
        }
        deleteEmptyDirs(home.decompiledDir());
        return new Result(freed, deleted, kept);
    }

    /** Deletes every cache file that can be deleted now (Settings › Storage › Clear caches). */
    public Result clear() {
        long freed = 0;
        int deleted = 0;
        int kept = 0;
        for (Path dir : List.of(home.indexDir(), home.nestedDir(), home.decompiledDir())) {
            for (CacheFile f : list(dir)) {
                if (delete(f.path())) {
                    freed += f.size();
                    deleted++;
                } else {
                    kept++;
                }
            }
            deleteEmptyDirs(dir);
        }
        return new Result(freed, deleted, kept);
    }

    // ------------------------------------------------------------------ files

    private record CacheFile(Path path, long size, long modified) {
    }

    private static boolean isTemp(String name) {
        return name.contains(".tmp");
    }

    private static List<CacheFile> list(Path dir) {
        List<CacheFile> out = new ArrayList<>();
        if (dir == null || !Files.isDirectory(dir)) {
            return out;
        }
        try {
            Files.walkFileTree(dir, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (attrs.isRegularFile()) {
                        out.add(new CacheFile(file, attrs.size(), attrs.lastModifiedTime().toMillis()));
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            // a partial listing is fine for a cleanup
        }
        return out;
    }

    static long size(Path dir) {
        return list(dir).stream().mapToLong(CacheFile::size).sum();
    }

    private static boolean delete(Path p) {
        try {
            Files.deleteIfExists(p);
            return true;
        } catch (IOException | SecurityException e) {
            return false; // in use (memory-mapped or open): retried next time
        }
    }

    /** Removes empty sub-folders (the decompiled cache shards files into two-letter folders). */
    private static void deleteEmptyDirs(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) {
            return;
        }
        try (Stream<Path> s = Files.walk(dir)) {
            s.sorted(Comparator.reverseOrder()).filter(p -> !p.equals(dir) && Files.isDirectory(p)).forEach(p -> {
                try (Stream<Path> children = Files.list(p)) {
                    if (children.findAny().isEmpty()) {
                        Files.deleteIfExists(p);
                    }
                } catch (IOException e) {
                    // not empty or in use
                }
            });
        } catch (IOException e) {
            // best effort
        }
    }
}

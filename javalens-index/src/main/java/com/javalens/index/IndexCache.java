package com.javalens.index;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

/**
 * On-disk store of index segments, keyed by archive content hash. The same library opened in
 * any workspace reuses one segment file.
 */
public final class IndexCache {
    private final Path dir;

    public IndexCache(Path dir) {
        this.dir = dir;
    }

    /** {@code ~/.javalens/index}. */
    public static IndexCache defaultCache() {
        return new IndexCache(Path.of(System.getProperty("user.home"), ".javalens", "index"));
    }

    /** A cache that never stores anything. */
    public static IndexCache disabled() {
        return new IndexCache(null);
    }

    public boolean enabled() {
        return dir != null;
    }

    public Path dir() {
        return dir;
    }

    Path fileFor(long contentHash) {
        return dir.resolve("v" + Segment.FORMAT_VERSION + "-" + Long.toHexString(contentHash) + ".seg");
    }

    /** Cached segment for {@code contentHash}, or null. Corrupt or outdated files are deleted. */
    public Segment load(long contentHash) {
        if (dir == null) {
            return null;
        }
        Path f = fileFor(contentHash);
        if (!Files.isRegularFile(f)) {
            return null;
        }
        try {
            touch(f);
            Segment s = SegmentIO.read(f);
            return s.contentHash() == contentHash ? s : null;
        } catch (IOException e) {
            try {
                Files.deleteIfExists(f);
            } catch (IOException ignored) {
                // best effort
            }
            return null;
        }
    }

    /** Marks a file as recently used, for the least-recently-used cache cleanup. */
    private static void touch(Path f) {
        try {
            Files.setLastModifiedTime(f, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()));
        } catch (IOException e) {
            // best effort
        }
    }

    public void store(Segment segment) {
        if (dir == null) {
            return;
        }
        try {
            SegmentIO.write(segment, fileFor(segment.contentHash()));
        } catch (IOException e) {
            // A failed cache write only costs a re-index next time.
        }
    }

    /** Deletes every cached segment. */
    public void clear() throws IOException {
        if (dir == null || !Files.isDirectory(dir)) {
            return;
        }
        try (Stream<Path> s = Files.list(dir)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                if (p.getFileName().toString().endsWith(".seg")) {
                    try {
                        Files.deleteIfExists(p);
                    } catch (IOException e) {
                        // Still memory-mapped by an open workspace (Windows locks mapped files); it is rewritten later.
                    }
                }
            }
        }
    }

    /** Total bytes of cached segments. */
    public long sizeOnDisk() {
        if (dir == null || !Files.isDirectory(dir)) {
            return 0;
        }
        try (Stream<Path> s = Files.list(dir)) {
            return s.mapToLong(p -> {
                try {
                    return Files.size(p);
                } catch (IOException e) {
                    return 0;
                }
            }).sum();
        } catch (IOException e) {
            return 0;
        }
    }
}

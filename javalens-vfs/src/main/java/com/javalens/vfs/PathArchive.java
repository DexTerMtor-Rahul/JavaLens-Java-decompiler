package com.javalens.vfs;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.ArchiveFormat;
import com.javalens.api.vfs.ByteSource;
import com.javalens.api.vfs.Entry;
import com.javalens.api.vfs.EntryKind;
import net.openhft.hashing.LongHashFunction;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * An archive backed by a {@link java.nio.file} tree: a folder on disk, or the JDK runtime
 * image through the {@code jrt:/} file system. Children are listed lazily.
 */
class PathArchive implements Archive {
    private static final Comparator<Entry> ORDER = Comparator
            .comparing((Entry e) -> e.isDirectory() ? 0 : 1)
            .thenComparing(Entry::name, String.CASE_INSENSITIVE_ORDER);

    protected final Vfs vfs;
    private final String name;
    private final String location;
    private final ArchiveFormat format;
    protected final Path rootPath;
    private final PathEntry root;
    private final FileSystem ownedFs;
    private volatile List<String> classRoots;
    private final Map<String, Archive> nested = new ConcurrentHashMap<>();
    private volatile Long hash;
    private volatile List<Entry> all;

    PathArchive(Vfs vfs, String name, String location, ArchiveFormat format, Path rootPath, List<String> classRoots,
                FileSystem ownedFs) {
        this.vfs = vfs;
        this.name = name;
        this.location = location;
        this.format = format;
        this.rootPath = rootPath;
        this.classRoots = classRoots;
        this.ownedFs = ownedFs;
        this.root = new PathEntry(this, null, rootPath, "", "", EntryKind.DIRECTORY);
    }

    void setClassRoots(List<String> roots) {
        this.classRoots = List.copyOf(roots);
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public String location() {
        return location;
    }

    @Override
    public ArchiveFormat format() {
        return format;
    }

    @Override
    public Entry root() {
        return root;
    }

    @Override
    public Archive parent() {
        return null;
    }

    @Override
    public Entry entryInParent() {
        return null;
    }

    @Override
    public long contentHash() {
        Long h = hash;
        if (h == null) {
            long acc = 0;
            for (Entry e : allEntries()) {
                acc = acc * 31 + LongHashFunction.xx().hashChars(e.path()) + e.size() * 17;
                if (e instanceof PathEntry pe && !pe.isDirectory()) {
                    try {
                        acc += Files.getLastModifiedTime(pe.file).toMillis();
                    } catch (IOException ignored) {
                        // unreadable files only affect the fingerprint
                    }
                }
            }
            hash = h = acc;
        }
        return h;
    }

    @Override
    public long size() {
        long s = 0;
        for (Entry e : allEntries()) {
            if (!e.isDirectory()) {
                s += Math.max(0, e.size());
            }
        }
        return s;
    }

    @Override
    public long lastModified() {
        try {
            return Files.getLastModifiedTime(rootPath).toMillis();
        } catch (IOException e) {
            return 0;
        }
    }

    @Override
    public List<String> classRoots() {
        return classRoots;
    }

    @Override
    public Optional<Entry> find(String path) {
        String p = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        if (p.isEmpty()) {
            return Optional.of(root);
        }
        Entry cur = root;
        for (String seg : p.split("/")) {
            Entry next = null;
            for (Entry c : cur.children()) {
                if (c.name().equals(seg)) {
                    next = c;
                    break;
                }
            }
            if (next == null) {
                return Optional.empty();
            }
            cur = next;
        }
        return Optional.of(cur);
    }

    @Override
    public Archive openNested(Entry entry) throws IOException {
        if (entry.archive() != this || entry.kind() != EntryKind.ARCHIVE) {
            throw new IllegalArgumentException("Not a nested archive: " + entry.path());
        }
        Archive a = nested.get(entry.path());
        if (a == null) {
            synchronized (nested) {
                a = nested.get(entry.path());
                if (a == null) {
                    Path file = ((PathEntry) entry).file;
                    a = vfs.mount(entry.name(), file.toString(), FileByteSource.open(file), this, entry,
                            Files.getLastModifiedTime(file).toMillis());
                    nested.put(entry.path(), a);
                }
            }
        }
        return a;
    }

    @Override
    public List<Entry> allEntries() {
        List<Entry> a = all;
        if (a == null) {
            List<Entry> out = new ArrayList<>();
            // A folder can be a drive root or contain a junction loop: bound the walk.
            collect(root, out, format == ArchiveFormat.DIRECTORY ? vfs.directoryDepth() : Integer.MAX_VALUE);
            all = a = Collections.unmodifiableList(out);
        }
        return a;
    }

    private static void collect(Entry e, List<Entry> out, int depthLeft) {
        for (Entry c : e.children()) {
            out.add(c);
            if (c.isDirectory() && depthLeft > 1) {
                collect(c, out, depthLeft - 1);
            }
        }
    }

    @Override
    public void close() throws IOException {
        for (Archive a : nested.values()) {
            a.close();
        }
        nested.clear();
        if (ownedFs != null) {
            ownedFs.close();
        }
    }

    @Override
    public String toString() {
        return location;
    }

    static final class PathEntry implements Entry {
        private final PathArchive owner;
        private final PathEntry parent;
        final Path file;
        private final String name;
        private final String path;
        private final EntryKind kind;
        private volatile List<Entry> children;

        PathEntry(PathArchive owner, PathEntry parent, Path file, String name, String path, EntryKind kind) {
            this.owner = owner;
            this.parent = parent;
            this.file = file;
            this.name = name;
            this.path = path;
            this.kind = kind;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public String path() {
            return path;
        }

        @Override
        public EntryKind kind() {
            return kind;
        }

        @Override
        public long size() {
            if (kind == EntryKind.DIRECTORY) {
                return -1;
            }
            try {
                return Files.size(file);
            } catch (IOException e) {
                return -1;
            }
        }

        @Override
        public Archive archive() {
            return owner;
        }

        @Override
        public Entry parent() {
            return parent;
        }

        @Override
        public List<Entry> children() {
            if (kind != EntryKind.DIRECTORY) {
                return List.of();
            }
            List<Entry> c = children;
            if (c == null) {
                List<Entry> list = new ArrayList<>();
                try (Stream<Path> s = Files.list(file)) {
                    s.forEach(p -> {
                        String fn = p.getFileName().toString();
                        if (fn.endsWith("/")) {
                            fn = fn.substring(0, fn.length() - 1);
                        }
                        boolean dir = Files.isDirectory(p);
                        String childPath = path.isEmpty() ? fn : path + "/" + fn;
                        list.add(new PathEntry(owner, this, p, fn, childPath,
                                dir ? EntryKind.DIRECTORY : TreeArchive.kindOf(fn)));
                    });
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
                list.sort(ORDER);
                children = c = Collections.unmodifiableList(list);
            }
            return c;
        }

        @Override
        public ByteSource open() throws IOException {
            if (kind == EntryKind.DIRECTORY) {
                throw new IOException("Cannot open a directory: " + path);
            }
            if (file.getFileSystem() == java.nio.file.FileSystems.getDefault()) {
                long s = Files.size(file);
                if (s > 256 * 1024) {
                    return FileByteSource.open(file);
                }
            }
            return ByteSource.of(Files.readAllBytes(file));
        }

        @Override
        public String toString() {
            return owner.name() + "!/" + path;
        }
    }
}

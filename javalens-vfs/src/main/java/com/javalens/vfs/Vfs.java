package com.javalens.vfs;

import com.javalens.api.spi.ArchiveHandler;
import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.ArchiveFormat;
import com.javalens.api.vfs.ArchiveLayout;
import com.javalens.api.vfs.ArchiveProbe;
import com.javalens.api.vfs.ByteSource;
import com.javalens.api.vfs.Entry;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.zip.ZipException;

/**
 * Entry point of the archive virtual file system: opens any supported file or folder as an
 * {@link Archive}, detecting the format by content. Nested archives are mounted on demand
 * through {@link Archive#openNested(Entry)}, reading STORED entries in place and inflating
 * DEFLATED ones once into memory; nothing is extracted to disk.
 */
public final class Vfs {

    private final List<ArchiveHandler> handlers;
    private final VfsLimits limits;
    /** How many folder levels below an opened directory are scanned for indexing (JD-GUI uses 15). */
    private volatile int directoryDepth = DEFAULT_DIRECTORY_DEPTH;
    public static final int DEFAULT_DIRECTORY_DEPTH = 15;
    private final NestedArchiveCache nestedCache;

    public Vfs() {
        this(VfsLimits.DEFAULT, Vfs.class.getClassLoader());
    }

    public Vfs(VfsLimits limits, ClassLoader pluginLoader) {
        this(limits, pluginLoader, (NestedArchiveCache) null);
    }

    /**
     * @param nestedCacheDir where compressed nested archives are extracted once, or null to keep
     *                       them in memory
     */
    public Vfs(VfsLimits limits, ClassLoader pluginLoader, Path nestedCacheDir) {
        this(limits, pluginLoader, nestedCacheDir == null ? null : new NestedArchiveCache(nestedCacheDir));
    }

    Vfs(VfsLimits limits, ClassLoader pluginLoader, NestedArchiveCache nestedCache) {
        this.limits = limits;
        this.nestedCache = nestedCache;
        List<ArchiveHandler> hs = new ArrayList<>();
        ServiceLoader.load(ArchiveHandler.class, pluginLoader).forEach(hs::add);
        if (hs.isEmpty()) {
            hs.add(new BuiltinArchiveHandlers.Zip());
        }
        hs.sort(Comparator.comparingInt(ArchiveHandler::priority).reversed());
        this.handlers = List.copyOf(hs);
    }

    /** Scan depth for opened folders; deeper files still show in the tree when expanded. */
    public void setDirectoryDepth(int depth) {
        this.directoryDepth = Math.max(1, Math.min(depth, 256));
    }

    public int directoryDepth() {
        return directoryDepth;
    }

    public VfsLimits limits() {
        return limits;
    }

    /** The disk cache for nested archives, or null when they are kept in memory. */
    public NestedArchiveCache nestedCache() {
        return nestedCache;
    }

    public List<ArchiveHandler> handlers() {
        return handlers;
    }

    /** Opens a file (any archive, a class file, a JDK {@code lib/modules} image) or a folder. */
    public Archive open(Path path) throws IOException {
        Path p = path.toAbsolutePath().normalize();
        if (Files.isDirectory(p)) {
            if (Files.exists(p.resolve("lib/modules")) && Files.exists(p.resolve("release"))) {
                return JrtArchive.of(this, p);
            }
            return openDirectory(p);
        }
        byte[] header = readHeader(p);
        if (ClassNames.isClassFile(header)) {
            return new ClassFileArchive(this, p);
        }
        if (isJimage(header) && p.getParent() != null && p.getParent().getParent() != null) {
            return JrtArchive.of(this, p.getParent().getParent());
        }
        FileByteSource src = FileByteSource.open(p);
        try {
            return mount(p.getFileName().toString(), p.toString(), src, null, null,
                    Files.getLastModifiedTime(p).toMillis());
        } catch (java.util.zip.ZipException e) {
            src.close();
            if (looksLikeZip(header)) {
                throw e; // a damaged archive: say so rather than showing its bytes
            }
            return new SingleFileArchive(this, p); // a .java source, a log, an XML file…
        } catch (IOException | RuntimeException e) {
            src.close();
            throw e;
        }
    }

    /** ZIP local-header, empty-archive or spanned signatures at the start of the file. */
    static boolean looksLikeZip(byte[] h) {
        return h.length >= 4 && h[0] == 'P' && h[1] == 'K' && (h[2] == 3 || h[2] == 5 || h[2] == 7)
                && (h[3] == 4 || h[3] == 6 || h[3] == 8);
    }

    /** The runtime image of the JVM JavaLens runs on. */
    public Archive openCurrentRuntime() {
        return JrtArchive.current(this);
    }

    private Archive openDirectory(Path dir) {
        List<String> roots = new ArrayList<>();
        roots.add("");
        for (String r : List.of("WEB-INF/classes/", "BOOT-INF/classes/", "target/classes/", "build/classes/java/main/")) {
            if (Files.isDirectory(dir.resolve(r))) {
                roots.add(r);
            }
        }
        return new PathArchive(this, dir.getFileName() == null ? dir.toString() : dir.getFileName().toString(),
                dir.toString(), ArchiveFormat.DIRECTORY, dir, roots, null);
    }

    /** Mounts ZIP-based data as an archive; used for top-level files and for nested entries. */
    Archive mount(String name, String location, ByteSource source, Archive parent, Entry entryInParent,
                  long lastModified) throws IOException {
        int depth = parent == null ? 0 : parent.depth() + 1;
        if (depth > limits.maxDepth()) {
            throw new IOException("Archive nesting deeper than " + limits.maxDepth() + ": " + location);
        }
        byte[] header = source.readBytes(0, (int) Math.min(16, source.size()));
        if (ClassNames.isClassFile(header)) {
            throw new ZipException(name + " is a class file, not an archive");
        }
        ZipIndex index = ZipIndex.read(source, limits);
        ZipArchive archive = new ZipArchive(this, name, location, source, index, parent, entryInParent, lastModified);
        ArchiveLayout layout = classify(name, header, archive);
        archive.setLayout(layout.format(), layout.classRoots());
        return archive;
    }

    private ArchiveLayout classify(String fileName, byte[] header, ZipArchive archive) {
        ZipIndex idx = archive.index();
        Set<String> names = new HashSet<>(idx.size() * 2);
        for (int i = 0; i < idx.size(); i++) {
            names.add(idx.name(i));
        }
        ArchiveProbe probe = new ArchiveProbe() {
            @Override
            public String fileName() {
                return fileName;
            }

            @Override
            public Collection<String> entryNames() {
                return names;
            }

            @Override
            public boolean hasEntry(String path) {
                return names.contains(path);
            }

            @Override
            public boolean hasPrefix(String prefix) {
                return archive.find(prefix).isPresent();
            }

            @Override
            public byte[] header() {
                return header.clone();
            }
        };
        for (ArchiveHandler h : handlers) {
            var layout = h.detect(probe);
            if (layout.isPresent()) {
                return layout.get();
            }
        }
        return ArchiveLayout.of(ArchiveFormat.ZIP, "");
    }

    private static byte[] readHeader(Path p) throws IOException {
        try (var in = Files.newInputStream(p)) {
            return in.readNBytes(16);
        }
    }

    private static boolean isJimage(byte[] h) {
        // jimage magic 0xCAFEDADA, little endian on disk.
        return h.length >= 4 && (h[0] & 0xFF) == 0xDA && (h[1] & 0xFF) == 0xDA && (h[2] & 0xFF) == 0xFE
                && (h[3] & 0xFF) == 0xCA;
    }
}

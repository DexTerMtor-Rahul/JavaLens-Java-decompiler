package com.javalens.core;

import java.nio.file.Path;

/**
 * JavaLens folders. Settings and plugins live in {@code ~/.javalens} (override with the system
 * property {@code javalens.home}); caches live under a cache root, by default
 * {@code ~/.javalens/cache}, movable in Settings › Storage:
 * <pre>
 *   cache/index       index segments (memory-mapped)
 *   cache/nested      compressed nested archives extracted once
 *   cache/decompiled  decompiled sources
 * </pre>
 */
public final class JavaLensHome {
    private final Path root;
    private final Path cacheRoot;

    public JavaLensHome(Path root) {
        this(root, root.resolve("cache"));
    }

    public JavaLensHome(Path root, Path cacheRoot) {
        this.root = root;
        this.cacheRoot = cacheRoot;
    }

    public static JavaLensHome defaultHome() {
        String p = System.getProperty("javalens.home");
        return new JavaLensHome(p != null ? Path.of(p) : Path.of(System.getProperty("user.home"), ".javalens"));
    }

    /** The same home with caches under {@code cacheRoot}. */
    public JavaLensHome withCacheRoot(Path cacheRoot) {
        return new JavaLensHome(root, cacheRoot);
    }

    public Path root() {
        return root;
    }

    public Path cacheRoot() {
        return cacheRoot;
    }

    public Path indexDir() {
        return cacheRoot.resolve("index");
    }

    public Path nestedDir() {
        return cacheRoot.resolve("nested");
    }

    public Path decompiledDir() {
        return cacheRoot.resolve("decompiled");
    }

    /** Cache folders of earlier versions (directly under the home), removed by the cache cleanup. */
    public Path legacyIndexDir() {
        return root.resolve("index");
    }

    public Path legacyDecompiledDir() {
        return root.resolve("decompiled");
    }

    public Path pluginsDir() {
        return root.resolve("plugins");
    }

    public Path sourcesDir() {
        return root.resolve("sources");
    }

    public Path settingsFile() {
        return root.resolve("settings.json");
    }

    public Path bookmarksFile() {
        return root.resolve("bookmarks.json");
    }
}

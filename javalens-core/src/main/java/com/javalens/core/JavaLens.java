package com.javalens.core;

import com.javalens.core.nav.SymbolResolver;
import com.javalens.decompiler.DecompileCache;
import com.javalens.decompiler.DecompileService;
import com.javalens.decompiler.EngineRegistry;
import com.javalens.index.IndexCache;
import com.javalens.index.Indexer;
import com.javalens.vfs.Vfs;
import com.javalens.vfs.VfsLimits;

/**
 * The application services behind every front end (desktop app, CLI): workspace, search,
 * navigation, decompilation and export. Front ends hold no logic of their own.
 */
public final class JavaLens implements AutoCloseable {
    private final JavaLensHome home;
    private final Settings settings;
    private final PluginLoader plugins;
    private final Vfs vfs;
    private final Indexer indexer;
    private final DecompileService decompiler;
    private final TaskScheduler scheduler;
    private final Workspace workspace;
    private final SourceService sources;
    private final UsageService usages;
    private final ExportService export;
    private final OriginalSources originalSources;
    private final SymbolResolver resolver;
    private final CacheJanitor janitor;
    private final java.util.concurrent.atomic.AtomicBoolean janitorRunning = new java.util.concurrent.atomic.AtomicBoolean();

    public JavaLens(JavaLensHome baseHome, boolean persistentCaches) {
        this.settings = Settings.load(baseHome.settingsFile());
        // Caches go under the cache root: ~/.javalens/cache, or the folder chosen in Settings › Storage.
        this.home = settings.cacheDir == null || settings.cacheDir.isBlank() ? baseHome
                : baseHome.withCacheRoot(java.nio.file.Path.of(settings.cacheDir));
        JavaLensHome home = this.home;
        this.plugins = new PluginLoader(home.pluginsDir(), JavaLens.class.getClassLoader());
        this.vfs = new Vfs(VfsLimits.DEFAULT, plugins.classLoader(), persistentCaches ? home.nestedDir() : null);
        this.indexer = new Indexer(persistentCaches ? new IndexCache(home.indexDir()) : IndexCache.disabled());
        this.decompiler = new DecompileService(new EngineRegistry(plugins.classLoader()),
                persistentCaches ? new DecompileCache(home.decompiledDir(), 16L << 20) : DecompileCache.memoryOnly(),
                settings.decompileBudgetMillis, Math.max(2, Runtime.getRuntime().availableProcessors() / 2));
        applySettings();
        this.scheduler = new TaskScheduler();
        this.workspace = new Workspace(this);
        this.sources = new SourceService(this);
        this.usages = new UsageService(this);
        this.export = new ExportService(this);
        this.originalSources = new OriginalSources(this);
        this.resolver = new SymbolResolver(workspace);
        if (decompiler.registry().byId(settings.engine).isEmpty() && decompiler.registry().defaultEngine() != null) {
            settings.engine = decompiler.registry().defaultEngine().id();
        }
        this.janitor = persistentCaches ? new CacheJanitor(home, System.currentTimeMillis()) : null;
        trimCachesInBackground();
    }

    /** The cache cleanup, or null when caches are not persistent. */
    public CacheJanitor cacheJanitor() {
        return janitor;
    }

    /** Removes stale cache files and trims the caches to the size limit, on a background thread. */
    public void trimCachesInBackground() {
        if (janitor == null || !janitorRunning.compareAndSet(false, true)) {
            return;
        }
        Thread.ofVirtual().name("javalens-cache-cleanup").start(() -> {
            try {
                janitor.run(Math.max(64, settings.cacheLimitMb) * 1024L * 1024L);
            } catch (RuntimeException e) {
                // cleanup is best effort
            } finally {
                janitorRunning.set(false);
            }
        });
    }

    public static JavaLens createDefault() {
        return new JavaLens(JavaLensHome.defaultHome(), true);
    }

    public JavaLensHome home() {
        return home;
    }

    public Settings settings() {
        return settings;
    }

    public void saveSettings() {
        settings.save(home.settingsFile());
    }

    /** Tells the parts that keep a copy of a setting about its present value. */
    public void applySettings() {
        com.javalens.api.vfs.ArchiveExtensions.setExtra(settings.extraArchiveExtensions);
        vfs.setDirectoryDepth(settings.directoryDepth);
        decompiler.setBudgetMillis(settings.decompileBudgetMillis);
    }

    public PluginLoader plugins() {
        return plugins;
    }

    public Vfs vfs() {
        return vfs;
    }

    public Indexer indexer() {
        return indexer;
    }

    public DecompileService decompiler() {
        return decompiler;
    }

    public EngineRegistry engines() {
        return decompiler.registry();
    }

    public TaskScheduler scheduler() {
        return scheduler;
    }

    public Workspace workspace() {
        return workspace;
    }

    public SourceService sources() {
        return sources;
    }

    public UsageService usages() {
        return usages;
    }

    /** Original .java sources: open archives and (when enabled) Maven downloads. */
    public OriginalSources originalSources() {
        return originalSources;
    }

    public ExportService export() {
        return export;
    }

    public SymbolResolver resolver() {
        return resolver;
    }

    @Override
    public void close() {
        workspace.close();
        scheduler.close();
        decompiler.close();
        indexer.shutdown();
    }
}

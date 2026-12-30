package com.javalens.search;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Searches JAR / WAR / EAR files (with nested archives), exploded directories,
 * and single files.
 *
 * <h3>Pipeline</h3>
 * <pre>
 *  ArchiveWalker (caller thread, streams entries)
 *        |  bounded hand-off (Semaphore = back-pressure, caps memory)
 *        v
 *  Worker pool (N threads, one per core)
 *     .class  -> [1] constant-pool pre-filter (microseconds)
 *                     no match -> skip, never decompiled
 *                -> [2] decompile (cached by SHA-256 of bytes)
 *                -> [3] Horspool / Aho-Corasick / regex over source -> hits
 *     text    -> [3] directly
 * </pre>
 *
 * <p>Thread-safety: {@code onHit} is called from worker threads; make it
 * thread-safe (e.g. queue hits and publish to the UI thread).
 */
public final class SearchEngine implements AutoCloseable {

    private static final Set<String> TEXT_EXTENSIONS = new HashSet<>(Arrays.asList(
            "java", "js", "ts", "jsx", "json", "txt", "xml", "xsd", "wsdl", "xsl", "xslt",
            "properties", "jsp", "jspx", "jspf", "tag", "tld", "html", "htm", "xhtml", "css",
            "yml", "yaml", "sql", "mf", "sh", "bat", "cmd", "conf", "cfg", "ini", "csv", "md",
            "kt", "groovy", "scala", "ftl", "vm", "jrxml", "log"));

    private final Decompiler decompiler;
    private final DecompileCache cache;
    private final ExecutorService pool;
    private final int threads;
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private volatile long maxEntryBytes = 64L * 1024 * 1024;
    private volatile int maxArchiveDepth = 5;

    /** Uses one worker per CPU core and caches up to 20,000 decompiled classes. */
    public SearchEngine(Decompiler decompiler) {
        this(decompiler, Runtime.getRuntime().availableProcessors(), 20_000);
    }

    public SearchEngine(Decompiler decompiler, int threads, int cacheSize) {
        this.decompiler = decompiler;
        this.threads = Math.max(1, threads);
        this.cache = new DecompileCache(cacheSize);
        final AtomicInteger n = new AtomicInteger();
        this.pool = Executors.newFixedThreadPool(this.threads, r -> {
            Thread t = new Thread(r, "javalens-search-" + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
    }

    public void setMaxEntryBytes(long bytes) { this.maxEntryBytes = bytes; }
    public void setMaxArchiveDepth(int depth) { this.maxArchiveDepth = depth; }
    public DecompileCache cache() { return cache; }

    /** Stops the running search (call from the UI "Stop" button). */
    public void cancel() {
        cancelled.set(true);
    }

    /** Runs a search and blocks until it finishes or is cancelled. */
    public SearchStats search(Path root, final SearchQuery q, final Consumer<SearchHit> onHit) throws Exception {
        final TextMatcher matcher = TextMatcher.forQuery(q);
        return run(root, (path, bytes, stats) -> scanEntry(path, bytes, q, matcher, onHit, stats));
    }

    /**
     * Decompiles everything once and builds a trigram index, so later searches over
     * the same archive take milliseconds. Use this when the user opens an archive
     * and is likely to search it many times.
     */
    public TrigramIndex buildIndex(Path root) throws Exception {
        final TrigramIndex index = new TrigramIndex();
        run(root, (path, bytes, stats) -> {
            if (isClass(path)) {
                stats.classesSeen.increment();
                String src = decompileOrSymbols(path, bytes, stats);
                if (src != null) {
                    index.add(path, src, SearchHit.Kind.SOURCE);
                }
            } else if (!looksBinary(bytes)) {
                index.add(path, new String(bytes, StandardCharsets.UTF_8), SearchHit.Kind.TEXT);
            }
        });
        return index;
    }

    // ------------------------------------------------------------------ internals

    @FunctionalInterface
    private interface EntryTask {
        void run(String path, byte[] bytes, SearchStats stats) throws Exception;
    }

    private SearchStats run(Path root, final EntryTask task) throws Exception {
        cancelled.set(false);
        final long t0 = System.currentTimeMillis();
        final SearchStats stats = new SearchStats();
        final int maxInFlight = threads * 4;
        final Semaphore inFlight = new Semaphore(maxInFlight);
        ArchiveWalker walker = new ArchiveWalker(SearchEngine::isWanted, maxEntryBytes, maxArchiveDepth, cancelled);
        try {
            walker.walk(root, (path, bytes) -> {
                inFlight.acquire(); // back-pressure: the walker waits if workers fall behind
                try {
                    pool.execute(() -> {
                        try {
                            if (!cancelled.get()) {
                                stats.entriesScanned.increment();
                                task.run(path, bytes, stats);
                            }
                        } catch (Throwable t) {
                            stats.errors.add(path + ": " + t);
                        } finally {
                            inFlight.release();
                        }
                    });
                } catch (RejectedExecutionException e) {
                    inFlight.release();
                    throw e;
                }
            });
        } finally {
            inFlight.acquire(maxInFlight); // wait for all queued work to finish
            inFlight.release(maxInFlight);
            stats.elapsedMillis = System.currentTimeMillis() - t0;
        }
        return stats;
    }

    private void scanEntry(String path, byte[] bytes, SearchQuery q, TextMatcher matcher,
                           Consumer<SearchHit> onHit, SearchStats stats) {
        if (isClass(path)) {
            stats.classesSeen.increment();
            String symbols = null;
            if (q.scope() == SearchQuery.Scope.SYMBOLS_AND_STRINGS) {
                symbols = ConstantPoolScanner.symbolText(bytes);
                // Pre-filter ignores wholeWord on purpose: it must be a superset of real hits.
                if (symbols != null && !matcher.containsAny(symbols)) {
                    stats.classesSkippedByPrefilter.increment();
                    return;
                }
            }
            String src = decompileOrSymbols(path, bytes, stats);
            if (src == null) {
                return;
            }
            int n = emit(Hits.collect(path, src, SearchHit.Kind.SOURCE, q, matcher), onHit, stats);
            if (n == 0 && symbols != null) {
                // Matched the constant pool but not visible in source (e.g. inside a descriptor).
                emit(Hits.collect(path, symbols, SearchHit.Kind.BYTECODE, q, matcher), onHit, stats);
            }
        } else {
            if (looksBinary(bytes)) {
                return;
            }
            String text = new String(bytes, StandardCharsets.UTF_8);
            emit(Hits.collect(path, text, SearchHit.Kind.TEXT, q, matcher), onHit, stats);
        }
    }

    /** Decompiled source; falls back to constant-pool text if the decompiler fails. */
    private String decompileOrSymbols(String path, byte[] bytes, SearchStats stats) {
        try {
            String src = cache.getOrDecompile(path, bytes, decompiler);
            stats.classesDecompiled.increment();
            return src;
        } catch (Throwable t) {
            stats.errors.add(path + ": decompile failed: " + t);
            return ConstantPoolScanner.symbolText(bytes);
        }
    }

    private static int emit(List<SearchHit> hits, Consumer<SearchHit> onHit, SearchStats stats) {
        for (SearchHit h : hits) {
            onHit.accept(h);
        }
        stats.hits.add(hits.size());
        return hits.size();
    }

    static boolean isClass(String path) {
        return path.regionMatches(true, path.length() - 6, ".class", 0, 6);
    }

    static boolean isWanted(String name) {
        if (isClass(name)) {
            return true;
        }
        int slash = name.lastIndexOf('/');
        int dot = name.lastIndexOf('.');
        if (dot <= slash) {
            return false;
        }
        return TEXT_EXTENSIONS.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

    /** A NUL byte in the first 8 KB means binary (same heuristic as git and grep). */
    static boolean looksBinary(byte[] b) {
        int n = Math.min(b.length, 8192);
        for (int i = 0; i < n; i++) {
            if (b[i] == 0) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void close() {
        cancelled.set(true);
        pool.shutdownNow();
    }
}

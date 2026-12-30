package com.javalens.index;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.Entry;
import com.javalens.api.vfs.EntryKind;
import com.javalens.index.build.ClassIndexer;
import com.javalens.index.build.ClassRecord;
import com.javalens.index.build.ResourceRecord;
import com.javalens.index.build.SegmentBuilder;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/**
 * Indexes an archive and everything nested in it. Each archive gets its own segment, cached on
 * disk by content hash, so a shared library is indexed once per machine. Class files are parsed
 * in parallel (one ASM pass each, no decompilation); one builder per archive assembles the
 * segment.
 */
public final class Indexer {

    /** Progress callback; called from worker threads. */
    public interface Listener {
        /**
         * @param done entries processed, {@code total} entries to process, {@code current} archive name;
         *             both numbers are 0 while nested archives are being opened
         */
        void progress(int done, int total, String current);

        /** An archive's segment is ready (loaded from cache or built). */
        default void archiveIndexed(IndexedArchive archive, boolean fromCache, long millis) {
        }

        /** An entry or nested archive could not be read. */
        default void problem(String location, Exception e) {
        }

        Listener NONE = (d, t, c) -> {
        };
    }

    private final IndexCache cache;
    private final ForkJoinPool pool;

    public Indexer(IndexCache cache, int parallelism) {
        this.cache = cache;
        this.pool = new ForkJoinPool(Math.max(1, parallelism));
    }

    public Indexer(IndexCache cache) {
        this(cache, Runtime.getRuntime().availableProcessors());
    }

    public IndexCache cache() {
        return cache;
    }

    /** Indexes {@code root} and all nested archives; returns one entry per archive. */
    public List<IndexedArchive> index(Archive root, Listener listener, BooleanSupplier cancelled) {
        List<Archive> archives = new ArrayList<>();
        discover(root, archives, listener);
        return indexAll(archives, listener, cancelled);
    }

    /** Opens nested archives recursively, depth first. */
    public static void discover(Archive a, List<Archive> out, Listener listener) {
        discover(a, out, listener, () -> false);
    }

    /** The same, giving up between two archives when {@code cancelled} says so. */
    public static void discover(Archive a, List<Archive> out, Listener listener, BooleanSupplier cancelled) {
        out.add(a);
        for (Entry e : a.allEntries()) {
            if (cancelled.getAsBoolean()) {
                return;
            }
            if (e.kind() == EntryKind.ARCHIVE) {
                listener.progress(0, 0, e.name()); // reading a large one from the disk can take a while
                try {
                    discover(a.openNested(e), out, listener, cancelled);
                } catch (IOException | RuntimeException ex) {
                    listener.problem(a.location() + "!/" + e.path(), ex instanceof Exception x ? x : new IOException(ex));
                }
            }
        }
    }

    /** Indexes the given archives (no discovery of nested ones). */
    public List<IndexedArchive> indexAll(List<Archive> archives, Listener listener, BooleanSupplier cancelled) {
        List<IndexedArchive> result = Collections.synchronizedList(new ArrayList<>());
        List<Archive> todo = new ArrayList<>();
        for (Archive a : archives) {
            long t0 = System.nanoTime();
            Segment cached = cache.load(a.contentHash());
            if (cached != null) {
                IndexedArchive ia = new IndexedArchive(a, cached, IndexedArchive.isLibraryLocation(a));
                result.add(ia);
                listener.archiveIndexed(ia, true, (System.nanoTime() - t0) / 1_000_000);
            } else {
                todo.add(a);
            }
        }
        // Flatten work across all uncached archives so small jars do not serialise the pool.
        List<Work> work = new ArrayList<>();
        for (int i = 0; i < todo.size(); i++) {
            Archive a = todo.get(i);
            for (Entry e : a.allEntries()) {
                if (e.kind() == EntryKind.CLASS && a.internalNameOf(e) != null) {
                    work.add(new Work(i, e, true));
                } else if (e.kind() == EntryKind.RESOURCE || e.kind() == EntryKind.CLASS) {
                    work.add(new Work(i, e, false));
                }
            }
        }
        int total = work.size();
        AtomicInteger done = new AtomicInteger();
        Object[] records = new Object[total];
        // One instance per distinct word across every record, so the words cost little heap until built.
        java.util.concurrent.ConcurrentHashMap<String, String> words = new java.util.concurrent.ConcurrentHashMap<>();
        java.util.function.UnaryOperator<String> canon = w -> {
            String c = words.putIfAbsent(w, w);
            return c == null ? w : c;
        };
        long t0 = System.nanoTime();
        try {
            pool.submit(() -> java.util.stream.IntStream.range(0, total).parallel().forEach(w -> {
                if (cancelled.getAsBoolean()) {
                    throw new CancellationException();
                }
                Work wk = work.get(w);
                records[w] = parse(wk, listener, canon);
                int d = done.incrementAndGet();
                if ((d & 255) == 0 || d == total) {
                    listener.progress(d, total, todo.get(wk.archive).name());
                }
            })).get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CancellationException("interrupted");
        } catch (java.util.concurrent.ExecutionException e) {
            if (e.getCause() instanceof CancellationException ce) {
                throw ce;
            }
            throw new IllegalStateException("Indexing failed", e.getCause());
        }
        long parseMillis = (System.nanoTime() - t0) / 1_000_000;
        if (Boolean.getBoolean("javalens.debugBuild")) {
            System.err.printf("  words: %,d distinct, %d ms of worker time extracting them%n", words.size(),
                    WORD_NANOS.sumThenReset() / 1_000_000);
        }
        words.clear(); // the records keep the shared instances; the map itself is no longer needed
        if (Boolean.getBoolean("javalens.debugBuild")) {
            System.err.printf("  parse %d entries: %d ms%n", total, parseMillis);
        }

        // One builder per archive; archives are independent, so build them in parallel too.
        List<List<Integer>> byArchive = new ArrayList<>();
        for (int i = 0; i < todo.size(); i++) {
            byArchive.add(new ArrayList<>());
        }
        for (int w = 0; w < total; w++) {
            byArchive.get(work.get(w).archive).add(w);
        }
        try {
            pool.submit(() -> java.util.stream.IntStream.range(0, todo.size()).parallel().forEach(i -> {
                long b0 = System.nanoTime();
                Archive a = todo.get(i);
                SegmentBuilder b = new SegmentBuilder();
                for (int w : byArchive.get(i)) {
                    Object r = records[w];
                    if (r instanceof ClassRecord cr) {
                        b.addClass(cr);
                    } else if (r instanceof ResourceRecord rr) {
                        b.addResource(rr);
                    }
                    Entry we = work.get(w).entry();
                    boolean covered = r instanceof ClassRecord || r instanceof ResourceRecord rr && rr.words != null;
                    if (!covered && (we.kind() == EntryKind.CLASS
                            || we.kind() == EntryKind.RESOURCE && ResourceRecord.isTextName(we.path()))) {
                        b.addUncovered(we.path()); // not in the word index: Find in Files reads these itself
                    }
                    records[w] = null;
                }
                Segment built = b.build(a.name(), a.contentHash());
                b = null;
                cache.store(built);
                // Reopen from the cache file, so the whole segment is memory-mapped and off the heap.
                // Without a cache file, compact it into one small heap buffer instead.
                Segment seg = cache.enabled() ? cache.load(a.contentHash()) : null;
                if (seg == null) {
                    seg = SegmentIO.compact(built);
                }
                built = null;
                IndexedArchive ia = new IndexedArchive(a, seg, IndexedArchive.isLibraryLocation(a));
                result.add(ia);
                listener.archiveIndexed(ia, false, parseMillis / Math.max(1, todo.size()) + (System.nanoTime() - b0) / 1_000_000);
            })).get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CancellationException("interrupted");
        } catch (java.util.concurrent.ExecutionException e) {
            throw new IllegalStateException("Index build failed", e.getCause());
        }
        // Keep the discovery order: outer archives before nested ones.
        List<IndexedArchive> ordered = new ArrayList<>(result);
        ordered.sort(java.util.Comparator.comparingInt(ia -> archives.indexOf(ia.archive())));
        return ordered;
    }

    private record Work(int archive, Entry entry, boolean isClass) {
    }

    /** Worker time spent extracting words for the word index (reported with javalens.debugBuild). */
    static final java.util.concurrent.atomic.LongAdder WORD_NANOS = new java.util.concurrent.atomic.LongAdder();

    private static Object parse(Work w, Listener listener, java.util.function.UnaryOperator<String> canon) {
        Entry e = w.entry;
        try {
            if (w.isClass) {
                byte[] bytes = e.open().readAll();
                ClassRecord rec = ClassIndexer.indexWithoutWords(e.path(), bytes);
                if (rec != null) {
                    long t = System.nanoTime();
                    rec.words = ClassIndexer.words(bytes, canon);
                    WORD_NANOS.add(System.nanoTime() - t);
                }
                return rec;
            }
            if (ResourceRecord.isTextResource(e.path(), e.size())) {
                byte[] bytes = e.open().readAll();
                ResourceRecord rr = ResourceRecord.of(e.path(), bytes);
                long t = System.nanoTime();
                rr.words = com.javalens.index.text.Words.ofUtf8(bytes, canon);
                WORD_NANOS.add(System.nanoTime() - t);
                return rr;
            }
            return ResourceRecord.nameOnly(e.path());
        } catch (IOException | RuntimeException ex) {
            listener.problem(e.archive().location() + "!/" + e.path(), ex instanceof Exception x ? x : new IOException(ex));
            return null;
        }
    }

    public void shutdown() {
        pool.shutdown();
    }
}

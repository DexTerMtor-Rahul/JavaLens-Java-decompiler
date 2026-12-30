package com.javalens.core;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.ArchiveFormat;
import com.javalens.api.vfs.Entry;
import com.javalens.index.IndexedArchive;
import com.javalens.index.Indexer;
import com.javalens.index.Sym;
import com.javalens.index.WorkspaceIndex;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The set of open archives and their combined index. Opening an archive shows its tree at once
 * (only the central directory is read) and indexes it in the background; search and navigation
 * use whatever index is ready.
 */
public final class Workspace implements AutoCloseable {
    /** Loose files kept open only so re-opening the same one reuses its tab; not a project to index. */
    private static final int LOOSE_FILES = 30;

    private final JavaLens lens;
    private final List<Archive> roots = new CopyOnWriteArrayList<>();
    /** A single {@code .class}, source, text or other file being looked at on its own: keyed by its
     * location, kept only so the same path reopens the same {@link Archive} and {@link Entry}. Never
     * part of {@link #roots}, the Project tree, the index or a saved session's archives. */
    private final Map<String, Archive> loose = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Archive> eldest) {
            if (size() <= LOOSE_FILES) {
                return false;
            }
            closeQuietly(eldest.getValue());
            return true;
        }
    };
    private final Map<Archive, List<IndexedArchive>> indexed = new ConcurrentHashMap<>();
    /** Roots that are being indexed now, each with the flag that stops it. */
    private final Map<Archive, AtomicBoolean> cancelFlags = new ConcurrentHashMap<>();
    /** Roots whose indexing the user stopped, so a search doesn't see all of them. */
    private final Set<Archive> incomplete = ConcurrentHashMap.newKeySet();
    private final List<WorkspaceListener> listeners = new CopyOnWriteArrayList<>();
    private volatile WorkspaceIndex index = WorkspaceIndex.EMPTY;
    private volatile Archive jdk;
    private volatile int indexingCount;
    private volatile int[] progress = {0, 0};

    Workspace(JavaLens lens) {
        this.lens = lens;
    }

    public void addListener(WorkspaceListener l) {
        listeners.add(l);
    }

    public void removeListener(WorkspaceListener l) {
        listeners.remove(l);
    }

    public List<Archive> roots() {
        return List.copyOf(roots);
    }

    public WorkspaceIndex index() {
        return index;
    }

    public boolean isIndexing() {
        return indexingCount > 0;
    }

    /** {@code [done, total]} of the current indexing run. */
    public int[] indexProgress() {
        return progress.clone();
    }

    /** The JDK runtime image, opened lazily. */
    public Archive jdk() {
        Archive j = jdk;
        if (j == null) {
            synchronized (this) {
                j = jdk;
                if (j == null) {
                    jdk = j = lens.vfs().openCurrentRuntime();
                }
            }
        }
        return j;
    }

    /**
     * Opens and indexes a file or folder; completes when the archive is mounted (not indexed). A
     * single non-archive file (a {@code .class}, a source, a log…) is only looked at: it is not
     * added to the roots, the Project tree or the index, so it does not become a "project" of its
     * own, but opening the same path again still reaches the same archive.
     */
    public CompletableFuture<Archive> open(Path path) {
        return lens.scheduler().submit(TaskScheduler.Priority.NAVIGATE, () -> {
            Path abs = path.toAbsolutePath().normalize();
            for (Archive a : roots) {
                if (a.location().equals(abs.toString())) {
                    return a;
                }
            }
            Archive cached = cachedLoose(abs.toString());
            if (cached != null) {
                return cached;
            }
            Archive a = lens.vfs().open(abs);
            lens.settings().addRecent(abs);
            lens.saveSettings();
            if (isLoose(a)) {
                cacheLoose(a);
                return a;
            }
            roots.add(a);
            listeners.forEach(WorkspaceListener::archivesChanged);
            startIndexing(a);
            return a;
        });
    }

    /** True for a single file opened on its own rather than a container of classes. */
    private static boolean isLoose(Archive a) {
        return a.format() == ArchiveFormat.FILE || a.format() == ArchiveFormat.CLASS;
    }

    private Archive cachedLoose(String location) {
        synchronized (loose) {
            return loose.get(location);
        }
    }

    private void cacheLoose(Archive a) {
        synchronized (loose) {
            Archive before = loose.put(a.location(), a);
            if (before != null && before != a) {
                closeQuietly(before);
            }
        }
    }

    /**
     * Mounts a file that is only being looked at, reusing it when the same path was opened before,
     * for a tab whose file is not one of the open archives (not a root). Null when the path is a
     * folder or an archive of classes rather than a single file.
     */
    public Archive openLoose(Path path) throws IOException {
        Path abs = path.toAbsolutePath().normalize();
        Archive cached = cachedLoose(abs.toString());
        if (cached != null) {
            return cached;
        }
        Archive a = lens.vfs().open(abs);
        if (!isLoose(a)) {
            closeQuietly(a);
            return null;
        }
        cacheLoose(a);
        return a;
    }

    private static void closeQuietly(Archive a) {
        try {
            a.close();
        } catch (IOException ignored) {
            // it is only bytes already read into memory; nothing is lost by not closing cleanly
        }
    }

    /** Stops indexing. What is indexed so far stays searchable; see {@link #incompleteRoots()}. */
    public void stopIndexing() {
        cancelFlags.forEach((root, cancel) -> {
            incomplete.add(root);
            cancel.set(true);
        });
    }

    /** Open archives that are only partly indexed, because the user stopped it. */
    public List<Archive> incompleteRoots() {
        return List.copyOf(incomplete);
    }

    /** Goes on where {@link #stopIndexing()} stopped: finished archives come from the cache. */
    public void continueIndexing() {
        for (Archive root : incompleteRoots()) {
            if (incomplete.remove(root) && roots.contains(root)) {
                startIndexing(root);
            }
        }
    }

    private void startIndexing(Archive root) {
        AtomicBoolean cancel = new AtomicBoolean();
        AtomicBoolean before = cancelFlags.put(root, cancel);
        if (before != null) {
            before.set(true); // the same archive again: only the new run counts
        }
        synchronized (this) {
            indexingCount++;
        }
        lens.scheduler().run(TaskScheduler.Priority.INDEX, () -> {
            try {
                List<Archive> all = new ArrayList<>();
                Indexer.discover(root, all, new Indexer.Listener() {
                    @Override
                    public void progress(int done, int total, String current) {
                        listeners.forEach(l -> l.indexProgress(done, total, current));
                    }

                    @Override
                    public void problem(String location, Exception e) {
                        fireProblem("Cannot open " + location + ": " + e.getMessage(), e);
                    }
                }, cancel::get);
                listeners.forEach(WorkspaceListener::archivesChanged);
                // Index in batches: each finished batch becomes searchable at once, and only one
                // batch of parsed records is held in memory (large EARs have 150+ jars).
                int grandTotal = 0;
                for (Archive a : all) {
                    grandTotal += a.allEntries().size();
                }
                List<IndexedArchive> done = new ArrayList<>();
                int offset = 0;
                for (List<Archive> batch : batches(all, BATCH_ENTRIES)) {
                    if (cancel.get() || !roots.contains(root)) {
                        break;
                    }
                    int base = offset;
                    int total = Math.max(1, grandTotal);
                    done.addAll(lens.indexer().indexAll(batch, new Indexer.Listener() {
                        @Override
                        public void progress(int d, int t, String current) {
                            progress = new int[]{base + d, total};
                            listeners.forEach(l -> l.indexProgress(base + d, total, current));
                        }

                        @Override
                        public void problem(String location, Exception e) {
                            fireProblem("Cannot index " + location + ": " + e.getMessage(), e);
                        }
                    }, cancel::get));
                    for (Archive a : batch) {
                        offset += a.allEntries().size();
                    }
                    if (!cancel.get() && roots.contains(root)) {
                        indexed.put(root, List.copyOf(done));
                        rebuildIndex(true);
                    }
                }
            } catch (RuntimeException e) {
                if (!cancel.get()) {
                    fireProblem("Indexing " + root.name() + " failed: " + e, e);
                }
            } finally {
                cancelFlags.remove(root, cancel);
                synchronized (this) {
                    indexingCount--;
                }
                if (indexingCount == 0) {
                    progress = new int[]{0, 0};
                    lens.trimCachesInBackground();
                    prewarm();
                }
                listeners.forEach(l -> l.indexChanged(index, indexingCount == 0));
            }
        });
    }

    /**
     * Builds every archive's configuration-file references (web.xml, ejb-jar.xml, Spring…) in the
     * background once indexing is done, so the first Find Usages or Search does not wait for it.
     * Then the same for the first call trace.
     */
    private void prewarm() {
        WorkspaceIndex idx = index;
        Thread t = new Thread(() -> {
            long t0 = System.nanoTime();
            int[] refs = {0};
            idx.archives().parallelStream().forEach(ia -> {
                int n = com.javalens.index.query.ConfigRefs.table(ia.segment()).size();
                synchronized (refs) {
                    refs[0] += n;
                }
            });
            if (Boolean.getBoolean("javalens.debugIndex") || System.getProperty("javalens.demo") != null) {
                System.out.println("Config references: " + refs[0] + " in " + idx.archives().size() + " archives, "
                        + (System.nanoTime() - t0) / 1_000_000 + " ms");
            }
            if (idx == index) {
                idx.callGraph().prepare();
            }
        }, "javalens-prewarm");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    /** Entries per indexing batch; keeps peak memory bounded on very large archives. */
    static final int BATCH_ENTRIES = 40_000;

    /** Splits archives into consecutive batches of roughly {@code maxEntries} entries. */
    static List<List<Archive>> batches(List<Archive> archives, int maxEntries) {
        List<List<Archive>> out = new ArrayList<>();
        List<Archive> cur = new ArrayList<>();
        int n = 0;
        for (Archive a : archives) {
            int size = a.allEntries().size();
            if (!cur.isEmpty() && n + size > maxEntries) {
                out.add(cur);
                cur = new ArrayList<>();
                n = 0;
            }
            cur.add(a);
            n += size;
        }
        if (!cur.isEmpty()) {
            out.add(cur);
        }
        return out;
    }

    private void rebuildIndex(boolean fire) {
        List<IndexedArchive> all = new ArrayList<>();
        for (Archive r : roots) {
            all.addAll(indexed.getOrDefault(r, List.of()));
        }
        index = new WorkspaceIndex(all);
        if (fire) {
            listeners.forEach(l -> l.indexChanged(index, false));
        }
    }

    /** Re-indexes everything, ignoring the on-disk cache. */
    public void rebuildIndexes() throws IOException {
        // Segments are memory-mapped, and Windows cannot delete a mapped file: drop them first so
        // the mappings are released, then clear the cache and index again.
        for (Archive r : roots) {
            indexed.remove(r);
        }
        rebuildIndex(true);
        System.gc();
        lens.indexer().cache().clear();
        incomplete.clear();
        for (Archive r : roots) {
            startIndexing(r);
        }
    }

    public void close(Archive root) {
        if (!roots.remove(root)) {
            return;
        }
        AtomicBoolean c = cancelFlags.remove(root);
        if (c != null) {
            c.set(true);
        }
        incomplete.remove(root);
        indexed.remove(root);
        rebuildIndex(true);
        try {
            root.close();
        } catch (IOException e) {
            fireProblem("Closing " + root.name() + ": " + e.getMessage(), e);
        }
        listeners.forEach(WorkspaceListener::archivesChanged);
    }

    @Override
    public void close() {
        for (Archive a : roots()) {
            close(a);
        }
    }

    void fireProblem(String msg, Throwable t) {
        listeners.forEach(l -> l.problem(msg, t));
    }

    // ------------------------------------------------------------------ class lookup

    /** Bytes of a class by internal name; prefers {@code context}'s own archive chain. */
    public byte[] classBytes(String internalName, Archive context) {
        return findClass(internalName, context).map(e -> {
            try {
                return e.open().readAll();
            } catch (IOException ex) {
                return null;
            }
        }).orElse(null);
    }

    /**
     * Locates a class entry: first in {@code context} and its parents, then through the index,
     * then in the JDK runtime.
     */
    public Optional<Entry> findClass(String internalName, Archive context) {
        for (Archive a = context; a != null; a = a.parent()) {
            Optional<Entry> e = a.findClass(internalName);
            if (e.isPresent()) {
                return e;
            }
        }
        List<Sym> types = index.findTypes(internalName);
        Sym best = null;
        for (Sym s : types) {
            if (context != null && s.archive().archive().outermost() == context.outermost()) {
                best = s;
                break;
            }
            if (best == null) {
                best = s;
            }
        }
        if (best != null) {
            Optional<Entry> e = best.archive().archive().find(best.entryPath());
            if (e.isPresent()) {
                return e;
            }
        }
        if (index.archives().isEmpty() || types.isEmpty()) {
            // Before indexing finishes, look through open roots directly.
            for (Archive r : roots) {
                Optional<Entry> e = r.findClass(internalName);
                if (e.isPresent()) {
                    return e;
                }
            }
        }
        if (internalName.startsWith("java/") || internalName.startsWith("javax/") || internalName.startsWith("jdk/")
                || internalName.startsWith("sun/") || internalName.startsWith("com/sun/")) {
            return jdk().findClass(internalName);
        }
        return Optional.empty();
    }
}

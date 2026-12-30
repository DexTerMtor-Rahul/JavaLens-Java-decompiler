package com.javalens.core;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.Entry;
import com.javalens.api.vfs.EntryKind;
import com.javalens.core.search.ClassPoolScanner;
import com.javalens.core.search.QueryWords;
import com.javalens.index.IndexedArchive;
import com.javalens.index.WordIndex;
import com.javalens.index.build.ResourceRecord;
import com.javalens.index.query.SearchOptions;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Find in Files: searches the decompiled source of every class and the contents of every text
 * resource.
 *
 * <p>Only classes that can contain a match are decompiled. The query's required words
 * ({@link QueryWords}: identifiers and string text, not keywords or punctuation) are looked up in
 * the archive's word index when its segment has one, and otherwise looked for in each class
 * file's constant pool ({@link ClassPoolScanner}, which inflates the pool only). Candidates are
 * decompiled while scanning goes on, so the first results appear early, and decompiled sources
 * come from the decompiler's cache when present.
 */
public final class TextSearch {

    /**
     * @param text             what to find
     * @param matchCase        case-sensitive
     * @param wholeWord        only whole identifiers/words
     * @param regex            {@code text} is a regular expression
     * @param includeLibraries also search dependency jars
     * @param scope            only this workspace root and what is nested in it; null for everything
     * @param limit            stop after this many matching lines
     * @param anyTerm          {@code text} is several terms separated by {@code |} or new lines; a line
     *                         matches when it contains any of them (ignored with {@code regex})
     * @param folders          only files in these folders of {@code scope}; see {@link SearchOptions#folders}
     */
    public record Options(String text, boolean matchCase, boolean wholeWord, boolean regex, boolean includeLibraries,
                          Archive scope, int limit, boolean anyTerm, List<String> folders) {
        public Options {
            limit = limit <= 0 ? 5000 : limit;
            folders = List.copyOf(folders);
        }

        public Options(String text, boolean matchCase, boolean wholeWord, boolean regex, boolean includeLibraries,
                       Archive scope, int limit, boolean anyTerm) {
            this(text, matchCase, wholeWord, regex, includeLibraries, scope, limit, anyTerm, List.of());
        }

        public Options(String text, boolean matchCase, boolean wholeWord, boolean regex, boolean includeLibraries,
                       Archive scope, int limit) {
            this(text, matchCase, wholeWord, regex, includeLibraries, scope, limit, false);
        }
    }

    /**
     * One matching line.
     *
     * @param archive the indexed archive holding the file
     * @param entry   the outer class entry, or the resource entry
     * @param source  true for decompiled source, false for a resource file
     * @param label   Java class name or resource path
     * @param line    1-based line in the decompiled source or the resource; 0 for a match found
     *                only in the class file
     * @param text    the line, trimmed of indentation
     * @param ranges  match offsets in {@code text}: start, end, start, end, …
     * @param note    extra detail for a tooltip (why a class could not be decompiled), or null
     */
    public record Hit(IndexedArchive archive, Entry entry, boolean source, String label, int line, String text, int[] ranges,
                      String note) {
        public Hit(IndexedArchive archive, Entry entry, boolean source, String label, int line, String text, int[] ranges) {
            this(archive, entry, source, label, line, text, ranges, null);
        }
    }

    /** Receives hits and progress from worker threads; must be thread-safe. */
    public interface Sink {
        void hit(Hit hit);

        /**
         * {@code phase} is "Scanning" (files checked for the query's words) or "Decompiling"
         * (candidate classes). The two run at the same time.
         */
        void progress(String phase, int done, int total, int matches);
    }

    /**
     * Final counts.
     *
     * @param classesScanned files checked (class files and text resources)
     * @param candidates     classes decompiled
     * @param unreadable     files that could not be read (skipped)
     * @param undecompiled   classes whose class file matches but that no engine could decompile;
     *                       each is still listed, as one hit at line 0
     * @param scanMillis     time until every file was checked
     * @param bytesRead      bytes inflated to check class files
     * @param poolScanned    class files whose constant pool was read
     * @param fromIndex      candidate classes found through the word index instead of reading them
     * @param cacheHits      candidates whose source came from the decompiler's cache
     * @param everyClass     the query has no words a class file could contain, so every class was decompiled
     * @param words          the words required in class files, as "a + b | c" (empty when none)
     */
    public record Summary(int matches, int files, int classesScanned, int candidates, boolean truncated, boolean cancelled,
                          long millis, int unreadable, int undecompiled, long scanMillis, long bytesRead, int poolScanned,
                          int fromIndex, int cacheHits, boolean everyClass, String words) {
    }

    private static final int MAX_RESOURCE_BYTES = 16 << 20;
    private static final int MAX_LINE = 300;

    private final JavaLens lens;

    public TextSearch(JavaLens lens) {
        this.lens = lens;
    }

    /** Builds the line matcher for {@code o}; throws on an invalid regex. */
    public static Pattern pattern(Options o) {
        String core;
        if (o.regex()) {
            core = o.text();
        } else if (o.anyTerm()) {
            List<String> terms = QueryWords.terms(o.text());
            List<String> quoted = new ArrayList<>();
            for (String t : terms) {
                quoted.add(Pattern.quote(t));
            }
            core = quoted.isEmpty() ? Pattern.quote(o.text()) : String.join("|", quoted);
        } else {
            core = Pattern.quote(o.text());
        }
        if (o.wholeWord()) {
            core = "(?<![\\w$])(?:" + core + ")(?![\\w$])";
        }
        int flags = o.matchCase() ? 0 : Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
        return Pattern.compile(core, flags);
    }

    /** The words a class file must contain for {@code o} to match in its source; null when none can be required. */
    public static List<String[]> requiredWords(Options o) {
        return QueryWords.branches(o.text(), o.regex(), o.matchCase(), o.anyTerm() && !o.regex());
    }

    /** True when no class can be ruled out for {@code o}, so a search decompiles every class. */
    public static boolean decompilesEveryClass(Options o) {
        return requiredWords(o) == null;
    }

    /** A class to decompile and grep. */
    private record Candidate(IndexedArchive archive, Entry outer) {
    }

    public Summary run(Options o, Sink sink, BooleanSupplier cancelled) {
        long t0 = System.nanoTime();
        Pattern p;
        try {
            p = pattern(o);
        } catch (PatternSyntaxException e) {
            throw new IllegalArgumentException("Invalid regular expression: " + e.getDescription(), e);
        }
        SearchOptions filter = new SearchOptions(0, o.includeLibraries(), o.scope(), o.folders());
        List<IndexedArchive> archives = lens.workspace().index().archives().stream().filter(filter::accepts).toList();
        List<String[]> branches = requiredWords(o);
        ClassPoolScanner scanner = ClassPoolScanner.of(branches);

        AtomicInteger matches = new AtomicInteger();
        AtomicInteger scanned = new AtomicInteger();
        AtomicInteger matchedFiles = new AtomicInteger();
        AtomicInteger unreadable = new AtomicInteger();
        AtomicInteger undecompiled = new AtomicInteger();
        AtomicInteger candidateCount = new AtomicInteger();
        AtomicInteger decompiled = new AtomicInteger();
        AtomicInteger poolScanned = new AtomicInteger();
        AtomicInteger fromIndex = new AtomicInteger();
        AtomicInteger cacheHits = new AtomicInteger();
        LongAdder bytesRead = new LongAdder();
        BooleanSupplier stop = () -> cancelled.getAsBoolean() || matches.get() >= o.limit();

        int threads = Math.max(2, Runtime.getRuntime().availableProcessors() - 1);
        ExecutorService scanPool = Executors.newFixedThreadPool(threads, daemon("javalens-find-scan"));
        // Decompiling is the memory-heavy part: a bounded number at a time, alongside the scan.
        ExecutorService decompilePool = Executors.newFixedThreadPool(Math.max(1, threads / 2), daemon("javalens-find-decompile"));
        Set<Entry> offered = Collections.newSetFromMap(Collections.synchronizedMap(new IdentityHashMap<>()));
        Map<Entry, Long> partial = new ConcurrentHashMap<>();
        String engine = lens.settings().engine;

        // Decompiles one candidate and greps its source; runs on the decompile pool.
        java.util.function.Consumer<Candidate> decompile = c -> {
            if (stop.getAsBoolean()) {
                return;
            }
            Entry outer = c.outer();
            try {
                SourceDocument doc = lens.sources().decompile(outer, engine);
                if (doc.fromCache()) {
                    cacheHits.incrementAndGet();
                }
                String label = doc.internalName() == null ? outer.path() : doc.internalName().replace('/', '.');
                int found = grep(c.archive(), outer, true, label, doc.lines(), p, sink, matches, o.limit());
                if (found > 0) {
                    matchedFiles.incrementAndGet();
                } else if (!stop.getAsBoolean()) {
                    poolOnlyHit(c, label, p, null, sink, matches, o.limit(), matchedFiles);
                }
            } catch (Exception | LinkageError | StackOverflowError ex) {
                // The class file matches, so list it even though no engine could decompile it.
                undecompiled.incrementAndGet();
                if (!stop.getAsBoolean()) {
                    String why = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
                    String label = outer.archive().internalNameOf(outer);
                    poolOnlyHit(c, label == null ? outer.path() : label.replace('/', '.'), p, abbreviate(why, 300), sink,
                            matches, o.limit(), matchedFiles);
                }
            }
            int n = decompiled.incrementAndGet();
            sink.progress("Decompiling", n, candidateCount.get(), matches.get());
        };
        java.util.function.BiConsumer<IndexedArchive, Entry> offer = (ia, cls) -> {
            Entry outer = lens.sources().outerEntry(cls);
            if (!stop.getAsBoolean() && offered.add(outer)) {
                candidateCount.incrementAndGet();
                decompilePool.execute(() -> decompile.accept(new Candidate(ia, outer)));
            }
        };

        try {
            // Work list: class files to check and text resources to grep, in archive order.
            List<IndexedArchive> owners = new ArrayList<>();
            List<Entry> files = new ArrayList<>();
            // Word-index lookups read each archive's word list once; do them side by side.
            long tl = System.nanoTime();
            List<Future<WordIndex.Candidates>> lookups = new ArrayList<>(archives.size());
            for (IndexedArchive ia : archives) {
                lookups.add(scanner == null ? null : scanPool.submit(() -> lookup(ia, branches)));
            }
            long lookupNanos = 0;
            for (int ai = 0; ai < archives.size(); ai++) {
                IndexedArchive ia = archives.get(ai);
                WordIndex.Candidates fromWords = lookups.get(ai) == null ? null : join(lookups.get(ai));
                if (ai == archives.size() - 1) {
                    lookupNanos = System.nanoTime() - tl;
                }
                if (fromWords != null) {
                    // Classes go straight to decompiling; text files are read and grepped.
                    for (String path : fromWords.units()) {
                        if (!filter.accepts(ia, path)) {
                            continue;
                        }
                        ia.archive().find(path).ifPresent(e -> {
                            if (e.kind() == EntryKind.CLASS) {
                                fromIndex.incrementAndGet();
                                offer.accept(ia, e);
                            } else {
                                owners.add(ia);
                                files.add(e);
                            }
                        });
                    }
                    for (String path : fromWords.uncovered()) {
                        if (!filter.accepts(ia, path)) {
                            continue;
                        }
                        ia.archive().find(path).ifPresent(e -> {
                            owners.add(ia);
                            files.add(e);
                        });
                    }
                    continue;
                }
                for (Entry e : ia.archive().allEntries()) {
                    if (!filter.accepts(ia, e.path())) {
                        continue;
                    }
                    if (e.kind() == EntryKind.CLASS) {
                        if (scanner == null) {
                            offer.accept(ia, e); // nothing to rule classes out with
                        } else {
                            owners.add(ia);
                            files.add(e);
                        }
                    } else if (e.kind() == EntryKind.RESOURCE && ResourceRecord.isTextName(e.path())) {
                        owners.add(ia);
                        files.add(e);
                    }
                }
            }
            int total = files.size();
            long listed = System.nanoTime();

            runChunks(scanPool, total, threads * 8, i -> {
                if (stop.getAsBoolean()) {
                    return;
                }
                Entry e = files.get(i);
                IndexedArchive ia = owners.get(i);
                try {
                    if (e.kind() == EntryKind.CLASS) {
                        poolScanned.incrementAndGet();
                        long found = scanner.scanClass(e, bytesRead);
                        if (scanner.satisfied(found)) {
                            offer.accept(ia, e);
                        } else if (found != 0) {
                            // The words may be spread over Outer and Outer$Inner: decompiled together.
                            Entry outer = lens.sources().outerEntry(e);
                            if (scanner.satisfied(partial.merge(outer, found, (a, b) -> a | b))) {
                                offer.accept(ia, outer);
                            }
                        }
                    } else if (e.size() <= MAX_RESOURCE_BYTES) {
                        byte[] bytes = e.open().readAll();
                        if (!looksBinary(bytes) && (scanner == null || scanner.satisfied(scanner.scan(bytes, 0, bytes.length, 0)))) {
                            String text = new String(bytes, StandardCharsets.UTF_8);
                            if (grep(ia, e, false, e.path(), text.split("\r?\n", -1), p, sink, matches, o.limit()) > 0) {
                                matchedFiles.incrementAndGet();
                            }
                        }
                    }
                } catch (Exception | LinkageError | StackOverflowError ex) {
                    unreadable.incrementAndGet(); // reported in the summary, never silently lost
                }
                int n = scanned.incrementAndGet();
                if ((n & 255) == 0 || n == total) {
                    sink.progress("Scanning", n, total, matches.get());
                }
            });
            sink.progress("Scanning", total, total, matches.get());
            long scanEnd = System.nanoTime();

            decompilePool.shutdown();
            while (!decompilePool.awaitTermination(100, TimeUnit.MILLISECONDS)) {
                if (cancelled.getAsBoolean()) {
                    decompilePool.shutdownNow();
                    break;
                }
            }
            long end = System.nanoTime();
            if (System.getProperty("javalens.demo") != null) {
                System.out.printf("DEMO findInFiles index lookup %d ms, file list %d ms, scan %d ms (%,d files, %,d pools, %.1f MB inflated, %,d from index),"
                                + " total %d ms, %,d classes decompiled (%,d cached), words [%s]%n",
                        lookupNanos / 1_000_000, (listed - t0) / 1_000_000, (scanEnd - t0) / 1_000_000, scanned.get(), poolScanned.get(), bytesRead.sum() / 1e6, fromIndex.get(),
                        (end - t0) / 1_000_000, candidateCount.get(), cacheHits.get(), QueryWords.describe(branches));
            }
            return new Summary(Math.min(matches.get(), o.limit()), matchedFiles.get(), scanned.get(), candidateCount.get(),
                    matches.get() >= o.limit(), cancelled.getAsBoolean(), (end - t0) / 1_000_000, unreadable.get(),
                    undecompiled.get(), (scanEnd - t0) / 1_000_000, bytesRead.sum(), poolScanned.get(), fromIndex.get(),
                    cacheHits.get(), scanner == null, QueryWords.describe(branches));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Summary(Math.min(matches.get(), o.limit()), matchedFiles.get(), scanned.get(), candidateCount.get(),
                    false, true, (System.nanoTime() - t0) / 1_000_000, unreadable.get(), undecompiled.get(), 0,
                    bytesRead.sum(), poolScanned.get(), fromIndex.get(), cacheHits.get(), scanner == null,
                    QueryWords.describe(branches));
        } finally {
            scanPool.shutdownNow();
            decompilePool.shutdownNow();
        }
    }

    private static <T> T join(Future<T> f) throws InterruptedException {
        try {
            return f.get();
        } catch (java.util.concurrent.ExecutionException e) {
            if (e.getCause() instanceof RuntimeException r) {
                throw r;
            }
            if (e.getCause() instanceof Error err) {
                throw err;
            }
            throw new IllegalStateException(e.getCause());
        }
    }

    /**
     * Candidates from the archive's word index, or null when its segment has none (or the system
     * property {@code javalens.find.scanOnly} asks to read every class file instead, for comparison).
     */
    private static WordIndex.Candidates lookup(IndexedArchive ia, List<String[]> branches) {
        if (Boolean.getBoolean("javalens.find.scanOnly")) {
            return null;
        }
        WordIndex w = ia.segment().words();
        return w == null ? null : w.candidates(branches);
    }

    /**
     * Lists a class whose source has no matching line (or could not be decompiled) when one of its
     * constant-pool texts matches: the text is in the class file even if no source line shows it.
     */
    private static void poolOnlyHit(Candidate c, String label, Pattern p, String error, Sink sink, AtomicInteger matches,
                                    int limit, AtomicInteger matchedFiles) {
        ClassPoolScanner.PoolText t = ClassPoolScanner.findPoolText(c.outer(), p);
        if (t == null && error == null) {
            return;
        }
        if (matches.incrementAndGet() > limit) {
            matches.decrementAndGet();
            return;
        }
        String shown = t == null ? "" : t.stringLiteral() ? quoted(t.text()) : t.text();
        String text = (error == null ? "class file only: " : t == null ? "could not be decompiled" : "could not be decompiled · ")
                + shown;
        int[] ranges = new int[0];
        if (!shown.isEmpty()) {
            Matcher m = p.matcher(text);
            int from = text.length() - shown.length();
            if (m.find(from)) {
                ranges = new int[]{m.start(), m.end()};
            } else {
                Matcher dotted = p.matcher(text.replace('/', '.'));
                if (dotted.find(from)) {
                    ranges = new int[]{dotted.start(), dotted.end()};
                }
            }
        }
        sink.hit(new Hit(c.archive(), c.outer(), true, label, 0, text, ranges,
                error == null ? "The class file contains this text, but the decompiled source shows no matching line"
                        : "No decompiler could produce source for this class: " + error));
        matchedFiles.incrementAndGet();
    }

    private static String quoted(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (int i = 0; i < s.length() && b.length() < MAX_LINE; i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                default -> b.append(c < ' ' ? String.format("\\u%04x", (int) c) : c);
            }
        }
        return b.append('"').toString();
    }

    private static java.util.concurrent.ThreadFactory daemon(String name) {
        return r -> {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            t.setPriority(Thread.NORM_PRIORITY - 1);
            return t;
        };
    }

    private static String abbreviate(String s, int max) {
        String one = s.replaceAll("\\s+", " ").strip();
        return one.length() <= max ? one : one.substring(0, max - 1) + "…";
    }

    /** Runs {@code body(i)} for i in [0, n) on the pool in contiguous chunks; waits for all. */
    private static void runChunks(ExecutorService pool, int n, int chunks, java.util.function.IntConsumer body)
            throws InterruptedException {
        if (n == 0) {
            return;
        }
        int size = Math.max(1, (n + chunks - 1) / chunks);
        List<Future<?>> fs = new ArrayList<>();
        for (int start = 0; start < n; start += size) {
            int from = start;
            int to = Math.min(n, start + size);
            fs.add(pool.submit(() -> {
                for (int i = from; i < to; i++) {
                    body.accept(i);
                }
            }));
        }
        for (Future<?> f : fs) {
            try {
                f.get();
            } catch (java.util.concurrent.ExecutionException e) {
                // a failed chunk only loses its own files
            }
        }
    }

    private static int grep(IndexedArchive ia, Entry e, boolean source, String label, String[] lines, Pattern p, Sink sink,
                            AtomicInteger matches, int limit) {
        int found = 0;
        for (int i = 0; i < lines.length; i++) {
            String raw = lines[i];
            Matcher m = p.matcher(raw);
            if (!m.find()) {
                continue;
            }
            if (matches.incrementAndGet() > limit) {
                matches.decrementAndGet();
                return found;
            }
            int indent = 0;
            while (indent < raw.length() && Character.isWhitespace(raw.charAt(indent))) {
                indent++;
            }
            String text = raw.substring(indent).stripTrailing();
            List<Integer> r = new ArrayList<>();
            do {
                int s = m.start() - indent;
                int en = m.end() - indent;
                if (s >= 0 && en <= text.length() && en > s) {
                    r.add(s);
                    r.add(en);
                }
            } while (r.size() < 16 && m.find());
            if (text.length() > MAX_LINE) {
                int first = r.isEmpty() ? 0 : r.get(0);
                int cut = Math.max(0, Math.min(first - 40, text.length() - MAX_LINE));
                text = text.substring(cut, Math.min(text.length(), cut + MAX_LINE));
                List<Integer> shifted = new ArrayList<>();
                for (int k = 0; k + 1 < r.size(); k += 2) {
                    int s = r.get(k) - cut;
                    int en = Math.min(r.get(k + 1) - cut, text.length());
                    if (s >= 0 && en > s) {
                        shifted.add(s);
                        shifted.add(en);
                    }
                }
                r = shifted;
            }
            sink.hit(new Hit(ia, e, source, label, i + 1, text, r.stream().mapToInt(Integer::intValue).toArray()));
            found++;
        }
        return found;
    }

    private static boolean looksBinary(byte[] b) {
        int n = Math.min(b.length, 1024);
        for (int i = 0; i < n; i++) {
            if (b[i] == 0) {
                return true;
            }
        }
        return false;
    }
}

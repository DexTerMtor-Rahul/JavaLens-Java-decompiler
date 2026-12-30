package com.javalens.bench;

import com.javalens.api.vfs.Archive;
import com.javalens.index.IndexCache;
import com.javalens.index.IndexedArchive;
import com.javalens.index.Indexer;
import com.javalens.index.Sym;
import com.javalens.index.WorkspaceIndex;
import com.javalens.index.query.Query;
import com.javalens.index.query.SearchOptions;
import com.javalens.vfs.Vfs;
import com.javalens.vfs.VfsLimits;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;

/**
 * The Phase 1 speed gate: measures the architecture doc's performance targets on a corpus and
 * prints PASS/FAIL per target.
 *
 * <pre>./gradlew :bench:speedGate                 # synthetic 50,000-class jar
 * ./gradlew :bench:speedGate -Pcorpus=/path/dir  # every archive in a folder</pre>
 */
public final class SpeedGate {

    /** Removes the caches of earlier runs (each holds a full index and extracted nested jars). */
    private static void deleteOldRuns(Path work) {
        if (!Files.isDirectory(work)) {
            return;
        }
        try (Stream<Path> dirs = Files.list(work)) {
            for (Path d : (Iterable<Path>) dirs.filter(p -> p.getFileName().toString().startsWith("cache-"))::iterator) {
                try (Stream<Path> s = Files.walk(d)) {
                    s.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
                }
            }
        } catch (java.io.IOException e) {
            // best effort
        }
    }

    public static void main(String[] args) throws Exception {
        Path work = Path.of("build", "speed-gate").toAbsolutePath();
        List<Path> archives = new ArrayList<>();
        if (args.length > 0) {
            Path p = Path.of(args[0]);
            if (Files.isDirectory(p)) {
                try (Stream<Path> s = Files.list(p)) {
                    s.filter(f -> f.toString().matches(".*\\.(jar|war|ear|zip|jmod|aar)$")).sorted().forEach(archives::add);
                }
            } else {
                archives.add(p);
            }
        } else {
            System.out.println("Generating synthetic corpus (50,000 classes)…");
            archives.add(SyntheticCorpus.generate(work.resolve("synthetic-50k.jar"), 50_000, 42));
        }
        deleteOldRuns(work);
        Path cacheDir = work.resolve("cache-" + System.nanoTime());
        // Like the app: compressed nested archives are extracted once to a disk cache.
        Vfs vfs = new Vfs(VfsLimits.DEFAULT, SpeedGate.class.getClassLoader(), cacheDir.resolve("nested"));
        int cores = Runtime.getRuntime().availableProcessors();
        System.out.printf("Corpus: %d archive(s), %.1f MB, %d cores, Java %s%n", archives.size(),
                archives.stream().mapToLong(SpeedGate::size).sum() / 1e6, cores, System.getProperty("java.version"));

        // 1. Tree visible
        long t0 = System.nanoTime();
        List<Archive> roots = new ArrayList<>();
        for (Path a : archives) {
            roots.add(vfs.open(a));
        }
        long treeMs = ms(t0);

        // 2. First full index (empty cache)
        Indexer indexer = new Indexer(new IndexCache(cacheDir), cores);
        t0 = System.nanoTime();
        List<IndexedArchive> ias = new ArrayList<>();
        for (Archive r : roots) {
            ias.addAll(indexer.index(r, Indexer.Listener.NONE, () -> false));
        }
        long indexMs = ms(t0);
        WorkspaceIndex idx = new WorkspaceIndex(ias);
        int classes = idx.classCount();
        long symbols = idx.symbolCount();
        long bytes = ias.stream().mapToLong(a -> a.segment().estimatedBytes()).sum();

        // 3. Reopen (cached)
        for (Archive r : roots) {
            r.close();
        }
        System.gc();
        t0 = System.nanoTime();
        List<IndexedArchive> again = new ArrayList<>();
        Indexer cachedIndexer = new Indexer(new IndexCache(cacheDir), cores);
        for (Path a : archives) {
            again.addAll(cachedIndexer.index(vfs.open(a), Indexer.Listener.NONE, () -> false));
        }
        long reopenMs = ms(t0);
        idx = new WorkspaceIndex(again);

        // 4. Keystroke-to-results latency over typed prefixes of real names
        Random rnd = new Random(7);
        List<String> queries = new ArrayList<>();
        List<Sym> sample = new ArrayList<>();
        // 1,000 random symbols across the whole corpus, each archive weighted by its size, so a
        // 150-jar EAR is measured with as many queries as one big jar.
        long[] ends = new long[again.size()];
        long all = 0;
        for (int a = 0; a < again.size(); a++) {
            all += again.get(a).segment().symbolCount();
            ends[a] = all;
        }
        for (int i = 0; i < 1000 && all > 0; i++) {
            long g = Math.floorMod(rnd.nextLong(), all);
            int a = 0;
            while (ends[a] <= g) {
                a++;
            }
            IndexedArchive ia = again.get(a);
            var seg = ia.segment();
            int s = (int) (g - (ends[a] - seg.symbolCount()));
            if (seg.kind(s).isMember() || seg.kind(s).isType()) {
                sample.add(new Sym(ia, s));
            }
        }
        for (Sym s : sample) {
            String n = s.name();
            queries.add(n.substring(0, Math.min(n.length(), 1 + rnd.nextInt(6))));     // prefix as typed
            queries.add(camel(n));                                                        // CamelCase abbreviation
            if (n.length() > 6) {
                queries.add(n.substring(2, 6).toLowerCase());                             // substring
            }
        }
        for (int i = 0; i < 50; i++) { // warm-up
            idx.search(Query.parse(queries.get(i % queries.size())), new SearchOptions(200, true), () -> false);
        }
        long[] lat = new long[queries.size()];
        for (int i = 0; i < queries.size(); i++) {
            long q0 = System.nanoTime();
            idx.search(Query.parse(queries.get(i)), new SearchOptions(200, true), () -> false);
            lat[i] = System.nanoTime() - q0;
        }
        Integer[] slow = new Integer[lat.length];
        Arrays.setAll(slow, i -> i);
        Arrays.sort(slow, (a, b) -> Long.compare(lat[b], lat[a]));
        StringBuilder slowest = new StringBuilder();
        for (int i = 0; i < Math.min(12, slow.length); i++) {
            slowest.append(String.format(" \"%s\" %.0f ms;", queries.get(slow[i]), lat[slow[i]] / 1e6));
        }
        Arrays.sort(lat);
        double p50 = lat[lat.length / 2] / 1e6;
        double p95 = lat[(int) (lat.length * 0.95)] / 1e6;

        // 5. Find usages of methods
        long[] ul = new long[Math.min(200, sample.size())];
        int u = 0;
        for (Sym s : sample) {
            if (u >= ul.length) {
                break;
            }
            if (s.kind().isMethod()) {
                long q0 = System.nanoTime();
                idx.usages(s, () -> false);
                ul[u++] = System.nanoTime() - q0;
            }
        }
        long[] ulu = Arrays.copyOf(ul, u);
        Arrays.sort(ulu);
        double usageP95 = ulu.length == 0 ? 0 : ulu[(int) (ulu.length * 0.95)] / 1e6;

        // 6. Everything that leads to a method, for the same methods. In the synthetic archive nearly every
        // method leads to every other one, so each trace visits all of it: there it is as many as fit in the time.
        t0 = System.nanoTime();
        idx.callGraph().prepare();
        long traceReadyMs = ms(t0);
        long[] tl = new long[ulu.length];
        int t = 0;
        long until = System.nanoTime() + 20_000_000_000L;
        for (Sym s : sample) {
            if (t < tl.length && s.kind().isMethod() && System.nanoTime() < until) {
                long q0 = System.nanoTime();
                idx.callGraph().search(s, true).run(x -> { }, () -> false);
                tl[t++] = System.nanoTime() - q0;
            }
        }
        // The first trace reads the callers of all classes it comes through; they are kept for the others.
        double traceFirst = t == 0 ? 0 : tl[0] / 1e6;
        long[] later = t < 2 ? new long[1] : Arrays.copyOfRange(tl, 1, t);
        Arrays.sort(later);
        double traceP95 = later[(int) (later.length * 0.95)] / 1e6;
        double traceMost = Math.max(traceFirst, later[later.length - 1] / 1e6);
        double bytesPerSymbol = symbols == 0 ? 0 : (double) bytes / symbols;
        double scaledIndexMs = classes == 0 ? 0 : indexMs * 50_000.0 / classes;

        System.out.printf("%nClasses %,d · symbols %,d · references %,d%n%n", classes, symbols, idx.referenceCount());
        System.out.printf("%-46s %-14s %-14s %s%n", "Target", "Goal", "Measured", "Result");
        row("File tree visible", "< 1000 ms", treeMs + " ms", treeMs < 1000);
        row("First full index (scaled to 50,000 classes)", "< 15000 ms", Math.round(scaledIndexMs) + " ms", scaledIndexMs < 15_000);
        row("Reopen same archive (cached)", "< 1000 ms", reopenMs + " ms", reopenMs < 1000);
        row("Keystroke to results p95 (p50 " + String.format("%.1f", p50) + " ms)", "< 50 ms", String.format("%.1f ms", p95), p95 < 50);
        row("Find usages of a method p95", "< 200 ms", String.format("%.1f ms", usageP95), usageP95 < 200);
        row("Call trace: read ahead once", "< 2000 ms", traceReadyMs + " ms", traceReadyMs < 2000);
        row("Call trace, the slowest (the first " + Math.round(traceFirst) + " ms)", "< 10000 ms", Math.round(traceMost) + " ms", traceMost < 10_000);
        row("Call trace p95 (" + (t - 1) + " methods after the first)", "< 2000 ms", String.format("%.1f ms", traceP95), t > 1 && traceP95 < 2000);
        long table = again.stream().mapToLong(a -> a.segment().symbolTableBytes()).sum();
        long refs = again.stream().mapToLong(a -> a.segment().referenceBytes()).sum();
        long tri = again.stream().mapToLong(a -> a.segment().trigramBytes()).sum();
        long str = again.stream().mapToLong(a -> a.segment().stringBytes()).sum();
        long heapAll = again.stream().mapToLong(a -> a.segment().estimatedBytes()).sum();
        long mapped = again.stream().mapToLong(a -> a.segment().mappedBytes()).sum();
        double heapPerSymbol = symbols == 0 ? 0 : (double) heapAll / symbols;
        long rows = symbols + idx.referenceCount();
        double diskPerRow = rows == 0 ? 0 : (double) mapped / rows;
        row("Index heap per symbol (segments memory-mapped)", "< 4 B", String.format("%.1f B", heapPerSymbol), heapPerSymbol < 4);
        row("Index on disk per symbol or reference", "< 24 B", String.format("%.1f B", diskPerRow), diskPerRow < 24);
        System.out.printf("%nIndex heap breakdown: symbol table %.1f MB · references %.1f MB · trigrams %.1f MB"
                        + " · strings %.1f MB · total %.1f MB (first build %.0f B per symbol). Mapped from disk: %.1f MB%n",
                table / 1e6, refs / 1e6, tri / 1e6, str / 1e6, heapAll / 1e6, bytesPerSymbol, mapped / 1e6);
        System.out.printf("Queries measured: %d. Index cache: %s%n", lat.length, cacheDir);
        System.out.printf("Slowest:%s%n", slowest);
        indexer.shutdown();
        cachedIndexer.shutdown();
    }

    private static String camel(String n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (i == 0 || Character.isUpperCase(c)) {
                sb.append(c);
                if (i + 1 < n.length() && Character.isLowerCase(n.charAt(i + 1))) {
                    sb.append(n.charAt(i + 1));
                }
            }
        }
        return sb.toString();
    }

    private static void row(String name, String goal, String measured, boolean ok) {
        System.out.printf("%-46s %-14s %-14s %s%n", name, goal, measured, ok ? "PASS" : "FAIL");
    }

    private static long ms(long t0) {
        return (System.nanoTime() - t0) / 1_000_000;
    }

    private static long size(Path p) {
        try {
            return Files.size(p);
        } catch (Exception e) {
            return 0;
        }
    }
}

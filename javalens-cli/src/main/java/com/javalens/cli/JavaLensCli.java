package com.javalens.cli;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.Entry;
import com.javalens.core.ExportService;
import com.javalens.core.JavaLens;
import com.javalens.core.JavaLensHome;
import com.javalens.core.SourceDocument;
import com.javalens.core.StackTraces;
import com.javalens.index.IndexedArchive;
import com.javalens.index.Indexer;
import com.javalens.index.RefKind;
import com.javalens.index.Signatures;
import com.javalens.index.Sym;
import com.javalens.index.Usage;
import com.javalens.index.WorkspaceIndex;
import com.javalens.index.graph.CallSearch;
import com.javalens.index.graph.StartKind;
import com.javalens.index.query.SearchHit;
import com.javalens.index.query.SearchOptions;
import com.javalens.index.query.SearchResult;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;

/** Headless JavaLens: the same engines and index as the desktop app. */
@Command(name = "javalens", mixinStandardHelpOptions = true, version = "JavaLens 0.1.0",
        description = "Index, search, decompile and export Java archives.",
        subcommands = {JavaLensCli.IndexCmd.class, JavaLensCli.SearchCmd.class, JavaLensCli.DecompileCmd.class,
                JavaLensCli.ExportCmd.class, JavaLensCli.UsagesCmd.class, JavaLensCli.TraceCmd.class, JavaLensCli.EnginesCmd.class, JavaLensCli.LinksCmd.class, JavaLensCli.MemoryCmd.class})
public final class JavaLensCli implements Runnable {

    @Option(names = "--no-cache", description = "Do not read or write the index and decompile caches.")
    boolean noCache;

    @CommandLine.Spec
    CommandLine.Model.CommandSpec spec;

    public static void main(String[] args) {
        System.exit(new CommandLine(new JavaLensCli()).execute(args));
    }

    @Override
    public void run() {
        spec.commandLine().usage(System.out);
    }

    JavaLens lens() {
        return new JavaLens(JavaLensHome.defaultHome(), !noCache);
    }

    /** Opens and indexes an archive synchronously, printing progress to stderr. */
    static Loaded load(JavaLens lens, Path file, boolean quiet) throws Exception {
        long t0 = System.nanoTime();
        Archive root = lens.vfs().open(file);
        long mounted = System.nanoTime();
        List<Archive> all = new ArrayList<>();
        Indexer.discover(root, all, Indexer.Listener.NONE);
        int[] cached = {0};
        List<IndexedArchive> ias = lens.indexer().indexAll(all, new Indexer.Listener() {
            @Override
            public void progress(int done, int total, String current) {
                if (!quiet) {
                    System.err.printf("\r  indexing %d/%d %-40s", done, total, current);
                }
            }

            @Override
            public void archiveIndexed(IndexedArchive a, boolean fromCache, long millis) {
                if (fromCache) {
                    cached[0]++;
                }
            }

            @Override
            public void problem(String location, Exception e) {
                if (!quiet) {
                    System.err.println("\n  warning: " + location + ": " + e.getMessage());
                }
            }
        }, () -> false);
        if (!quiet) {
            System.err.print("\r" + " ".repeat(70) + "\r");
        }
        return new Loaded(root, new WorkspaceIndex(ias), (mounted - t0) / 1_000_000, (System.nanoTime() - mounted) / 1_000_000,
                cached[0], ias.size());
    }

    record Loaded(Archive root, WorkspaceIndex index, long mountMillis, long indexMillis, int cachedArchives, int archives) {
    }

    @Command(name = "index", description = "Index an archive (and nested archives) and print statistics.")
    static final class IndexCmd implements Callable<Integer> {
        @CommandLine.ParentCommand
        JavaLensCli parent;
        @Parameters(paramLabel = "ARCHIVE")
        Path archive;

        @Override
        public Integer call() throws Exception {
            try (JavaLens lens = parent.lens()) {
                Loaded l = load(lens, archive, false);
                WorkspaceIndex idx = l.index();
                long mem = idx.archives().stream().mapToLong(a -> a.segment().estimatedBytes()).sum();
                System.out.printf("Archive:     %s (%s)%n", l.root().name(), l.root().format().label());
                System.out.printf("Archives:    %d (%d from cache)%n", l.archives(), l.cachedArchives());
                System.out.printf("Classes:     %,d%n", idx.classCount());
                System.out.printf("Symbols:     %,d%n", idx.symbolCount());
                System.out.printf("References:  %,d%n", idx.referenceCount());
                System.out.printf("Tree ready:  %d ms%n", l.mountMillis());
                System.out.printf("Indexed in:  %d ms%n", l.indexMillis());
                System.out.printf("Index heap:  ~%.1f MB (%.0f bytes/symbol incl. strings)%n", mem / 1e6,
                        idx.symbolCount() == 0 ? 0.0 : (double) mem / idx.symbolCount());
                return 0;
            }
        }
    }

    @Command(name = "search", description = "Search symbols: plcOrd, m:save*, str:\"SELECT \", ann:Transactional, in:pkg")
    static final class SearchCmd implements Callable<Integer> {
        @CommandLine.ParentCommand
        JavaLensCli parent;
        @Parameters(index = "0", paramLabel = "ARCHIVE")
        Path archive;
        @Parameters(index = "1..*", paramLabel = "QUERY", arity = "1..*")
        List<String> query;
        @Option(names = {"-n", "--limit"}, defaultValue = "50")
        int limit;
        @Option(names = "--no-libs", description = "Exclude dependency archives.")
        boolean noLibs;

        @Override
        public Integer call() throws Exception {
            try (JavaLens lens = parent.lens()) {
                Loaded l = load(lens, archive, true);
                SearchResult r = l.index().search(String.join(" ", query), new SearchOptions(limit, !noLibs));
                PrintWriter out = new PrintWriter(System.out, true);
                for (SearchHit h : r.hits()) {
                    Sym s = h.sym();
                    String where = s.kind().isResource() ? s.entryPath() + ":" + s.line()
                            : Signatures.javaName(s.owner()) + (h.line() > 0 ? ":" + h.line() : "");
                    out.printf("%-3s %-60s %-50s %s%n", s.kind().badge(), label(s, h), where, s.archive().name());
                }
                out.printf("%d results (%d shown) in %.2f ms%n", r.total(), r.hits().size(), r.millis());
                return 0;
            }
        }

        static String label(Sym s, SearchHit h) {
            String base = switch (s.kind()) {
                case METHOD, CONSTRUCTOR -> Signatures.nameWithParams(s) + " : " + Signatures.typeSuffix(s);
                case FIELD -> s.name() + " : " + Signatures.typeSuffix(s);
                case STRING -> "\"" + s.name() + "\"";
                default -> s.name();
            };
            return h.detail() == null ? base : base + "  (" + h.detail() + ")";
        }
    }

    @Command(name = "decompile", description = "Print the source of one class.")
    static final class DecompileCmd implements Callable<Integer> {
        @CommandLine.ParentCommand
        JavaLensCli parent;
        @Parameters(index = "0", paramLabel = "ARCHIVE")
        Path archive;
        @Parameters(index = "1", paramLabel = "CLASS", description = "e.g. com.acme.OrderService")
        String className;
        @Option(names = {"-e", "--engine"}, description = "vineflower, cfr or bytecode")
        String engine;

        @Override
        public Integer call() throws Exception {
            try (JavaLens lens = parent.lens()) {
                Loaded l = load(lens, archive, true);
                String internal = className.replace('.', '/');
                Optional<Sym> t = l.index().findType(internal);
                Optional<Entry> e = t.flatMap(s -> s.archive().archive().find(s.entryPath()));
                if (e.isEmpty()) {
                    System.err.println("Class not found: " + className);
                    return 2;
                }
                String eng = engine != null ? engine : lens.settings().engine;
                SourceDocument doc = lens.sources().decompile(e.get(), eng);
                System.out.println(doc.text());
                System.err.printf("// %s, %d ms%s%n", doc.engineName(), doc.millis(),
                        doc.failures().isEmpty() ? "" : " after: " + doc.failures());
                return 0;
            }
        }
    }

    @Command(name = "usages", description = "Find usages of a type or member: com.acme.OrderService#placeOrder")
    static final class UsagesCmd implements Callable<Integer> {
        @CommandLine.ParentCommand
        JavaLensCli parent;
        @Parameters(index = "0", paramLabel = "ARCHIVE")
        Path archive;
        @Parameters(index = "1", paramLabel = "SYMBOL")
        String symbol;

        @Override
        public Integer call() throws Exception {
            try (JavaLens lens = parent.lens()) {
                Loaded l = load(lens, archive, true);
                Optional<Sym> target = find(l, symbol);
                if (target.isEmpty()) {
                    System.err.println("Not found: " + symbol);
                    return 2;
                }
                long t0 = System.nanoTime();
                List<Usage> us = l.index().usages(target.get(), () -> false);
                for (Usage u : us) {
                    System.out.printf("%-30s %-55s line %-5d %s%n", u.from().archive().name(), Signatures.qualified(u.from()),
                            u.line(), u.detail());
                }
                System.out.printf("%d usages in %.2f ms%n", us.size(), (System.nanoTime() - t0) / 1e6);
                return 0;
            }
        }
    }

    /** {@code com.acme.Foo} or {@code com.acme.Foo#method}. */
    private static Optional<Sym> find(Loaded l, String symbol) {
        String[] parts = symbol.split("#", 2);
        String owner = parts[0].replace('.', '/');
        return parts.length == 1 ? l.index().findType(owner) : l.index().findMember(owner, parts[1], null);
    }

    @Command(name = "trace", description = "Every chain of calls that leads to com.acme.Foo, com.acme.Foo#method or #field, and what a method calls next.")
    static final class TraceCmd implements Callable<Integer> {
        @CommandLine.ParentCommand
        JavaLensCli parent;
        @Parameters(index = "0", paramLabel = "ARCHIVE")
        Path archive;
        @Parameters(index = "1", paramLabel = "SYMBOL")
        String symbol;
        @Option(names = {"-n", "--limit"}, defaultValue = "20", description = "How many starting points of each kind to print (default: ${DEFAULT-VALUE}).")
        int limit;
        @Option(names = "--no-libraries", description = "Leave out chains through libraries.")
        boolean noLibraries;

        @Override
        public Integer call() throws Exception {
            try (JavaLens lens = parent.lens()) {
                Loaded l = load(lens, archive, true);
                Optional<Sym> target = find(l, symbol);
                if (target.isEmpty() || !target.get().kind().isType() && !target.get().kind().isMember()) {
                    System.err.println("Not found: " + symbol);
                    return 2;
                }
                l.index().callGraph().prepare();
                long t0 = System.nanoTime();
                CallSearch s = l.index().callGraph().search(target.get(), !noLibraries);
                s.run(x -> { }, () -> false);
                System.out.printf("%s%n%,d starting points, %,d methods on the way, %.0f ms%n", Signatures.qualified(target.get()), s.starts().size(), s.methods(), (System.nanoTime() - t0) / 1e6);
                for (StartKind k : StartKind.values()) {
                    List<CallSearch.Start> of = s.starts().stream().filter(x -> x.kind() == k).toList();
                    if (!of.isEmpty()) {
                        System.out.printf("%n%s (%,d)%n", k.label(), of.size());
                        of.stream().limit(limit).forEach(x -> print(s, x));
                        if (of.size() > limit) {
                            System.out.printf("  … and %,d more%n", of.size() - limit);
                        }
                    }
                }
                List<String> next = l.index().callees(target.get()).stream().filter(u -> u.kind() == RefKind.CALL).sorted(java.util.Comparator.comparingInt(Usage::line))
                        .map(TraceCmd::called).distinct().toList();
                if (!next.isEmpty()) {
                    System.out.printf("%nCalls next (%,d)%n", next.size());
                    next.forEach(n -> System.out.println("  " + n));
                }
                return 0;
            }
        }

        /** From the starting point down to the target, one call in each line. */
        private static void print(CallSearch s, CallSearch.Start start) {
            System.out.printf("  %s%s%n", Signatures.qualified(start.sym()), start.why() == null ? "" : "  [" + start.why() + "]");
            for (CallSearch.Step x : s.trace(start.id())) {
                System.out.println("    " + (x.how() == null ? "=> " + Signatures.qualified(x.sym()) : StackTraces.frame(x.sym(), x.line())));
            }
        }

        private static String called(Usage u) {
            String[] ref = u.detail().split("\0", -1);
            return Signatures.javaName(ref[0]) + "." + ref[1] + "(" + String.join(", ", Signatures.parameterTypes(ref[2])) + ")" + (u.line() > 0 ? "  line " + u.line() : "");
        }
    }

    @Command(name = "export", description = "Export decompiled sources to a folder or .zip.")
    static final class ExportCmd implements Callable<Integer> {
        @CommandLine.ParentCommand
        JavaLensCli parent;
        @Parameters(index = "0", paramLabel = "ARCHIVE")
        Path archive;
        @Option(names = {"-o", "--out"}, required = true, description = "Target folder or .zip")
        Path out;
        @Option(names = "--layout", defaultValue = "SOURCES_ONLY", description = "SOURCES_ONLY, MAVEN or GRADLE")
        ExportService.Layout layout;

        @Override
        public Integer call() throws Exception {
            try (JavaLens lens = parent.lens()) {
                Archive root = lens.vfs().open(archive);
                ExportService.Report r = lens.export().exportArchive(root, out, layout,
                        (d, t, c) -> System.err.printf("\r  %d/%d", d, t), () -> false);
                System.err.println();
                System.out.printf("Exported %d classes and %d resources to %s in %d ms (%d problems)%n",
                        r.classes(), r.resources(), out, r.millis(), r.failures());
                r.problems().stream().limit(20).forEach(p -> System.out.println("  " + p));
                return r.failures() == 0 ? 0 : 1;
            }
        }
    }

    @Command(name = "links", description = "Diagnostics: where Ctrl+Click on each identifier of a class would navigate.")
    static final class LinksCmd implements Callable<Integer> {
        @CommandLine.ParentCommand
        JavaLensCli parent;
        @Parameters(index = "0", paramLabel = "ARCHIVE")
        Path archive;
        @Parameters(index = "1", paramLabel = "CLASS")
        String className;
        @Option(names = {"-n", "--limit"}, defaultValue = "80")
        int limit;

        @Override
        public Integer call() throws Exception {
            try (JavaLens lens = parent.lens()) {
                Archive root = lens.workspace().open(archive).get();
                java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(1);
                lens.workspace().addListener(new com.javalens.core.WorkspaceListener() {
                    @Override
                    public void indexChanged(WorkspaceIndex index, boolean complete) {
                        if (complete) {
                            ready.countDown();
                        }
                    }
                });
                ready.await();
                String internal = className.replace('.', '/');
                Optional<Entry> e = lens.workspace().findClass(internal, root);
                if (e.isEmpty()) {
                    System.err.println("Class not found: " + className);
                    return 2;
                }
                SourceDocument doc = lens.sources().decompile(e.get(), lens.settings().engine);
                String text = doc.text();
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("[A-Za-z_$][\\w$]*").matcher(text);
                java.util.Set<String> seen = new java.util.HashSet<>();
                int shown = 0;
                int body = text.indexOf('{');
                while (m.find() && shown < limit) {
                    if (m.start() < body || !seen.add(m.group() + "@" + com.javalens.core.nav.JavaText.qualifierBefore(text, m.start()))) {
                        continue;
                    }
                    var targets = lens.resolver().resolve(doc, m.start());
                    int line = (int) text.substring(0, m.start()).chars().filter(c -> c == '\n').count() + 1;
                    String q = com.javalens.core.nav.JavaText.qualifierBefore(text, m.start());
                    String what = (q == null ? "" : q + ".") + m.group();
                    String to = targets.isEmpty() ? "-" : targets.size() == 1 ? targets.get(0).label()
                            : targets.size() + " choices, e.g. " + targets.get(0).label();
                    if (!targets.isEmpty() || Character.isUpperCase(m.group().charAt(0)) || q != null) {
                        System.out.printf("%5d  %-45s -> %s%n", line, what, to);
                        shown++;
                    }
                }
                return 0;
            }
        }
    }

    @Command(name = "memory", description = "Open and index an archive like the desktop app does, then report memory and disk use.")
    static final class MemoryCmd implements Callable<Integer> {
        @CommandLine.ParentCommand
        JavaLensCli parent;
        @Parameters(index = "0", paramLabel = "ARCHIVE")
        Path archive;
        @Option(names = "--histogram", description = "Also print the top heap classes.")
        boolean histogram;

        @Override
        public Integer call() throws Exception {
            try (JavaLens lens = parent.lens()) {
                java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(1);
                lens.workspace().addListener(new com.javalens.core.WorkspaceListener() {
                    @Override
                    public void indexChanged(WorkspaceIndex index, boolean complete) {
                        if (complete) {
                            ready.countDown();
                        }
                    }
                });
                long t0 = System.nanoTime();
                lens.workspace().open(archive).get();
                ready.await();
                System.out.printf("Opened and indexed %s in %,d ms%n", archive.getFileName(), (System.nanoTime() - t0) / 1_000_000);
                System.out.print(com.javalens.core.MemoryReport.build(lens, histogram));
                return 0;
            }
        }
    }

    @Command(name = "engines", description = "List decompiler engines.")
    static final class EnginesCmd implements Callable<Integer> {
        @CommandLine.ParentCommand
        JavaLensCli parent;

        @Override
        public Integer call() {
            try (JavaLens lens = parent.lens()) {
                lens.engines().all().forEach(e -> System.out.printf("%-12s %-12s %s%n", e.id(), e.displayName(), e.version()));
                if (!lens.plugins().plugins().isEmpty()) {
                    lens.plugins().plugins().forEach(p -> System.out.println("plugin " + p.jar() + " "
                            + (p.loaded() ? "loaded" : p.problem())));
                }
                return 0;
            }
        }
    }

    static boolean exists(Path p) {
        return Files.exists(p);
    }
}

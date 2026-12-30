package com.javalens.ui.common.search;

import com.javalens.api.vfs.Archive;
import com.javalens.core.InstructionSearch;
import com.javalens.core.TextSearch;
import com.javalens.core.nav.Target;
import com.javalens.index.IndexedArchive;
import com.javalens.index.Sym;
import com.javalens.index.Usage;
import com.javalens.index.WorkspaceIndex;
import com.javalens.index.query.ConstantPoolSearch;
import com.javalens.index.query.Query;
import com.javalens.index.query.SearchHit;
import com.javalens.index.query.SearchOptions;
import com.javalens.index.query.SearchResult;
import com.javalens.ui.common.editor.Symbols;
import com.javalens.ui.common.platform.Messages;
import com.javalens.ui.common.platform.Tasks;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Starts searches in the background. Each method returns at once with {@link Results} that fill up
 * on the UI thread. A search that fails says so in its results; it never just goes on "searching".
 */
public final class Searches {
    /** What a search shows at first; "Show more" takes ten times as much. */
    static final int TYPED_LIMIT = 1000;
    static final int LISTED_LIMIT = 5000;
    static final int CODE_LIMIT = 5000;
    static final int USAGE_LIMIT = 20_000;

    private final SearchEngines engines;
    private final Executor ui;
    private final Executor quick;
    private final Tasks tasks;

    /**
     * @param ui    runs something on the UI thread
     * @param quick runs the searches in the index, which take milliseconds
     * @param tasks shows the others, which have threads of their own
     */
    public Searches(SearchEngines engines, Executor ui, Executor quick, Tasks tasks) {
        this.engines = engines;
        this.ui = ui;
        this.quick = quick;
        this.tasks = tasks;
    }

    Executor ui() {
        return ui;
    }

    /** What the engine does for a search; runs in the background. */
    private interface Work {
        void run(ResultFeed feed);
    }

    private Results start(Results r, String name, Work work) {
        ResultFeed feed = new ResultFeed(r, ui);
        Tasks.Task[] shown = {null};
        Runnable body = () -> {
            try {
                work.run(feed);
            } catch (CancellationException e) {
                feed.end(Results.State.STOPPED, x -> { });
            } catch (RuntimeException | LinkageError | StackOverflowError e) {
                feed.end(Results.State.FAILED, x -> x.error = Messages.reason(e));
            } finally {
                if (shown[0] != null) {
                    shown[0].end();
                }
            }
        };
        if (name == null) {
            quick.execute(body);
            return r;
        }
        shown[0] = tasks.start(name, r::stop);
        r.onChange(() -> {
            if (r.isRunning() && r.fraction() >= 0) {
                shown[0].report(Math.round(r.fraction() * 1000), 1000, r.progress());
            }
        });
        Thread t = new Thread(body, "javalens-search");
        t.setDaemon(true);
        t.start();
        return r;
    }

    private static String shortened(String text) {
        String t = text.strip().replaceAll("\\s+", " ");
        return "“" + (t.length() > 40 ? t.substring(0, 39) + "…" : t) + "”";
    }

    /** Runs a search of one kind. */
    Results start(SearchRequest q, SearchKind kind, int limit) {
        return switch (kind) {
            case TYPES, MEMBERS, STRINGS, FILES -> names(q, kind, limit);
            case CODE -> code(q, limit);
            case REFERENCES -> references(q, limit);
            case BYTECODE -> bytecode(q, limit);
            case ALL -> throw new IllegalArgumentException("Not one search");
        };
    }

    static int firstLimit(SearchRequest q, SearchKind kind) {
        return switch (kind) {
            case CODE, BYTECODE -> CODE_LIMIT;
            case REFERENCES -> ConstantPoolSearch.MAX_HITS;
            default -> q.isBlank() ? LISTED_LIMIT : TYPED_LIMIT;
        };
    }

    // ------------------------------------------------------------------ the index

    private Results names(SearchRequest q, SearchKind kind, int limit) {
        Results r = new Results(q, kind, kind == SearchKind.STRINGS ? ResultTree.Shape.RANKED_FILES : ResultTree.Shape.RANKED, limit);
        SearchOptions o = q.scope().options(limit, q.libraries());
        return start(r, null, feed -> {
            long t0 = System.nanoTime();
            if (q.isBlank()) {
                WorkspaceIndex.Listing all = engines.all(kind.symbols(), o, feed::isStopped);
                feed.add(all.symbols().stream().map(Found::of).toList());
                feed.end(Results.State.DONE, x -> {
                    x.total = all.total();
                    x.cut = all.total() > all.symbols().size();
                    x.millis = since(t0);
                });
                return;
            }
            Query query = q.query(kind);
            SearchResult found = engines.names(query, o, feed::isStopped);
            boolean annotated = query.special() == Query.Special.ANNOTATED;
            // Annotated things come all together, whatever kind was asked for.
            List<SearchHit> hits = !annotated ? found.hits()
                    : found.hits().stream().filter(h -> kind.symbols().contains(h.sym().kind()) || kind == SearchKind.MEMBERS && h.sym().kind().isMethod()).toList();
            feed.add(hits.stream().map(Found::of).toList());
            feed.end(Results.State.DONE, x -> {
                x.total = annotated ? hits.size() : found.total();
                x.cut = found.total() > found.hits().size();
                x.atLeast = x.cut;
                x.millis = since(t0);
                x.marks = annotated ? null : marks(query);
            });
        });
    }

    private static Pattern marks(Query q) {
        return q.mode() != Query.Mode.TEXT ? q.regex() : q.text().isBlank() ? null : Pattern.compile(Pattern.quote(q.text()), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    private static long since(long nanos) {
        return (System.nanoTime() - nanos) / 1_000_000;
    }

    // ------------------------------------------------------------------ class files and sources

    /** The place that {@code in:} names, unless the user picked one in the scope box. */
    private SearchScope scope(SearchRequest q, Prefixes p) {
        for (String s : p.scopes()) {
            Archive a = Prefixes.isArchive(s) && q.scope().isEverywhere() ? engines.archiveNamed(s) : null;
            if (a != null) {
                return SearchScope.of(a);
            }
        }
        return q.scope();
    }

    /** Leaves out what is not in the packages that {@code in:} names. */
    private static List<Found> inPackages(List<Found> found, Prefixes p) {
        List<String> packages = p.scopes().stream().filter(s -> !Prefixes.isArchive(s)).map(s -> s.replace('.', '/')).toList();
        return packages.isEmpty() ? found : found.stream().filter(f -> f.outer() != null && packages.stream().anyMatch(f.outer()::startsWith)).toList();
    }

    private Results code(SearchRequest asked, int limit) {
        Prefixes p = Prefixes.of(asked.text());
        SearchRequest q = asked.withText(p.text()).withScope(scope(asked, p));
        TextSearch.Options o = q.code(limit);
        Results r = new Results(asked, SearchKind.CODE, ResultTree.Shape.FILES, limit);
        r.marks = TextSearch.pattern(o);
        r.note = everyClass(asked) ? "No word of this text can be in a class file, so every class has to be decompiled. A name or a text from the code makes this fast." : null;
        return start(r, "Searching the code for " + shortened(p.text()), feed -> {
            long t0 = System.nanoTime();
            TextSearch.Summary s = engines.code(o, new TextSearch.Sink() {
                private volatile String checked = "";
                private volatile String decompiled = "";

                @Override
                public void hit(TextSearch.Hit h) {
                    feed.add(inPackages(List.of(Found.of(h)), p));
                }

                @Override
                public void progress(String phase, int done, int total, int matches) {
                    if (phase.equals("Scanning")) {
                        checked = done >= total ? "" : "checked " + SearchTexts.count(done) + " of " + SearchTexts.count(total, "file", "files");
                    } else {
                        decompiled = SearchTexts.line("decompiled " + SearchTexts.count(done) + " of " + SearchTexts.count(total, "class", "classes"),
                                SearchTexts.left(done, total, since(t0)));
                    }
                    feed.progress(done, total, SearchTexts.line(checked, decompiled));
                }
            }, feed::isStopped);
            feed.end(s.cancelled() ? Results.State.STOPPED : Results.State.DONE, x -> {
                x.cut = s.truncated();
                x.atLeast = s.truncated();
                x.millis = s.millis();
                x.extra = SearchTexts.effort(s);
                x.statistics = SearchTexts.statistics(s);
                x.note = null;
            });
        });
    }

    /** Nothing in the text narrows the search down: it takes minutes on a large archive. */
    static boolean everyClass(SearchRequest q) {
        return TextSearch.decompilesEveryClass(q.withText(Prefixes.of(q.text()).text()).code(0));
    }

    private Results references(SearchRequest q, int limit) {
        Prefixes p = Prefixes.of(q.text());
        String text = p.text().strip();
        SearchOptions o = scope(q, p).options(limit, q.libraries());
        Results r = new Results(q, SearchKind.REFERENCES, ResultTree.Shape.FILES, limit);
        r.marks = nameMarks(text, q.names());
        return start(r, "Searching references to " + shortened(text), feed -> {
            if (q.names().isEmpty() || !q.declarations() && !q.references()) {
                throw new IllegalArgumentException("Choose at least one kind of name, and declarations or references");
            }
            EnumSet<ConstantPoolSearch.Kind> kinds = EnumSet.copyOf(q.names());
            EnumSet<ConstantPoolSearch.Kind> rest = EnumSet.complementOf(kinds);
            ConstantPoolSearch.Summary s = engines.references(text, kinds, q.declarations(), q.references(), o, feed::isStopped,
                    sink(feed, hits -> feed.add(inPackages(hits.stream().map(Found::of).toList(), p))));
            if (s.files() > 0 || s.cancelled() || rest.isEmpty()) {
                feed.end(s.cancelled() ? Results.State.STOPPED : Results.State.DONE, x -> counted(x, s, 0));
                return;
            }
            // Nothing is named like that. Perhaps it is another kind of name, or a text: a queue, a key, a message.
            Map<ConstantPoolSearch.Kind, Integer> others = new EnumMap<>(ConstantPoolSearch.Kind.class);
            ConstantPoolSearch.Summary more = engines.references(text, rest, true, true, o, feed::isStopped, sink(feed, hits -> {
                        List<Found> strings = new ArrayList<>();
                        synchronized (others) {
                            for (ConstantPoolSearch.Hit h : hits) {
                                if (h.kind() == ConstantPoolSearch.Kind.STRING) {
                                    strings.add(Found.of(h));
                                } else {
                                    others.merge(h.kind(), 1, Integer::sum);
                                }
                            }
                        }
                        feed.add(inPackages(strings, p));
                    }));
            feed.end(more.cancelled() ? Results.State.STOPPED : Results.State.DONE, x -> {
                counted(x, more, s.millis());
                boolean strings = !x.tree().all().isEmpty();
                x.extra = null;
                x.others = Map.copyOf(others);
                x.note = strings ? "Nothing is named like that. These are the string constants that contain it." : null;
                if (strings) {
                    x.marks = nameMarks(text, EnumSet.of(ConstantPoolSearch.Kind.STRING));
                }
            });
        });
    }

    private static ConstantPoolSearch.Sink sink(ResultFeed feed, Consumer<List<ConstantPoolSearch.Hit>> hits) {
        return new ConstantPoolSearch.Sink() {
            @Override
            public void hits(IndexedArchive archive, List<ConstantPoolSearch.Hit> list) {
                hits.accept(list);
            }

            @Override
            public void progress(int done, int total) {
                feed.progress(done, total, "searched " + SearchTexts.count(done) + " of " + SearchTexts.count(total, "archive", "archives"));
            }
        };
    }

    private static void counted(Results r, ConstantPoolSearch.Summary s, long before) {
        r.cut = s.truncated();
        r.atLeast = s.truncated();
        r.millis = before + s.millis();
        r.extra = s.files() == 0 ? null : SearchTexts.count(s.declarations(), "declaration", "declarations") + ", "
                + SearchTexts.count(s.references(), "reference", "references");
    }

    /** Whole names as in the search: {@code *} and {@code ?} stay inside a name, in a string they can be anything. */
    public static Pattern nameMarks(String text, Set<ConstantPoolSearch.Kind> kinds) {
        boolean strings = kinds.equals(Set.of(ConstantPoolSearch.Kind.STRING));
        String t = text;
        int dot = t.lastIndexOf('.');
        if (!strings && dot > 0 && dot < t.length() - 1 && !t.contains(" ")) {
            t = t.substring(dot + 1);
        }
        StringBuilder sb = new StringBuilder(strings ? "" : "(?<![\\w$])");
        for (char c : t.toCharArray()) {
            switch (c) {
                case '*' -> sb.append(strings ? "[^\"]*?" : "[\\w$]*");
                case '?' -> sb.append(strings ? "." : "[\\w$]");
                default -> sb.append(Pattern.quote(String.valueOf(c)));
            }
        }
        return Pattern.compile(sb.append(strings ? "" : "(?![\\w$])").toString(), Pattern.CASE_INSENSITIVE);
    }

    private Results bytecode(SearchRequest q, int limit) {
        Prefixes p = Prefixes.of(q.text());
        SearchOptions o = scope(q, p).options(limit, q.libraries());
        Results r = new Results(q, SearchKind.BYTECODE, ResultTree.Shape.FILES, limit);
        r.marks = null;
        return start(r, "Searching the bytecode for " + shortened(p.text()), feed -> ended(feed, engines.bytecode(p.text(), o, feed::isStopped,
                instructions(feed, hits -> inPackages(hits.stream().map(h -> Found.of(h, null)).toList(), p))), true));
    }

    private static <T> InstructionSearch.Sink<T> instructions(ResultFeed feed, java.util.function.Function<List<T>, List<Found>> found) {
        return new InstructionSearch.Sink<>() {
            @Override
            public void hits(List<T> hits) {
                feed.add(found.apply(hits));
            }

            @Override
            public void progress(int done, int total) {
                feed.progress(done, total, "searched " + SearchTexts.count(done) + " of " + SearchTexts.count(total, "class", "classes"));
            }
        };
    }

    private static void ended(ResultFeed feed, InstructionSearch.Summary s, boolean oneLimit) {
        feed.end(s.cancelled() ? Results.State.STOPPED : Results.State.DONE, x -> {
            x.cut = oneLimit && s.truncated();
            x.atLeast = x.cut;
            x.millis = s.millis();
            x.extra = s.unreadable() > 0 ? SearchTexts.count(s.unreadable(), "unreadable class", "unreadable classes") + " skipped" : null;
            x.note = !oneLimit && s.truncated() ? "Only the first " + SearchTexts.count(SecurityRules.LIMIT) + " results of a rule are listed." : null;
        });
    }

    // ------------------------------------------------------------------ without a text

    /** Everything that uses {@code target}. */
    public Results usages(Sym target, boolean libraries) {
        Results r = new Results(null, null, ResultTree.Shape.FILES, USAGE_LIMIT);
        String name = Symbols.nameInText(Target.of(target));
        r.marks = Pattern.compile("(?<![\\w$])" + Pattern.quote(name) + "(?![\\w$])");
        return start(r, null, feed -> {
            long t0 = System.nanoTime();
            List<Usage> all = engines.usages(target, feed::isStopped);
            List<Usage> wanted = libraries ? all : all.stream().filter(u -> !u.from().archive().library()).toList();
            feed.add(wanted.stream().limit(USAGE_LIMIT).map(u -> Found.of(u, name)).toList());
            feed.end(feed.isStopped() ? Results.State.STOPPED : Results.State.DONE, x -> {
                x.total = wanted.size();
                x.cut = wanted.size() > USAGE_LIMIT;
                x.millis = since(t0);
                int hidden = all.size() - wanted.size();
                x.note = hidden == 0 ? null : SearchTexts.count(hidden, "more usage", "more usages") + " in libraries, which are left out.";
            });
        });
    }

    /** Looks for the calls of {@link SecurityRules} in every class. */
    public Results scan(boolean libraries) {
        Results r = new Results(null, null, ResultTree.Shape.RULES, SecurityRules.LIMIT);
        return start(r, "Security scan", feed -> ended(feed, engines.rules(SecurityRules.ALL, new SearchOptions(SecurityRules.LIMIT, libraries), feed::isStopped,
                instructions(feed, hits -> hits.stream().map(h -> Found.of(h.hit(), h.rule())).toList())), false));
    }
}

package com.javalens.ui.common.search;

import com.javalens.api.vfs.Archive;
import com.javalens.core.JavaLens;
import com.javalens.core.JavaLensHome;
import com.javalens.core.Settings;
import com.javalens.core.SourceDocument;
import com.javalens.core.TaskScheduler;
import com.javalens.core.TextSearch;
import com.javalens.index.Sym;
import com.javalens.index.query.ConstantPoolSearch;
import com.javalens.ui.common.platform.Tasks;
import com.javalens.testkit.SampleArchives;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** What each chip searches, when it does, and what is made of the results. */
class SearchSessionTest {
    @TempDir
    static Path tmp;
    static JavaLens lens;

    private final ExecutorService ui = Executors.newSingleThreadExecutor();
    /** The searches of the engine that ran, in order. */
    private final List<String> calls = new CopyOnWriteArrayList<>();
    /** Set to make a search of the engine do something else. */
    private volatile Function<Object[], Object> instead;
    private volatile String insteadOf = "";
    private Tasks tasks;
    private Searches searches;
    private SearchSession session;

    @BeforeAll
    static void open() throws Exception {
        lens = new JavaLens(new JavaLensHome(tmp.resolve("home")), false);
        lens.workspace().open(SampleArchives.writeOrderServiceEar(tmp.resolve("order-service.ear"))).get(60, TimeUnit.SECONDS);
        for (int i = 0; i < 400 && (lens.workspace().isIndexing() || lens.workspace().index().classCount() == 0); i++) {
            Thread.sleep(50);
        }
    }

    @AfterAll
    static void close() {
        lens.close();
    }

    @BeforeEach
    void start() {
        SearchEngines real = SearchEngines.of(lens);
        SearchEngines watched = (SearchEngines) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{SearchEngines.class}, (p, m, a) -> {
            calls.add(m.getName());
            if (m.getName().equals(insteadOf)) {
                return instead.apply(a);
            }
            try {
                return m.invoke(real, a);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        });
        tasks = new Tasks(lens.scheduler(), ui);
        searches = new Searches(watched, ui, r -> lens.scheduler().run(TaskScheduler.Priority.SEARCH, r), tasks);
        session = new SearchSession(searches, 0);
    }

    @AfterEach
    void end() {
        ui.shutdownNow();
    }

    private <T> T onUi(Callable<T> c) throws Exception {
        return ui.submit(c).get(30, TimeUnit.SECONDS);
    }

    private void until(String what, BooleanSupplier done) throws Exception {
        for (int i = 0; i < 600; i++) {
            if (onUi(done::getAsBoolean)) {
                return;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("Still not: " + what);
    }

    private SearchRequest ask(String text, SearchKind kind) {
        return SearchRequest.EMPTY.withText(text).withKind(kind);
    }

    private void type(SearchRequest r) throws Exception {
        onUi(() -> {
            session.ask(r);
            return null;
        });
        until("the names are found", () -> !session.isLooking());
    }

    private boolean enter() throws Exception {
        boolean started = onUi(session::enter);
        until("the search has ended", () -> !session.isRunning());
        return started;
    }

    private Results results(SearchKind k) throws Exception {
        return onUi(() -> session.results(k));
    }

    private static List<String> texts(Results r) {
        return r.tree().root().found().stream().map(Found::text).toList();
    }

    // ------------------------------------------------------------------ which search runs, and when

    @Test
    void namesAreSearchedWhileTypingAndTheRestOnEnter() throws Exception {
        for (SearchKind k : List.of(SearchKind.TYPES, SearchKind.MEMBERS, SearchKind.STRINGS, SearchKind.FILES)) {
            calls.clear();
            type(ask("order", k));
            assertThat(calls).as(k.label()).containsExactly("names");
            assertThat(enter()).as("nothing waits for Enter").isFalse();
        }
        for (var k : java.util.Map.of(SearchKind.CODE, "code", SearchKind.REFERENCES, "references", SearchKind.BYTECODE, "bytecode").entrySet()) {
            calls.clear();
            type(ask("placeOrder", k.getKey()));
            assertThat(calls).as("typing doesn't start " + k.getKey()).isEmpty();
            assertThat(onUi(session::waitsForEnter)).isTrue();
            assertThat(enter()).isTrue();
            assertThat(calls).containsExactly(k.getValue());
            assertThat(results(k.getKey()).tree().size()).isPositive();
            assertThat(enter()).as("a second Enter opens the result").isFalse();
        }
    }

    @Test
    void allSearchesNamesWhileTypingAndAddsCodeAndReferencesOnEnter() throws Exception {
        type(ask("placeOrder", SearchKind.ALL));
        assertThat(calls).containsExactly("names", "names", "names", "names");
        assertThat(onUi(() -> session.count(SearchKind.CODE))).isEqualTo(-1);
        assertThat(enter()).isTrue();
        assertThat(calls).containsExactlyInAnyOrder("names", "names", "names", "names", "code", "references");
        int sum = 0;
        for (SearchKind k : SearchKind.single()) {
            sum += Math.max(0, onUi(() -> session.count(k)));
        }
        assertThat(onUi(() -> session.count(SearchKind.ALL))).isEqualTo(sum).isGreaterThan(10);

        // Another chip shows what is there already.
        calls.clear();
        type(session.request().withKind(SearchKind.CODE));
        assertThat(enter()).isFalse();
        assertThat(calls).isEmpty();
        assertThat(results(SearchKind.CODE).tree().size()).isPositive();
    }

    @Test
    void theOverviewShowsTheBestOfEachKind() throws Exception {
        type(ask("order", SearchKind.ALL));
        enter();
        List<Overview.Section> all = onUi(() -> Overview.of(session, 3));
        assertThat(all).extracting(Overview.Section::kind).contains(SearchKind.TYPES, SearchKind.MEMBERS, SearchKind.STRINGS, SearchKind.CODE, SearchKind.REFERENCES)
                .doesNotContain(SearchKind.BYTECODE);
        Overview.Section types = all.get(0);
        assertThat(types.children()).hasSize(4);
        assertThat(types.children().get(0)).isInstanceOfSatisfying(Found.class, f -> assertThat(f.text()).isEqualTo("Order"));
        assertThat(types.children().get(3)).isEqualTo(new Overview.Action(SearchKind.TYPES, Overview.Does.SHOW_ALL,
                "Show all " + SearchKind.TYPES.counted(results(SearchKind.TYPES).total()), null));
    }

    @Test
    void allOnlyOffersASearchThatWouldDecompileEveryClass() throws Exception {
        assertThat(TextSearch.decompilesEveryClass(ask("return", SearchKind.CODE).code(0))).isTrue();
        type(ask("return", SearchKind.ALL));
        enter();
        assertThat(calls).contains("references").doesNotContain("code");
        List<Overview.Section> all = onUi(() -> Overview.of(session, 3));
        assertThat(all).anySatisfy(s -> {
            assertThat(s.kind()).isEqualTo(SearchKind.CODE);
            assertThat(s.children()).singleElement().isInstanceOfSatisfying(Overview.Action.class, a -> assertThat(a.does()).isEqualTo(Overview.Does.SEARCH));
        });
        onUi(() -> {
            session.run(SearchKind.CODE);
            assertThat(session.results(SearchKind.CODE).note()).contains("every class has to be decompiled");
            return null;
        });
        until("the search has ended", () -> !session.isRunning());
        assertThat(results(SearchKind.CODE).tree().size()).isPositive();
        assertThat(results(SearchKind.CODE).summary()).contains("every class decompiled");

        // On its own chip the user asked for it.
        calls.clear();
        type(ask("static", SearchKind.CODE));
        enter();
        assertThat(calls).containsExactly("code");
    }

    @Test
    void withoutATextOnlyStringsAreListed() throws Exception {
        type(ask("x", SearchKind.STRINGS));
        type(ask("", SearchKind.STRINGS));
        assertThat(calls.get(calls.size() - 1)).isEqualTo("all");
        Results r = results(SearchKind.STRINGS);
        assertThat(r.tree().size()).isEqualTo(r.total()).isGreaterThan(20);
        assertThat(texts(r)).allMatch(t -> t.startsWith("\"") || Character.isDigit(t.charAt(0)) || t.startsWith("-"));
        calls.clear();
        type(ask(" ", SearchKind.ALL));
        assertThat(enter()).isFalse();
        assertThat(calls).isEmpty();
        assertThat(results(SearchKind.TYPES)).isNull();
    }

    @Test
    void prefixesSayWhatIsMeant() throws Exception {
        type(ask("m:placeOrder", SearchKind.ALL));
        assertThat(calls).containsExactly("names");
        assertThat(texts(results(SearchKind.MEMBERS))).isNotEmpty().allMatch(t -> t.matches("(?i)placeOrder.*\\(.*"));
        type(ask("insn:INVOKEVIRTUAL com.acme.order.service.OrderService.placeOrder", SearchKind.ALL));
        assertThat(enter()).isTrue();
        assertThat(calls).endsWith("bytecode").doesNotContain("code");
        type(ask("ref:placeOrder", SearchKind.ALL));
        enter();
        assertThat(calls).endsWith("references");
        type(ask("ann:Service", SearchKind.ALL));
        assertThat(texts(results(SearchKind.TYPES))).contains("OrderService");
        assertThat(enter()).as("annotations are only in the index").isFalse();

        // in: narrows the searches in class files as well.
        type(ask("in:order-web.war placeOrder", SearchKind.CODE));
        enter();
        assertThat(results(SearchKind.CODE).tree().all()).isNotEmpty().allMatch(f -> f.archive().archive().location().contains("order-web.war"));
        type(ask("in:com.acme.order.api placeOrder", SearchKind.REFERENCES));
        enter();
        assertThat(results(SearchKind.REFERENCES).tree().all()).isNotEmpty().allMatch(f -> f.outer().startsWith("com/acme/order/api/"));
        assertThat(Prefixes.of("http://x").text()).isEqualTo("http://x");
        assertThat(Prefixes.of("  a:b").text()).isEqualTo("  a:b");
    }

    // ------------------------------------------------------------------ options

    @Test
    void theSwitchesHoldForNamesToo() throws Exception {
        type(ask("orderservice", SearchKind.TYPES));
        assertThat(texts(results(SearchKind.TYPES))).contains("OrderService");
        type(ask("orderservice", SearchKind.TYPES).withWays(true, false, false, false));
        assertThat(texts(results(SearchKind.TYPES))).isEmpty();
        type(ask("^Order(Item|Status)$", SearchKind.TYPES).withWays(false, false, true, false));
        assertThat(texts(results(SearchKind.TYPES))).containsOnly("OrderItem", "OrderStatus");
        type(ask("OrderItem | OrderStatus", SearchKind.TYPES).withWays(false, true, false, true));
        assertThat(texts(results(SearchKind.TYPES))).containsOnly("OrderItem", "OrderStatus");

        SearchRequest broken = ask("(", SearchKind.ALL).withWays(false, false, true, false);
        assertThat(broken.fault()).startsWith("Not a regular expression: ");
        calls.clear();
        type(broken);
        assertThat(enter()).isFalse();
        assertThat(calls).isEmpty();
    }

    @Test
    void oneScopeAndOneLibrarySettingHoldForEverySearch() throws Exception {
        Archive war = lens.workspace().index().archives().stream().filter(a -> a.name().equals("order-web.war")).findFirst().orElseThrow().archive();
        SearchScope api = SearchScope.of(war, List.of(war.find("WEB-INF/classes/com/acme/order/api").orElseThrow()), "com.acme.order.api");
        type(ask("order", SearchKind.ALL).withScope(api));
        enter();
        onUi(() -> {
            session.run(SearchKind.BYTECODE);
            return null;
        });
        until("the search has ended", () -> !session.isRunning());
        for (SearchKind k : List.of(SearchKind.TYPES, SearchKind.MEMBERS, SearchKind.STRINGS, SearchKind.CODE, SearchKind.BYTECODE)) {
            assertThat(results(k).tree().all()).as(k.label()).isNotEmpty().allMatch(f -> f.path().startsWith("WEB-INF/classes/com/acme/order/api/"));
        }
        type(ask("", SearchKind.STRINGS).withLibraries(false));
        assertThat(results(SearchKind.STRINGS).tree().all()).isNotEmpty().noneMatch(f -> f.archive().library());
        assertThat(SearchScope.of(war, List.of(war.root()), "all").folders()).isEmpty();
        assertThat(SearchScope.of(war, war.find("WEB-INF/classes/com/acme/order/api").orElseThrow())).isEqualTo(api);
        assertThat(SearchScope.of(war, war.find("WEB-INF/classes").orElseThrow()).label()).isEqualTo("WEB-INF/classes");
    }

    @Test
    void changedOptionsOnlyConcernTheSearchesTheyAreFor() {
        SearchRequest a = ask("x", SearchKind.ALL);
        assertThat(a.asksTheSame(a.withKind(SearchKind.CODE), SearchKind.CODE)).isTrue();
        assertThat(a.asksTheSame(a.withNames(Set.of(ConstantPoolSearch.Kind.FIELD), true, true), SearchKind.TYPES)).isTrue();
        assertThat(a.asksTheSame(a.withNames(Set.of(ConstantPoolSearch.Kind.FIELD), true, true), SearchKind.REFERENCES)).isFalse();
        assertThat(a.asksTheSame(a.withWays(true, false, false, false), SearchKind.REFERENCES)).isTrue();
        assertThat(a.asksTheSame(a.withWays(true, false, false, false), SearchKind.CODE)).isFalse();
        assertThat(a.withWays(false, false, true, true).anyWord()).as("not with a regular expression").isFalse();
    }

    // ------------------------------------------------------------------ references

    @Test
    void whatNobodyIsNamedIsLookedForInStringsAndOtherKinds() throws Exception {
        SearchRequest types = ask("placeOrder", SearchKind.REFERENCES).withNames(Set.of(ConstantPoolSearch.Kind.TYPE), true, true);
        type(types);
        enter();
        Results r = results(SearchKind.REFERENCES);
        assertThat(r.others()).containsKey(ConstantPoolSearch.Kind.METHOD);
        assertThat(r.note()).contains("string constants that contain it");
        assertThat(texts(r)).isNotEmpty();
        assertThat(r.tree().all()).allMatch(f -> f.ownText().toLowerCase(java.util.Locale.ROOT).contains("placeorder"));
        type(types.withText("noSuchName"));
        enter();
        assertThat(results(SearchKind.REFERENCES).tree().size()).isZero();
        assertThat(results(SearchKind.REFERENCES).note()).isNull();
        type(types.withNames(Set.of(), true, true));
        enter();
        assertThat(results(SearchKind.REFERENCES).error()).contains("Choose at least one kind");
        type(types.withNames(Set.of(ConstantPoolSearch.Kind.METHOD), true, true));
        enter();
        assertThat(results(SearchKind.REFERENCES).summary()).containsPattern("^\\d+ matches in \\d+ files · \\d+ declarations?, \\d+ references? · ");
        assertThat(results(SearchKind.REFERENCES).marks().matcher("x.placeOrder(y)").find()).isTrue();
        assertThat(results(SearchKind.REFERENCES).marks().matcher("x.placeOrders(y)").find()).isFalse();
    }

    // ------------------------------------------------------------------ running, stopping, failing

    @Test
    void noResultIsLostHoweverManyComeAtTheEnd() throws Exception {
        TextSearch.Hit one = sample();
        insteadOf = "code";
        instead = a -> {
            TextSearch.Sink sink = (TextSearch.Sink) a[1];
            for (int i = 1; i <= 10_000; i++) {
                sink.hit(new TextSearch.Hit(one.archive(), one.entry(), true, one.label(), i, "line " + i, new int[0]));
            }
            return new TextSearch.Summary(10_000, 1, 1, 1, true, false, 1234, 0, 0, 1, 1, 1, 1, 0, false, "x");
        };
        type(ask("anything", SearchKind.CODE));
        enter();
        Results r = results(SearchKind.CODE);
        assertThat(r.tree().size()).isEqualTo(10_000);
        assertThat(r.tree().root().found()).extracting(Found::line).isSorted();
        assertThat(r.summary()).isEqualTo("First 10,000 of more than 10,000 matches in 1 file · 1 class decompiled · 1.2 s");
    }

    private TextSearch.Hit sample() {
        List<TextSearch.Hit> hits = new CopyOnWriteArrayList<>();
        new TextSearch(lens).run(ask("placeOrder", SearchKind.CODE).code(1), new TextSearch.Sink() {
            @Override
            public void hit(TextSearch.Hit h) {
                hits.add(h);
            }

            @Override
            public void progress(String phase, int done, int total, int matches) {
            }
        }, () -> false);
        return hits.get(0);
    }

    @Test
    void aSearchCanBeStoppedAndKeepsWhatItFound() throws Exception {
        TextSearch.Hit one = sample();
        CountDownLatch running = new CountDownLatch(1);
        insteadOf = "code";
        instead = a -> {
            ((TextSearch.Sink) a[1]).hit(one);
            ((TextSearch.Sink) a[1]).progress("Decompiling", 30, 300, 1);
            running.countDown();
            while (!((BooleanSupplier) a[2]).getAsBoolean()) {
                Thread.onSpinWait();
            }
            return new TextSearch.Summary(1, 1, 1, 1, false, true, 50, 0, 0, 1, 1, 1, 1, 0, false, "x");
        };
        type(ask("placeOrder", SearchKind.CODE));
        onUi(session::enter);
        running.await(10, TimeUnit.SECONDS);
        until("the first result is there", () -> session.results(SearchKind.CODE).tree().size() == 1);
        assertThat(onUi(session::isRunning)).isTrue();
        assertThat(results(SearchKind.CODE).summary()).isEqualTo("1 match in 1 file · decompiled 30 of 300 classes");
        assertThat(tasks.running()).singleElement().satisfies(t -> {
            assertThat(t.name()).isEqualTo("Searching the code for “placeOrder”");
            assertThat(t.canStop()).isTrue();
        });
        tasks.running().get(0).stop();
        until("it has stopped", () -> !session.isRunning());
        assertThat(results(SearchKind.CODE).state()).isEqualTo(Results.State.STOPPED);
        assertThat(results(SearchKind.CODE).summary()).isEqualTo("1 match in 1 file · 1 class decompiled · stopped after 50 ms");
        until("the task is gone", () -> tasks.running().isEmpty());
    }

    @Test
    void anOldSearchDoesNotDisturbTheNewOne() throws Exception {
        TextSearch.Hit one = sample();
        CountDownLatch letGo = new CountDownLatch(1);
        List<Boolean> stopped = new CopyOnWriteArrayList<>();
        insteadOf = "code";
        instead = a -> {
            TextSearch.Options o = (TextSearch.Options) a[0];
            TextSearch.Sink sink = (TextSearch.Sink) a[1];
            if (o.text().equals("old")) {
                try {
                    letGo.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                stopped.add(((BooleanSupplier) a[2]).getAsBoolean());
                sink.hit(new TextSearch.Hit(one.archive(), one.entry(), true, one.label(), 1, "old", new int[0]));
                return new TextSearch.Summary(1, 1, 1, 1, false, true, 50, 0, 0, 1, 1, 1, 1, 0, false, "x");
            }
            sink.hit(new TextSearch.Hit(one.archive(), one.entry(), true, one.label(), 1, "new", new int[0]));
            return new TextSearch.Summary(1, 1, 1, 1, false, false, 50, 0, 0, 1, 1, 1, 1, 0, false, "x");
        };
        type(ask("old", SearchKind.CODE));
        onUi(session::enter);
        type(ask("new", SearchKind.CODE));
        assertThat(onUi(() -> session.isOld(session.results(SearchKind.CODE)))).as("the old results stay until Enter").isTrue();
        assertThat(onUi(() -> session.count(SearchKind.CODE))).isEqualTo(-1);
        enter();
        letGo.countDown();
        until("the old one has ended", () -> !stopped.isEmpty() && tasks.running().isEmpty());
        onUi(() -> null);
        assertThat(stopped).containsExactly(true);
        assertThat(texts(results(SearchKind.CODE))).containsExactly("new");
        assertThat(results(SearchKind.CODE).state()).isEqualTo(Results.State.DONE);
    }

    @Test
    void aFailureIsShownWhereTheResultsWouldBe() throws Exception {
        insteadOf = "bytecode";
        instead = a -> {
            throw new IllegalStateException("The disk is full");
        };
        type(ask("INVOKE", SearchKind.BYTECODE));
        enter();
        assertThat(results(SearchKind.BYTECODE).state()).isEqualTo(Results.State.FAILED);
        assertThat(results(SearchKind.BYTECODE).error()).isEqualTo("The disk is full");
        assertThat(onUi(() -> session.count(SearchKind.BYTECODE))).isEqualTo(-1);

        insteadOf = "usages";
        Results usages = onUi(() -> searches.usages(placeOrder(), true));
        until("Find Usages has ended", () -> !usages.isRunning());
        assertThat(usages.error()).isEqualTo("The disk is full");
    }

    @Test
    void moreIsTenTimesAsMuch() throws Exception {
        SearchSession few = new SearchSession(searches, 0, 2);
        onUi(() -> {
            few.ask(ask("order", SearchKind.TYPES));
            return null;
        });
        until("the names are found", () -> !few.isLooking());
        Results two = onUi(() -> few.results(SearchKind.TYPES));
        assertThat(two.tree().size()).isEqualTo(2);
        assertThat(two.summary()).startsWith("First 2 of more than ");
        assertThat(onUi(() -> few.canHaveMore(two))).isTrue();
        onUi(() -> {
            few.more(SearchKind.TYPES);
            return null;
        });
        until("the names are found", () -> !few.isLooking());
        assertThat(onUi(() -> few.results(SearchKind.TYPES)).tree().size()).isGreaterThan(2);
    }

    // ------------------------------------------------------------------ usages, rules, history

    private static Sym placeOrder() {
        return lens.workspace().index().findMember("com/acme/order/service/OrderService", "placeOrder", null).orElseThrow();
    }

    @Test
    void usagesComeWithTheirKindAndTheirLine() throws Exception {
        Results r = onUi(() -> searches.usages(placeOrder(), true));
        until("Find Usages has ended", () -> !r.isRunning());
        int all = lens.usages().usages(placeOrder(), () -> false).size();
        assertThat(r.tree().size()).isEqualTo(all).isPositive();
        assertThat(r.tree().all()).allMatch(f -> f.usageKind() == UsageKind.CALL && f.detail().startsWith("call in "));
        Found f = r.tree().root().found().get(0);
        assertThat(f.wantsSource()).isTrue();
        f.findSource(lens.usages());
        assertThat(f.text()).contains("placeOrder(");
        assertThat(f.shownLine()).isPositive();
        assertThat(r.marks().matcher(f.text()).find()).isTrue();

        Results own = onUi(() -> searches.usages(placeOrder(), false));
        until("Find Usages has ended", () -> !own.isRunning());
        long inLibraries = r.tree().all().stream().filter(x -> x.archive().library()).count();
        assertThat(own.tree().size()).isEqualTo(all - (int) inLibraries);
        assertThat(own.note() == null).isEqualTo(inLibraries == 0);

        onUi(() -> {
            r.setFilter(x -> x.usageKind() == UsageKind.NEW);
            assertThat(r.tree().size()).isZero();
            assertThat(r.tree().all()).hasSize(all);
            r.setFilter(x -> true);
            r.remove(List.of(r.tree().root().children().get(0)));
            assertThat(r.tree().size()).isLessThan(all).isEqualTo(r.total());
            return null;
        });
    }

    @Test
    void theScanGroupsByRule() throws Exception {
        Results r = onUi(() -> searches.scan(true));
        until("the scan has ended", () -> !r.isRunning());
        assertThat(calls).containsExactly("rules");
        List<String> rules = new ArrayList<>(SecurityRules.ALL.keySet());
        assertThat(rules).hasSize(13);
        List<ResultRow> groups = r.tree().root().children();
        assertThat(groups).allMatch(g -> ((ResultGroup) g).kind() == ResultGroup.Kind.RULE);
        assertThat(groups.stream().map(g -> rules.indexOf(((ResultGroup) g).label())).toList()).isSorted().doesNotContain(-1);
    }

    @Test
    void groupsAreSortedAndCountWhatIsInThem() throws Exception {
        type(ask("placeOrder", SearchKind.CODE));
        enter();
        ResultGroup root = results(SearchKind.CODE).tree().root();
        assertThat(root.children()).extracting(g -> ((ResultGroup) g).archive().archive().location()).isSortedAccordingTo(String.CASE_INSENSITIVE_ORDER);
        int sum = 0;
        for (ResultRow a : root.children()) {
            ResultGroup archive = (ResultGroup) a;
            assertThat(archive.detail()).isEqualTo("order-service.ear");
            assertThat(archive.children()).extracting(f -> ((ResultGroup) f).label()).isSortedAccordingTo(String.CASE_INSENSITIVE_ORDER);
            assertThat(archive.children()).allMatch(f -> ((ResultGroup) f).hits() == ((ResultGroup) f).children().size());
            sum += archive.hits();
        }
        assertThat(sum).isEqualTo(root.hits()).isEqualTo(results(SearchKind.CODE).tree().size());
        Found first = root.found().get(0);
        assertThat(first.entry()).isPresent();
        assertThat(first.isShownLine()).isTrue();
        assertThat(first.ownText().substring(first.ranges()[0], first.ranges()[1])).isEqualToIgnoringCase("placeOrder");
    }

    @Test
    void stringsReadAsInTheSource() {
        assertThat(Found.Quoted.of("a\"b\nc", new int[]{1, 3})).satisfies(q -> {
            assertThat(q.text()).isEqualTo("\"a\\\"b\\nc\"");
            assertThat(q.text().substring(q.ranges()[0], q.ranges()[1])).isEqualTo("\\\"b");
        });
        assertThat(Found.Quoted.of("x".repeat(5000), new int[]{4000, 4001})).satisfies(q -> {
            assertThat(q.text()).hasSizeLessThan(310).endsWith("…\"");
            assertThat(q.ranges()).isEmpty();
        });
    }

    @Test
    void theLastTwentySearchesAreKept() {
        Settings s = new Settings();
        s.includeLibrariesInSearch = false;
        SearchHistory h = new SearchHistory(s);
        for (int i = 0; i < 25; i++) {
            h.add(ask("text " + i, SearchKind.CODE));
        }
        h.add(ask("text 20", SearchKind.CODE).withWays(true, false, true, false));
        h.add(ask(" ", SearchKind.CODE));
        assertThat(h.all()).hasSize(20);
        assertThat(h.all().get(0)).isEqualTo(ask("text 20", SearchKind.CODE).withWays(true, false, true, false).withLibraries(false));
        assertThat(h.all()).extracting(SearchRequest::text).doesNotHaveDuplicates();
        s.poolKinds = List.of("NONSENSE");
        assertThat(SearchHistory.names(s)).containsExactlyInAnyOrder(ConstantPoolSearch.Kind.TYPE, ConstantPoolSearch.Kind.METHOD);
        assertThatThrownBy(() -> searches.start(ask("x", SearchKind.ALL), SearchKind.ALL, 1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void timesAndNumbersReadTheSameEverywhere() {
        assertThat(SearchTexts.count(1234567, "match", "matches")).isEqualTo("1,234,567 matches");
        assertThat(SearchTexts.time(12)).isEqualTo("12 ms");
        assertThat(SearchTexts.time(1249)).isEqualTo("1.2 s");
        assertThat(SearchTexts.time(185_000)).isEqualTo("3 min 5 s");
        assertThat(SearchTexts.left(10, 1000, 60_000)).isEmpty();
        assertThat(SearchTexts.left(100, 1000, 10_000)).isEqualTo("about 2 min left");
        assertThat(SearchTexts.left(100, 200, 20_000)).isEqualTo("about 20 s left");
        assertThat(SearchTexts.line("a", "", null, "b")).isEqualTo("a · b");
    }

    // ------------------------------------------------------------------ what the panel asks about

    @Test
    void theCountOfAllWaitsUntilEverythingWasLookedFor() throws Exception {
        type(ask("placeOrder", SearchKind.CODE));
        enter();
        assertThat(onUi(() -> session.count(SearchKind.CODE))).isPositive();
        assertThat(onUi(() -> session.count(SearchKind.ALL))).as("names were not looked for").isEqualTo(-1);
        type(session.request().withKind(SearchKind.ALL));
        assertThat(onUi(() -> session.count(SearchKind.ALL))).isGreaterThan(onUi(() -> session.count(SearchKind.CODE)));
    }

    @Test
    void aSlowSearchIsKnownBeforeItStarts() throws Exception {
        for (Object[] c : new Object[][]{{ask("return", SearchKind.CODE), true}, {ask("placeOrder", SearchKind.CODE), false}, {ask("", SearchKind.CODE), false},
                {ask("ann:Service", SearchKind.ALL), false}, {ask("(", SearchKind.CODE).withWays(false, false, true, false), false}}) {
            type((SearchRequest) c[0]);
            assertThat(onUi(session::isSlow)).as(((SearchRequest) c[0]).text()).isEqualTo(c[1]);
        }
    }

    @Test
    void aGrownIndexIsSearchedAgainForNamesOnly() throws Exception {
        type(ask("placeOrder", SearchKind.ALL));
        enter();
        calls.clear();
        onUi(() -> {
            session.indexGrew();
            return null;
        });
        until("the names are found", () -> !session.isLooking() && !session.isRunning());
        assertThat(calls).containsOnly("names").hasSize(4);
        assertThat(results(SearchKind.CODE).tree().size()).as("stays").isPositive();
    }

    @Test
    void removingEverythingIsNotTheSameAsFindingNothing() throws Exception {
        type(ask("PlaceOrderCommand", SearchKind.TYPES));
        Results r = results(SearchKind.TYPES);
        assertThat(r.tree().size()).isPositive();
        assertThat(r.isEmptied()).isFalse();
        onUi(() -> {
            r.remove(r.tree().root().found());
            return null;
        });
        assertThat(r.tree().size()).isZero();
        assertThat(r.isEmptied()).isTrue();
        type(ask("noSuchType", SearchKind.TYPES));
        assertThat(results(SearchKind.TYPES).isEmptied()).isFalse();
    }

    @Test
    void aDeclarationIsShownAsOneAndOpensThere() throws Exception {
        type(ask("placeOrder", SearchKind.REFERENCES).withNames(Set.of(ConstantPoolSearch.Kind.METHOD), true, false));
        enter();
        List<Found> all = results(SearchKind.REFERENCES).tree().root().found();
        assertThat(all).isNotEmpty().allSatisfy(f -> {
            assertThat(f.isDeclaration()).isTrue();
            assertThat(f.text()).startsWith("placeOrder(");
            assertThat(ResultPlaces.of(f, null)).isInstanceOf(com.javalens.ui.common.editor.Place.Declaration.class);
        });
    }

    @Test
    void everyResultLeadsToALineThatShowsIt() throws Exception {
        type(ask("placeOrder", SearchKind.CODE));
        enter();
        checkLines(SearchKind.CODE, "placeOrder");
        type(ask("placeOrder", SearchKind.REFERENCES));
        enter();
        checkLines(SearchKind.REFERENCES, "placeOrder");
        type(ask("placeOrder", SearchKind.MEMBERS));
        checkLines(SearchKind.MEMBERS, "placeOrder");
        type(ask("OrderService", SearchKind.TYPES));
        checkLines(SearchKind.TYPES, "OrderService");
    }

    private void checkLines(SearchKind k, String name) throws Exception {
        Results r = results(k);
        int checked = 0;
        for (Found f : r.tree().root().found()) {
            if (f.outer() != null) {
                SourceDocument d = lens.sources().decompile(f.archive().archive().find(f.outer() + ".class").or(() -> f.archive().archive().find(f.path())).orElseThrow(), lens.settings().engine);
                assertThat(d.lines()[ResultPlaces.lineIn(d, f, r.marks()) - 1]).as(k + " " + f.text() + " in " + f.outer()).containsIgnoringCase(name);
                checked++;
            }
        }
        assertThat(checked).as(k.label()).isPositive();
    }
}

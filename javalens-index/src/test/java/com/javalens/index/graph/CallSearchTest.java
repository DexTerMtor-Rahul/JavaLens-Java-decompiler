package com.javalens.index.graph;

import com.javalens.index.IndexCache;
import com.javalens.index.Indexer;
import com.javalens.index.Sym;
import com.javalens.index.SymbolKind;
import com.javalens.index.Usage;
import com.javalens.index.WorkspaceIndex;
import com.javalens.index.graph.CallSearch.How;
import com.javalens.index.graph.CallSearch.Start;
import com.javalens.index.graph.CallSearch.Step;
import com.javalens.index.graph.CallSearch.Way;
import com.javalens.testkit.SampleArchives;
import com.javalens.vfs.Vfs;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CallSearchTest {
    @TempDir
    Path tmp;

    // ------------------------------------------------------------------ helpers

    private WorkspaceIndex index(Map<String, byte[]> files) throws IOException {
        Path file = tmp.resolve("app" + System.nanoTime() + (files.keySet().stream().anyMatch(n -> n.startsWith("WEB-INF/")) ? ".war" : ".jar"));
        Files.write(file, SampleArchives.zip(files, n -> false));
        return new WorkspaceIndex(new Indexer(IndexCache.disabled(), 2).index(new Vfs().open(file), Indexer.Listener.NONE, () -> false));
    }

    private WorkspaceIndex app(String... sources) throws IOException {
        return index(SampleArchives.compile(named(sources)));
    }

    /** Sources by path: package and name are read from the text. */
    private static Map<String, String> named(String... sources) {
        Map<String, String> m = new LinkedHashMap<>();
        for (String s : sources) {
            String pack = s.replaceFirst("(?s)^package ([\\w.]+);.*", "$1");
            String name = s.replaceFirst("(?s).*?\\b(?:class|interface|enum|@interface) (\\w+).*", "$1");
            m.put(pack.replace('.', '/') + "/" + name + ".java", s);
        }
        return m;
    }

    private static Sym sym(WorkspaceIndex index, String what) {
        String[] p = what.split("#");
        Sym type = index.findType(p[0]).orElseThrow();
        return p.length == 1 ? type : index.members(type).stream().filter(m -> m.jvmName().equals(p[1]) || (m.jvmName() + m.desc()).equals(p[1])).findFirst().orElseThrow();
    }

    private static CallSearch search(WorkspaceIndex index, String what, boolean libraries) {
        CallSearch s = index.callGraph().search(sym(index, what), libraries);
        assertThat(s.run(x -> { }, () -> false)).isTrue();
        return s;
    }

    private static String name(Sym s) {
        String owner = s.owner().substring(s.owner().lastIndexOf('/') + 1);
        return s.kind().isType() ? owner : owner + "." + s.jvmName();
    }

    private static String line(List<Step> steps) {
        return String.join(" > ", steps.stream().map(s -> name(s.sym())).toList());
    }

    private static List<String> traces(CallSearch s) {
        return s.starts().stream().map(x -> x.kind() + (x.why() == null ? "" : " " + x.why()) + ": " + line(s.trace(x.id()))).toList();
    }

    private List<String> traces(WorkspaceIndex index, String what) {
        return traces(search(index, what, true));
    }

    // ------------------------------------------------------------------ the ways

    @Test
    void aTraceGoesFromTheMethodNobodyCallsDownToTheTargetWithTheLinesOfTheCalls() throws IOException {
        WorkspaceIndex index = app("""
                package t;
                class A {
                    void first() {
                        second();
                    }
                    void second() {
                        third(1);
                        third("");
                    }
                    void third(int i) { }
                    void third(String s) { }
                    void other() { third(""); }
                }
                """);
        CallSearch s = search(index, "t/A#third(I)V", true);
        assertThat(traces(s)).containsExactly("NONE: A.first > A.second > A.third");
        assertThat(s.trace(s.starts().get(0).id())).extracting(Step::line).containsExactly(4, 7, 0);
        assertThat(s.trace(s.starts().get(0).id())).extracting(Step::how).containsExactly(How.CALLS, How.CALLS, null);
        assertThat(s.starts().get(0).steps()).isEqualTo(2);
        assertThat(s.methods()).isEqualTo(2);
        assertThat(traces(index, "t/A#third(Ljava/lang/String;)V")).containsExactly("NONE: A.other > A.third", "NONE: A.first > A.second > A.third");
    }

    @Test
    void whatNobodyCallsIsItsOwnStartingPoint() throws IOException {
        CallSearch s = search(app("package t; class A { void a() { b(); } void b() { } }"), "t/A#a", true);
        assertThat(traces(s)).containsExactly("NONE: A.a");
        assertThat(s.starts().get(0).steps()).isZero();
        assertThat(s.methods()).isZero();
    }

    @Test
    void otherWaysAreFoundWhenTheyAreAskedForAndTheNearestIsFirst() throws IOException {
        WorkspaceIndex index = app("""
                package t;
                class A {
                    void start() {
                        longer();
                        direct();
                        back();
                    }
                    void longer() { direct(); }
                    void direct() { target(); }
                    void back() { back2(); }
                    void back2() { start(); }
                    void target() { }
                    static void main(String[] a) { new A().start(); }
                    public static void main(String... a) { new A().start(); }
                }
                """.replace("    static void main(String[] a) { new A().start(); }\n", ""));
        CallSearch s = search(index, "t/A#target", true);
        assertThat(traces(s)).containsExactly("MAIN: A.main > A.start > A.direct > A.target");
        List<Step> steps = s.trace(s.starts().get(0).id());
        List<Way> ways = s.ways(steps.get(1).id(), List.of(steps.get(0).id()));
        assertThat(ways).extracting(w -> line(w.steps())).as("back() only leads to start() again").containsExactly("A.direct > A.target", "A.longer > A.direct > A.target");
        assertThat(ways).extracting(Way::line).containsExactly(5, 4);
        assertThat(s.ways(steps.get(2).id(), List.of())).hasSize(1);
        assertThat(s.ways(steps.get(3).id(), List.of())).as("the target").isEmpty();
    }

    @Test
    void aWayThatWouldTouchTheStepsBeforeGoesAroundThem() throws IOException {
        WorkspaceIndex index = app("""
                package t;
                class A {
                    void p() { v(); target(); }
                    void v() { p(); w(); }
                    void w() { x(); }
                    void x() { target(); }
                    void target() { }
                    void begin() { p(); }
                }
                """);
        CallSearch s = search(index, "t/A#target", true);
        List<Step> steps = s.trace(s.starts().get(0).id());
        assertThat(line(steps)).isEqualTo("A.begin > A.p > A.target");
        assertThat(s.ways(steps.get(1).id(), List.of(steps.get(0).id()))).extracting(w -> line(w.steps()))
                .containsExactly("A.target", "A.v > A.w > A.x > A.target");
    }

    @Test
    void circlesEndAndWhereOnlyACircleLeadsThereItIsSaid() throws IOException {
        WorkspaceIndex index = app("""
                package t;
                class A {
                    void a() { b(); }
                    void b() { a(); c(); }
                    void c() { target(); c(); }
                    void target() { self(); }
                    void self() { self(); }
                    void start() { target(); }
                }
                """);
        assertThat(traces(index, "t/A#target")).containsExactly("NONE: A.start > A.target", "CIRCLE: A.a > A.b > A.c > A.target");
        assertThat(traces(index, "t/A#a")).containsExactly("CIRCLE: A.b > A.a");
        assertThat(traces(index, "t/A#self")).as("a call of itself is no caller").contains("NONE: A.start > A.target > A.self");
    }

    // ------------------------------------------------------------------ interfaces and parent classes

    @Test
    void aCallThroughAnInterfaceLeadsToEveryClassBehindIt() throws IOException {
        WorkspaceIndex index = app("package t; interface Store { void save(); }", "package t; class FileStore implements Store { public void save() { } }",
                "package t; class DbStore implements Store { public void save() { } }", """
                        package t;
                        class Use {
                            void through(Store s) { s.save(); }
                            void direct(DbStore s) { s.save(); }
                        }
                        """);
        assertThat(traces(index, "t/DbStore#save")).containsExactlyInAnyOrder("NONE: Use.direct > DbStore.save", "NONE: Use.through > DbStore.save");
        assertThat(traces(index, "t/FileStore#save")).containsExactly("NONE: Use.through > FileStore.save");
        assertThat(traces(index, "t/Store#save")).containsExactly("NONE: Use.through > Store.save");
    }

    @Test
    void anInheritedMethodIsAlsoCalledThroughItsSubclassAndThatOnesInterface() throws IOException {
        WorkspaceIndex index = app("package t; class Base { public void run2() { } static void help() { } }", "package t; interface Service { void run2(); }",
                "package t; class Impl extends Base implements Service { }", "package t; class Own extends Base { public void run2() { } }", """
                        package t;
                        class Use {
                            void service(Service s) { s.run2(); }
                            void impl(Impl i) { i.run2(); }
                            void own(Own o) { o.run2(); }
                            void helped() { Impl.help(); }
                        }
                        """);
        assertThat(traces(index, "t/Base#run2")).as("Own has a method of its own")
                .containsExactlyInAnyOrder("NONE: Use.service > Base.run2", "NONE: Use.impl > Base.run2");
        assertThat(traces(index, "t/Base#help")).containsExactly("NONE: Use.helped > Base.help");
    }

    // ------------------------------------------------------------------ what the compiler writes

    @Test
    void lambdasBelongToTheMethodAroundThemWithTheLineInside() throws IOException {
        WorkspaceIndex index = app("""
                package t;
                class A {
                    void around(java.util.List<String> l) {
                        l.forEach(s -> {
                            Runnable r = () ->
                                target();
                        });
                    }
                    void reference(java.util.List<Runnable> l) {
                        l.add(this::target);
                    }
                    void target() { }
                }
                """);
        CallSearch s = search(index, "t/A#target", true);
        assertThat(traces(s)).containsExactlyInAnyOrder("NONE: A.around > A.target", "NONE: A.reference > A.target");
        assertThat(s.trace(s.starts().get(0).id()).get(0).line()).isIn(6, 10);
        assertThat(s.starts().stream().map(x -> s.trace(x.id()).get(0).line())).containsExactlyInAnyOrder(6, 10);
    }

    @Test
    void whatRunsLaterIsFollowedToWhereItIsCreated() throws IOException {
        WorkspaceIndex index = app("""
                package t;
                class A {
                    void anonymous() {
                        new Thread(new Runnable() {
                            public void run() { target(); }
                        }).start();
                    }
                    void task() { new Thread(new Task(this)).start(); }
                    void target() { }
                }
                """, "package t; class Task implements Runnable { A a; Task(A a) { this.a = a; } public void run() { a.target(); } }");
        CallSearch s = search(index, "t/A#target", true);
        assertThat(traces(s)).containsExactlyInAnyOrder("NONE: A.anonymous > A$1.run > A.target", "NONE: A.task > Task.<init> > Task.run > A.target");
        for (Start x : s.starts()) {
            List<Step> steps = s.trace(x.id());
            boolean anonymous = steps.size() == 3;
            assertThat(steps).extracting(Step::how).containsExactly(anonymous ? new How[]{How.CREATES, How.CALLS, null} : new How[]{How.CALLS, How.CREATES, How.CALLS, null});
            assertThat(steps.get(0).line()).isEqualTo(anonymous ? 4 : 8);
        }
    }

    @Test
    void helpersOfOlderCompilersAreNoSteps() throws IOException {
        WorkspaceIndex index = index(SampleArchives.compile(8, named("""
                package t;
                class A {
                    private void hidden() { }
                    private int count;
                    class Inner {
                        void go() {
                            hidden();
                            count++;
                        }
                    }
                }
                """)));
        assertThat(index.members(sym(index, "t/A"))).as("compiled as Java 8").anyMatch(m -> m.name().startsWith("access$"));
        CallSearch s = search(index, "t/A#hidden", true);
        assertThat(traces(s)).containsExactly("NONE: A$Inner.go > A.hidden");
        assertThat(s.trace(s.starts().get(0).id()).get(0).line()).isEqualTo(7);
        assertThat(s.methods()).isEqualTo(1);
        assertThat(traces(index, "t/A#count")).containsExactly("NONE: A$Inner.go > A.count");
    }

    @Test
    void bridgeMethodsAreNoSteps() throws IOException {
        WorkspaceIndex index = app("package t; interface Handler<T> { void handle(T t); }", "package t; class Texts implements Handler<String> { public void handle(String s) { } }",
                "package t; class Use { void go(Handler<String> h) { h.handle(\"\"); } }",
                "package t; class Money implements Comparable<Money> { public int compareTo(Money m) { return 0; } }");
        assertThat(traces(index, "t/Texts#handle(Ljava/lang/String;)V")).containsExactly("NONE: Use.go > Texts.handle");
        assertThat(traces(index, "t/Money#compareTo")).containsExactly("OUTSIDE Comparable: Money.compareTo");
    }

    // ------------------------------------------------------------------ classes and fields

    @Test
    void ofAFieldTheMethodsThatReadOrWriteIt() throws IOException {
        WorkspaceIndex index = app("""
                package t;
                class A {
                    int n;
                    void set() { n = 1; }
                    int get() { return n; }
                    void caller() { get(); }
                }
                """);
        CallSearch s = search(index, "t/A#n", true);
        assertThat(traces(s)).containsExactlyInAnyOrder("NONE: A.set > A.n", "NONE: A.caller > A.get > A.n");
        assertThat(s.starts().stream().map(x -> s.trace(x.id())).map(l -> l.get(l.size() - 2).how())).containsExactlyInAnyOrder(How.WRITES, How.READS);
    }

    @Test
    void ofAClassAllThatComesFromOutside() throws IOException {
        WorkspaceIndex index = app("package t; class Base { void inherited() { } }", """
                package t;
                class Order extends Base {
                    Order() { init(); }
                    void init() { }
                    void unused() { init(); }
                }
                """, """
                package t;
                class Use {
                    void create() { new Order(); }
                    void inherit(Order o) { o.inherited(); }
                    void base(Base b) { b.inherited(); }
                }
                """, "package t; enum Color { RED; static final int SIZE = 1; }", "package t; class Paint { Object c() { return Color.RED; } }");
        assertThat(traces(index, "t/Order")).containsExactlyInAnyOrder("NONE: Use.create > Order.<init>", "NONE: Use.inherit > Order");
        assertThat(traces(index, "t/Color")).as("nobody calls it, but a constant is used").containsExactly("NONE: Paint.c > Color.RED");
        assertThat(traces(index, "t/Use")).as("nothing leads there").isEmpty();
    }

    // ------------------------------------------------------------------ archives

    @Test
    void theSameClassInTwoArchivesIsOneStep() throws IOException {
        Map<String, byte[]> util = SampleArchives.compile(named("package u; public class Util { public static void a() { b(); } public static void b() { } }"));
        byte[] jar = SampleArchives.jar(util, false, Map.of());
        Map<String, byte[]> files = new HashMap<>(Map.of("WEB-INF/lib/one.jar", jar, "WEB-INF/lib/two.jar", SampleArchives.jar(util, false, Map.of("x.txt", new byte[]{1}))));
        WorkspaceIndex index = index(files);
        assertThat(index.findTypes("u/Util")).hasSize(2);
        CallSearch s = search(index, "u/Util#b", true);
        assertThat(traces(s)).containsExactly("NONE: Util.a > Util.b");
        assertThat(s.trace(s.starts().get(0).id())).extracting(Step::copies).containsExactly(2, 2);
        Sym other = index.findTypes("u/Util").get(1);
        CallSearch same = index.callGraph().search(index.members(other).stream().filter(m -> m.name().equals("b")).findFirst().orElseThrow(), true);
        same.run(x -> { }, () -> false);
        assertThat(traces(same)).as("asked from the other archive").isEqualTo(traces(s));
    }

    @Test
    void withoutLibrariesAChainBeginsWhereALibraryCallsTheApplication() throws IOException {
        Map<String, byte[]> all = SampleArchives.compile(named("package lib; public class Engine { public static void drive(Job j) { j.work(); } }", "package lib; public interface Job { void work(); }",
                "package app; public class Mine implements lib.Job { public void work() { target(); } void target() { } }",
                "package app; public class Go { void go() { lib.Engine.drive(new Mine()); } }"));
        Map<String, byte[]> files = new TreeMap<>();
        SampleArchives.select(all, n -> n.startsWith("app/")).forEach((n, b) -> files.put("WEB-INF/classes/" + n, b));
        files.put("WEB-INF/lib/lib.jar", SampleArchives.jar(SampleArchives.select(all, n -> n.startsWith("lib/")), false, Map.of()));
        WorkspaceIndex index = index(files);
        assertThat(traces(search(index, "app/Mine#target", true))).containsExactly("NONE: Go.go > Engine.drive > Mine.work > Mine.target");
        assertThat(traces(search(index, "app/Mine#target", false))).containsExactly("OUTSIDE Engine in lib.jar: Mine.work > Mine.target");
    }

    // ------------------------------------------------------------------ starting points

    @Test
    void startingPointsAreRecognised() throws IOException {
        Map<String, String> outside = named("package javax.servlet; public interface Servlet { }", "package javax.servlet; public class GenericServlet implements Servlet { }",
                "package javax.servlet.http; public class HttpServlet extends javax.servlet.GenericServlet { protected void doGet(Object q, Object r) { } }",
                "package javax.ws.rs; public @interface GET { }", "package javax.ejb; public @interface Stateless { }", "package javax.ejb; public @interface Schedule { }",
                "package javax.jms; public interface MessageListener { void onMessage(Object m); }", "package other; public abstract class Framework { protected abstract void hook(); }");
        Map<String, String> own = named("package t; class Target { static void hit() { } }",
                "package t; class Web extends javax.servlet.http.HttpServlet { protected void doGet(Object q, Object r) { Target.hit(); } void again() { doGet(null, null); } }",
                "package t; class Rest { @javax.ws.rs.GET public void list() { Target.hit(); } }",
                "package t; public class Main { public static void main(String[] a) { Target.hit(); } }",
                "package t; @javax.ejb.Stateless class Bean { public void serve() { Target.hit(); } void internal() { Target.hit(); } @javax.ejb.Schedule void nightly() { Target.hit(); } }",
                "package t; class Queue implements javax.jms.MessageListener { public void onMessage(Object m) { Target.hit(); } }",
                "package t; class Named { public void configured() { Target.hit(); } }",
                "package t; class Task implements Runnable { public void run() { Target.hit(); } public void walk() { Target.hit(); } }",
                "package t; class Hooked extends other.Framework { protected void hook() { Target.hit(); } }",
                "package t; class Loaded { static { Target.hit(); } }",
                "package t; class Text { public String toString() { Target.hit(); return null; } }");
        Map<String, String> sources = new LinkedHashMap<>(outside);
        sources.putAll(own);
        Map<String, byte[]> files = new TreeMap<>();
        SampleArchives.select(SampleArchives.compile(sources), n -> n.startsWith("t/")).forEach((n, b) -> files.put("WEB-INF/classes/" + n, b));
        files.put("WEB-INF/web.xml", "<web-app>\n<listener-class>t.Named</listener-class>\n</web-app>".getBytes(StandardCharsets.UTF_8));
        CallSearch s = search(index(files), "t/Target#hit", true);
        assertThat(traces(s).stream().map(x -> x.replace(" > Target.hit", ""))).containsExactlyInAnyOrder(
                "WEB HttpServlet: Web.doGet", "NONE: Web.again > Web.doGet", "WEB @GET: Rest.list", "MAIN: Main.main",
                "CONTAINER @Stateless: Bean.serve", "NONE: Bean.internal", "CONTAINER @Schedule: Bean.nightly", "CONTAINER MessageListener: Queue.onMessage",
                "CONFIG web.xml: Named.configured", "OUTSIDE Runnable: Task.run", "NONE: Task.walk", "OUTSIDE Framework: Hooked.hook", "LOADING: Loaded", "OUTSIDE Object: Text.toString");
    }

    // ------------------------------------------------------------------ the search

    @Test
    void itTellsWhatItFoundAndCanBeStopped() throws IOException {
        StringBuilder chain = new StringBuilder("package t; class A { void m0() { }");
        for (int i = 1; i <= 50; i++) {
            chain.append(" void m").append(i).append("() { m").append(i - 1).append("(); } void s").append(i).append("() { m").append(i - 1).append("(); }");
        }
        WorkspaceIndex index = app(chain.append("}").toString());
        List<Integer> heard = new ArrayList<>();
        CallSearch s = index.callGraph().search(sym(index, "t/A#m0"), true);
        assertThat(s.run(x -> heard.add(x.starts().size()), () -> heard.size() >= 5)).isFalse();
        assertThat(heard).as("after every level").startsWith(0, 1, 2, 3);
        assertThat(s.isComplete()).isFalse();
        assertThat(s.starts()).isNotEmpty();
        assertThat(line(s.trace(s.starts().get(1).id()))).isEqualTo("A.s2 > A.m1 > A.m0");
        assertThat(s.ways(0, List.of())).as("not known yet").isEmpty();
        assertThat(search(index, "t/A#m0", true).starts()).hasSize(51);
    }

    @Test
    void onlyClassesMethodsAndFieldsCanBeAskedFor() throws IOException {
        WorkspaceIndex index = app("package t; class A { String s() { return \"text\"; } }");
        Sym text = index.allOfKind(SymbolKind.STRING, 10, true).get(0);
        assertThatThrownBy(() -> index.callGraph().search(text, true)).isInstanceOf(IllegalArgumentException.class);
    }

    /** The slow way, method by method with Find Usages, must come to the same result on calls that both understand. */
    @Test
    void itFindsTheSameAsTheSimpleSearch() throws IOException {
        Random random = new Random(11);
        int classes = 14;
        int methods = 7;
        List<String> sources = new ArrayList<>();
        for (int c = 0; c < classes; c++) {
            StringBuilder b = new StringBuilder("package t; class C" + c + " {");
            for (int m = 0; m < methods; m++) {
                b.append(" static void m").append(m).append(m % 3 == 0 ? "(int i) {" : "() {");
                for (int k = random.nextInt(4); k > 0; k--) {
                    int to = random.nextInt(methods);
                    b.append(" C").append(random.nextInt(classes)).append(".m").append(to).append(to % 3 == 0 ? "(1);" : "();");
                }
                b.append(" }");
            }
            sources.add(b.append(" }").toString());
        }
        WorkspaceIndex index = app(sources.toArray(String[]::new));
        int compared = 0;
        for (int c = 0; c < classes; c++) {
            for (Sym target : index.members(index.findType("t/C" + c).orElseThrow())) {
                Map<Sym, Integer> far = new HashMap<>(Map.of(target, 0));
                TreeSet<String> begins = new TreeSet<>();
                Deque<Sym> todo = new ArrayDeque<>(List.of(target));
                while (!todo.isEmpty()) {
                    Sym at = todo.poll();
                    List<Usage> callers = at.kind() == SymbolKind.CONSTRUCTOR ? List.of() : index.usages(at, () -> false).stream().filter(u -> !u.from().equals(at)).toList();
                    if (callers.isEmpty()) {
                        begins.add(name(at) + " " + far.get(at));
                    }
                    for (Usage u : callers) {
                        if (far.putIfAbsent(u.from(), far.get(at) + 1) == null) {
                            todo.add(u.from());
                        }
                    }
                }
                CallSearch s = search(index, "t/C" + c + "#" + target.jvmName() + target.desc(), true);
                assertThat(s.methods()).as(target.toString()).isEqualTo(far.size() - 1);
                List<String> found = s.starts().stream().filter(x -> x.kind() != StartKind.CIRCLE).map(x -> name(x.sym()) + " " + x.steps()).sorted().toList();
                assertThat(found).as(target.toString()).isEqualTo(List.copyOf(begins));
                for (Start x : s.starts()) {
                    assertThat(s.trace(x.id())).hasSize(x.steps() + 1);
                }
                compared += far.size();
            }
        }
        assertThat(compared).as("the sample has something to compare").isGreaterThan(500);
    }
}

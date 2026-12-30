package com.javalens.ui.common.calltrace;

import com.javalens.core.JavaLens;
import com.javalens.core.JavaLensHome;
import com.javalens.core.StackTraces;
import com.javalens.index.Sym;
import com.javalens.index.WorkspaceIndex;
import com.javalens.index.graph.StartKind;
import com.javalens.testkit.SampleArchives;
import com.javalens.ui.common.calltrace.CallTrace.Chain;
import com.javalens.ui.common.calltrace.CallTrace.Group;
import com.javalens.ui.common.calltrace.CallTrace.Next;
import com.javalens.ui.common.calltrace.CallTrace.Question;
import com.javalens.ui.common.editor.Symbols;
import com.javalens.ui.common.hierarchy.Hierarchy.Node;
import com.javalens.ui.common.trace.StackTrace;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class CallTraceTest {
    @TempDir
    static Path tmp;
    static JavaLens lens;

    @BeforeAll
    static void open() throws Exception {
        Map<String, byte[]> classes = SampleArchives.compile(Map.of(
                "app/Store.java", "package app; public interface Store { void save(String s); int size(); }",
                "app/FileStore.java", "package app; public class FileStore implements Store { public void save(String s) { check(s); } void check(String s) { } public int size() { return 0; } }",
                "app/Orders.java", """
                        package app;
                        public class Orders {
                            private final Store store = new FileStore();
                            private int count;
                            public void place(String s) {
                                count++;
                                store.save(s);
                                store.size();
                            }
                            void again(String s) {
                                place(s);
                            }
                        }
                        """,
                "app/Main.java", """
                        package app;
                        public class Main {
                            public static void main(String[] a) {
                                new Orders().place("x");
                                other(a);
                            }
                            static void other(String[] a) {
                                new Orders().again("y");
                            }
                        }
                        """,
                "app/Job.java", """
                        package app;
                        public class Job implements Runnable {
                            public void run() { new Orders().place("job"); }
                            static void start() {
                                new Thread(new Job()).start();
                            }
                        }
                        """));
        Path file = tmp.resolve("app.jar");
        Files.write(file, SampleArchives.jar(classes, false, Map.of()));
        lens = new JavaLens(new JavaLensHome(tmp.resolve("home")), false);
        lens.workspace().open(file).get(60, TimeUnit.SECONDS);
        for (int i = 0; i < 400 && (lens.workspace().isIndexing() || index().findType("app/Main").isEmpty()); i++) {
            Thread.sleep(25);
        }
    }

    @AfterAll
    static void close() {
        lens.close();
    }

    private static WorkspaceIndex index() {
        return lens.workspace().index();
    }

    private static Sym type(String t) {
        return index().findType("app/" + t).orElseThrow();
    }

    private static Sym member(String t, String name) {
        return index().members(type(t)).stream().filter(m -> m.name().equals(name)).findFirst().orElseThrow();
    }

    private static CallTrace of(Sym s) {
        CallTrace t = new CallTrace(index(), new Question(s, true));
        assertThat(t.isComplete()).isFalse();
        assertThat(t.starts()).isEmpty();
        assertThat(t.search(() -> { }, () -> false)).isTrue();
        assertThat(t.isComplete()).isTrue();
        return t;
    }

    private static List<String> names(Chain c) {
        return c.steps().stream().map(s -> Symbols.withClass(s.sym()) + (s.line() > 0 ? ":" + s.line() : "")).toList();
    }

    private static Chain first(CallTrace t, StartKind k) {
        return t.chain(t.groups().stream().filter(g -> g.kind() == k).findFirst().orElseThrow().starts().get(0));
    }

    private static List<String> names(Next n) {
        return n.level().nodes().stream().map(Node::name).toList();
    }

    @Test
    void startingPointsComeInGroupsAndEachLeadsToTheTarget() {
        CallTrace t = of(member("Orders", "place"));
        assertThat(t.groups()).extracting(Group::kind).containsExactly(StartKind.MAIN, StartKind.NONE);
        assertThat(names(first(t, StartKind.MAIN))).containsExactly("Main.main:4", "Orders.place");
        Chain job = first(t, StartKind.NONE);
        assertThat(names(job)).containsExactly("Job.start:5", "new Job", "Job.run:3", "Orders.place");
        assertThat(CallTrace.lead(job.steps().get(0))).isEqualTo("line 5");
        assertThat(CallTrace.nameOnLine(job, 0)).isEqualTo("Job");
        assertThat(CallTrace.lead(job.steps().get(1))).isEqualTo("Java or a framework runs it later");
        assertThat(CallTrace.lead(job.steps().get(2))).isEqualTo("line 3");
        assertThat(CallTrace.nameOnLine(job, 2)).isEqualTo("place");
        assertThat(CallTrace.lead(job.target())).isNull();
        assertThat(CallTrace.nameOnLine(job, 3)).isNull();
        assertThat(t.methods()).isEqualTo(6);
    }

    @Test
    void otherWaysAreChainsOfTheirOwn() {
        CallTrace t = of(member("Orders", "place"));
        Chain main = first(t, StartKind.MAIN);
        List<List<Chain>> others = t.others(main, () -> false);
        assertThat(others).hasSize(2);
        assertThat(others.get(0)).singleElement().satisfies(c -> {
            assertThat(names(c)).containsExactly("Main.main:5", "Main.other:8", "Orders.again:11", "Orders.place");
            assertThat(c.own()).isEqualTo(1);
            assertThat(t.others(c, () -> false)).as("what the first step can do was said already").allMatch(List::isEmpty);
        });
        assertThat(others.get(1)).isEmpty();
        assertThat(t.others(main, () -> true)).as("stopped").allMatch(List::isEmpty);
    }

    @Test
    void theStackTraceCanBePastedAgain() {
        CallTrace t = of(member("Orders", "place"));
        String text = t.others(first(t, StartKind.MAIN), () -> false).get(0).get(0).stackTrace();
        assertThat(text).startsWith("Call trace to app.Orders.place(String)\n\tat app.Orders.place(Orders.java").contains("\tat app.Orders.again(Orders.java:11)\n")
                .endsWith("\tat app.Main.main(Main.java:5)\n");
        assertThat(StackTrace.parse(text)).singleElement().satisfies(s -> {
            assertThat(s.title()).as("without packages").isEqualTo("Call trace to Orders.place(String)");
            assertThat(s.parts().get(0).frames()).extracting(StackTraces.Frame::method).containsExactly("place", "again", "other", "main");
        });
    }

    @Test
    void aFieldIsReadAndWrittenAndItsTypeIsCalled() {
        CallTrace t = of(member("Orders", "store"));
        assertThat(first(t, StartKind.MAIN).steps()).satisfies(s -> assertThat(CallTrace.lead(s.get(s.size() - 2))).startsWith("writes it").contains("line 3"));
        assertThat(first(t, StartKind.MAIN).stackTrace()).as("a field doesn't run").startsWith("Call trace to app.Orders.store\n\tat app.Orders.<init>(Orders.java:3)");
        Next next = t.next(100, () -> false);
        assertThat(next.title()).isEqualTo("Called on it");
        assertThat(names(next)).containsExactly("save(String)", "size()");
        assertThat(names(of(member("Orders", "count")).next(100, () -> false))).as("a number has no methods").isEmpty();
    }

    @Test
    void nextComesWhatAMethodCallsAndAnInterfaceLeadsToItsClasses() {
        Next next = of(member("Orders", "place")).next(100, () -> false);
        assertThat(next.title()).isEqualTo("Calls next");
        assertThat(names(next)).containsExactly("save(String)", "size()");
        assertThat(next.below().below(next.level().nodes().get(0), 100, () -> false).nodes()).singleElement()
                .satisfies(n -> assertThat(n.detail()).isEqualTo("FileStore · implements it"));
        Next cut = of(member("Orders", "place")).next(1, () -> false);
        assertThat(names(cut)).hasSize(1);
        assertThat(cut.level().total()).isEqualTo(2);
    }

    @Test
    void aClassHasItsMethodsNext() {
        CallTrace t = of(type("Orders"));
        assertThat(first(t, StartKind.MAIN).target().sym().owner()).isEqualTo("app/Orders");
        Next next = t.next(100, () -> false);
        assertThat(names(next)).containsExactlyInAnyOrder("Orders()", "place(String)", "again(String)");
        Node place = next.level().nodes().stream().filter(n -> n.name().startsWith("place")).findFirst().orElseThrow();
        assertThat(next.below().below(place, 100, () -> false).nodes()).extracting(Node::name).containsExactly("save(String)", "size()");
    }

    @Test
    void theSameQuestionGoesOnInANewIndex() {
        Question q = new Question(member("Orders", "place"), false);
        assertThat(CallTrace.renewed(index(), q)).isEqualTo(q);
        assertThat(CallTrace.renewed(new WorkspaceIndex(List.of()), q)).isNull();
    }
}

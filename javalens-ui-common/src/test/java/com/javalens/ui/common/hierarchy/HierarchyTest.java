package com.javalens.ui.common.hierarchy;

import com.javalens.core.JavaLens;
import com.javalens.core.JavaLensHome;
import com.javalens.index.Signatures;
import com.javalens.index.Sym;
import com.javalens.index.Usage;
import com.javalens.index.WorkspaceIndex;
import com.javalens.testkit.SampleArchives;
import com.javalens.ui.common.hierarchy.Hierarchy.Kind;
import com.javalens.ui.common.hierarchy.Hierarchy.Level;
import com.javalens.ui.common.hierarchy.Hierarchy.Node;
import com.javalens.ui.common.hierarchy.Hierarchy.Part;
import com.javalens.ui.common.hierarchy.Hierarchy.Question;
import com.javalens.ui.common.hierarchy.Hierarchy.Role;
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

class HierarchyTest {
    @TempDir
    static Path tmp;
    static JavaLens lens;

    /** A library with an interface, and an application whose classes stand behind it. */
    @BeforeAll
    static void open() throws Exception {
        Map<String, byte[]> classes = SampleArchives.compile(Map.of(
                "lib/Store.java", "package lib; public interface Store { void save(String s); default void both() { save(\"a\"); save(\"b\"); } }",
                "lib/Base.java", "package lib; public abstract class Base implements Store { public abstract int size(); }",
                "lib/LibStore.java", "package lib; public class LibStore extends Base { public void save(String s) { } public int size() { return 0; } }",
                "app/FileStore.java", """
                        package app;
                        public class FileStore extends lib.Base {
                            int count;
                            public void save(String s) { count++; loop(3); }
                            public int size() { return count; }
                            void loop(int n) { if (n > 0) { loop(n - 1); } }
                            public String toString() { return new Inner(s -> save("x")).text(); }
                            static class Inner { Inner(java.util.function.Consumer<String> c) { c.accept(null); } String text() { return ""; } }
                        }
                        """,
                "app/Main.java", """
                        package app;
                        public class Main {
                            void direct(FileStore f) { f.save("1"); }
                            void through(lib.Store s) {
                                s.save("1");
                                s.save("2");
                            }
                        }
                        """));
        byte[] lib = SampleArchives.jar(SampleArchives.select(classes, n -> n.startsWith("lib/")), false, Map.of());
        Map<String, byte[]> war = new java.util.LinkedHashMap<>();
        SampleArchives.select(classes, n -> n.startsWith("app/")).forEach((n, b) -> war.put("WEB-INF/classes/" + n, b));
        war.put("WEB-INF/lib/lib.jar", lib);
        Path file = tmp.resolve("app.war");
        Files.write(file, SampleArchives.zip(war, n -> false));
        lens = new JavaLens(new JavaLensHome(tmp.resolve("home")), false);
        lens.workspace().open(file).get(60, TimeUnit.SECONDS);
        for (int i = 0; i < 400 && (lens.workspace().isIndexing() || index().findType("lib/Base").isEmpty()); i++) {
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

    private static Sym type(String name) {
        return index().findType(name).orElseThrow();
    }

    private static Sym member(String type, String name) {
        return index().members(type(type)).stream().filter(m -> m.name().equals(name)).findFirst().orElseThrow();
    }

    private static List<Node> below(Hierarchy h, Node n) {
        return h.below(n, 100, () -> false).nodes();
    }

    private static List<String> names(List<Node> nodes) {
        return nodes.stream().map(Node::name).toList();
    }

    @Test
    void aFullTypeHierarchyGoesFromTheHighestTypeDownToTheSubtypes() {
        Hierarchy h = new Hierarchy(index(), Question.of(Kind.TYPE, type("lib/Base"), true));
        Node object = h.top();
        assertThat(object.name()).isEqualTo("Object");
        assertThat(object.sym()).isNull();
        assertThat(object.detail()).isEqualTo("java.lang · not in the open archives");
        Node base = below(h, object).get(0);
        assertThat(base.role()).isEqualTo(Role.SELF);
        List<Node> under = below(h, base);
        assertThat(names(under)).containsExactly("Store", "FileStore", "LibStore");
        assertThat(under).extracting(Node::role).containsExactly(Role.IMPLEMENTS, Role.SUBTYPE, Role.SUBTYPE);
        assertThat(under.get(0).isLeaf()).as("the other classes behind the interface are not asked for").isTrue();
        assertThat(h.summary(h.below(base, 100, () -> false))).isEqualTo("2 subtypes");
        assertThat(under.get(1).qualified()).isEqualTo("app.FileStore");
    }

    @Test
    void onlyWhatIsAboveOrOnlyWhatIsBelow() {
        Question q = Question.of(Kind.TYPE, type("app/FileStore"), true);
        Hierarchy above = new Hierarchy(index(), q.with(Part.SUPERTYPES));
        assertThat(above.top().name()).isEqualTo("FileStore");
        List<Node> supers = below(above, above.top());
        assertThat(names(supers)).containsExactly("Base");
        assertThat(names(below(above, supers.get(0)))).containsExactlyInAnyOrder("Object", "Store");
        assertThat(above.summary(new Level(supers, 1))).isEqualTo("3 supertypes");

        Hierarchy store = new Hierarchy(index(), Question.ofType("lib/Store", true).with(Part.SUBTYPES));
        Node base = below(store, store.top()).get(0);
        assertThat(base.name()).isEqualTo("Base");
        assertThat(names(below(store, base))).containsExactly("FileStore", "LibStore");
    }

    @Test
    void aTypeOfTheJdkHasTheTypesOfTheArchivesBelowIt() {
        Hierarchy h = new Hierarchy(index(), Question.ofType("java/lang/Object", true));
        assertThat(names(below(h, h.top()))).contains("Base", "Main", "FileStore.Inner");
        Level cut = h.below(h.top(), 2, () -> false);
        assertThat(cut.nodes()).hasSize(2);
        assertThat(cut.total()).isGreaterThan(3);
    }

    @Test
    void withoutLibrariesOnlyThoseStayThatLeadToTheApplication() {
        Hierarchy h = new Hierarchy(index(), Question.of(Kind.TYPE, type("lib/Store"), false).with(Part.SUBTYPES));
        List<Node> first = below(h, h.top());
        assertThat(names(first)).as("a library type with an application type below it").containsExactly("Base");
        assertThat(names(below(h, first.get(0)))).containsExactly("FileStore");
        assertThat(h.summary(new Level(first, 1))).isEqualTo("1 subtype");
    }

    @Test
    void callersAreListedOnceWithAllTheirLinesAndAlsoThoseThroughAnInterface() {
        Sym save = member("app/FileStore", "save");
        Hierarchy h = new Hierarchy(index(), Question.of(Kind.CALLERS, save, true));
        assertThat(h.top().name()).isEqualTo("save(String)");
        List<Node> callers = below(h, h.top());
        assertThat(names(callers)).containsExactlyInAnyOrder("toString()", "direct(FileStore)", "through(Store)", "both()");
        Node through = callers.stream().filter(n -> n.name().startsWith("through")).findFirst().orElseThrow();
        assertThat(through.lines()).hasSize(2);
        assertThat(through.detail()).isEqualTo("Main · lines " + through.lines().get(0) + ", " + through.lines().get(1) + " · through Store");
        assertThat(callers.get(callers.size() - 1).name()).as("libraries come last").isEqualTo("both()");
        // The direct ones are what Find Usages finds.
        List<Sym> usages = index().usages(save, () -> false).stream().map(Usage::from).distinct().toList();
        assertThat(callers.stream().filter(n -> !n.detail().contains("through ")).map(Node::sym)).containsExactlyInAnyOrderElementsOf(usages);

        Hierarchy own = new Hierarchy(index(), Question.of(Kind.CALLERS, save, false));
        assertThat(names(below(own, own.top()))).doesNotContain("both()");
    }

    @Test
    void aMethodThatIsFurtherUpIsMarkedAndNotOpenedAgain() {
        Hierarchy h = new Hierarchy(index(), Question.of(Kind.CALLERS, member("app/FileStore", "loop"), true));
        List<Node> callers = below(h, h.top());
        Node again = callers.stream().filter(n -> n.name().startsWith("loop")).findFirst().orElseThrow();
        assertThat(again.isRecursive()).isTrue();
        assertThat(again.isLeaf()).isTrue();
        assertThat(below(h, again)).isEmpty();
        Node save = callers.stream().filter(n -> n.name().startsWith("save")).findFirst().orElseThrow();
        assertThat(save.isRecursive()).isFalse();
        assertThat(below(h, save)).isNotEmpty();
    }

    @Test
    void aFieldHasReadersAndWriters() {
        Hierarchy h = new Hierarchy(index(), Question.of(Kind.CALLERS, member("app/FileStore", "count"), true));
        assertThat(below(h, h.top())).extracting(n -> n.name() + " " + n.detail().replaceAll(".* · ", ""))
                .containsExactlyInAnyOrder("save(String) reads and writes", "size() reads");
        assertThat(Question.of(Kind.CALLEES, member("app/FileStore", "count"), true).impossible()).contains("Only a method");
        assertThat(Question.of(Kind.CALLERS, type("app/Main"), true).impossible()).contains("Only a method or a field");
        assertThat(Question.of(Kind.CALLERS, member("app/FileStore", "count"), true).impossible()).isNull();
    }

    @Test
    void calleesComeInTheOrderOfTheLinesAndAlsoFromLambdas() {
        Hierarchy h = new Hierarchy(index(), Question.of(Kind.CALLEES, member("app/FileStore", "toString"), true));
        List<Node> callees = below(h, h.top());
        assertThat(names(callees)).containsExactlyInAnyOrder("Inner(Consumer)", "text()", "save(String)");
        assertThat(callees).as("the constructor of Object is no news").noneMatch(n -> n.type().equals("java/lang/Object"));
        Node inner = callees.stream().filter(n -> n.name().startsWith("Inner")).findFirst().orElseThrow();
        Node accept = below(h, inner).get(0);
        assertThat(accept.sym()).isNull();
        assertThat(accept.name()).isEqualTo("accept(Object)");
        assertThat(accept.qualified()).isEqualTo("java.util.function.Consumer.accept(Object)");
        assertThat(accept.isLeaf()).isTrue();

        Hierarchy own = new Hierarchy(index(), Question.of(Kind.CALLEES, inner.sym(), false));
        assertThat(below(own, own.top())).as("without libraries and the JDK").isEmpty();
    }

    @Test
    void aMethodWithoutCodeLeadsToThoseThatImplementIt() {
        Hierarchy h = new Hierarchy(index(), Question.of(Kind.CALLEES, member("app/Main", "through"), true));
        Node save = below(h, h.top()).get(0);
        assertThat(Signatures.javaName(save.type())).isEqualTo("lib.Store");
        List<Node> behind = below(h, save);
        assertThat(behind).extracting(Node::type).containsExactlyInAnyOrder("app/FileStore", "lib/LibStore");
        assertThat(behind).allMatch(n -> n.role() == Role.IMPLEMENTATION);
    }

    @Test
    void aQuestionIsAskedAgainOfANewIndex() {
        Question q = Question.of(Kind.CALLERS, member("app/FileStore", "save"), true);
        assertThat(new Hierarchy(index(), q).renewed()).isEqualTo(q);
        assertThat(new Hierarchy(WorkspaceIndex.EMPTY, q).renewed()).isNull();
        assertThat(new Hierarchy(WorkspaceIndex.EMPTY, Question.ofType("java/util/List", true)).renewed()).isNotNull();
    }
}

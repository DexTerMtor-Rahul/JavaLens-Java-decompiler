package com.javalens.fx;

import com.javalens.fx.components.Availability;
import com.javalens.fx.components.code.CodeView;
import com.javalens.testkit.SampleArchives;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Where the program starts, the ways from there to what was selected, and what comes next. */
class CallTracePanelTest {
    @TempDir
    static Path tmp;
    static Path jar;
    Path home;

    @BeforeAll
    static void archives() throws IOException {
        jar = tmp.resolve("shop.jar");
        Files.write(jar, SampleArchives.jar(SampleArchives.compile(Map.of(
                "shop/Store.java", "package shop; public interface Store { void save(String s); int size(); }",
                "shop/FileStore.java", "package shop; public class FileStore implements Store { public void save(String s) { check(s); } void check(String s) { } public int size() { return 0; } }",
                "shop/Orders.java", """
                        package shop;
                        public class Orders {
                            private final Store store = new FileStore();
                            public void place(String s) {
                                store.save(s);
                                store.size();
                            }
                            void again(String s) {
                                place(s);
                            }
                        }
                        """,
                "shop/Main.java", """
                        package shop;
                        public class Main {
                            public static void main(String[] a) {
                                Orders orders = new Orders();
                                orders.place("x");
                                other(a);
                            }
                            static void other(String[] a) {
                                new Orders().again("y");
                            }
                            void unused() {
                                other(null);
                            }
                        }
                        """)), false, Map.of()));
    }

    @BeforeEach
    void ownHome(TestInfo t) {
        home = tmp.resolve(t.getTestMethod().orElseThrow().getName());
    }

    // ------------------------------------------------------------------ helpers

    private static TreeView<?> tree(String name) {
        return App.visible().stream().filter(n -> n instanceof TreeView && name.equals(n.getAccessibleText())).map(n -> (TreeView<?>) n)
                .findFirst().orElseThrow(() -> new AssertionError("No list is called " + name));
    }

    private static TreeView<?> starts() {
        return tree("Starting points");
    }

    private static TreeView<?> trace() {
        return tree("Call trace");
    }

    /** The texts of each row, from top to bottom. */
    private static List<String> rows(TreeView<?> t) {
        return t.lookupAll(".tree-cell").stream().filter(c -> c.isVisible() && !((javafx.scene.control.TreeCell<?>) c).isEmpty())
                .sorted(java.util.Comparator.comparingDouble(Node::getLayoutY)).map(c -> String.join("|", c.lookupAll(".label").stream()
                        .filter(Node::isVisible).map(l -> ((Labeled) l).getText()).filter(s -> s != null && !s.isBlank()).toList())).toList();
    }

    private static void rowsCome(App app, String tree, String... wanted) {
        Fx.await("rows " + String.join(", ", wanted), () -> {
            app.layout();
            return App.visible().stream().anyMatch(n -> n instanceof TreeView && tree.equals(n.getAccessibleText()))
                    && List.of(wanted).stream().allMatch(w -> rows(tree(tree)).stream().anyMatch(r -> r.contains(w)));
        });
    }

    private static Node row(TreeView<?> t, String text) {
        return t.lookupAll(".tree-cell").stream().filter(c -> c.isVisible() && c.lookupAll(".label").stream()
                .anyMatch(l -> l.isVisible() && String.valueOf(((Labeled) l).getText()).equals(text))).findFirst().orElseThrow(() -> new AssertionError("No row " + text + " in " + rows(t)));
    }

    private static <T> void select(TreeView<T> t, String text) {
        for (int i = 0; i < t.getExpandedItemCount(); i++) {
            t.scrollTo(0);
            TreeItem<T> item = t.getTreeItem(i);
            Node cell = t.lookupAll(".tree-cell").stream().filter(c -> item.equals(((javafx.scene.control.TreeCell<?>) c).getTreeItem())).findFirst().orElse(null);
            if (cell != null && cell.lookupAll(".label").stream().anyMatch(l -> text.equals(((Labeled) l).getText()))) {
                t.requestFocus();
                t.getSelectionModel().select(i);
                return;
            }
        }
        throw new AssertionError("No row " + text + " in " + rows(t));
    }

    private static TreeItem<?> unfold(App app, TreeView<?> t, String text) {
        select(t, text);
        TreeItem<?> i = t.getSelectionModel().getSelectedItem();
        i.setExpanded(true);
        app.layout();
        return i;
    }

    private static void title(String name, String numbers) {
        String[] now = {""};
        try {
            Fx.await(name + " with " + numbers, () -> {
                now[0] = App.visible().stream().filter(n -> n.getStyleClass().contains("jl-trace-head")).flatMap(n -> n.lookupAll(".label").stream())
                        .map(l -> ((Labeled) l).getText()).collect(java.util.stream.Collectors.joining("|"));
                return now[0].startsWith(name + "|" + numbers);
            });
        } catch (AssertionError e) {
            throw new AssertionError(e.getMessage() + ", but " + now[0]);
        }
    }

    private static void ask(App app, String file, String at) {
        CodeView v = app.code(file);
        app.members();
        App.caret(v, at);
        app.run("callTrace");
    }

    // ------------------------------------------------------------------ tests

    @Test
    void aMethodHasItsStartingPointsTheWayAndWhatItCallsNext() {
        Fx.run(() -> {
            try (App app = new App(home).open(jar)) {
                app.run("tw.calltrace");
                assertThat(App.says("Put the caret on a class, method or field and press Ctrl+Shift+H.")).isTrue();
                ask(app, "Orders.class", "place(String");
                rowsCome(app, "Starting points", "Main.main", "Main.unused");
                assertThat(rows(starts())).as("the kinds in their order").first().asString().startsWith("Main method");
                assertThat(rows(starts())).anyMatch(r -> r.startsWith("No caller found")).anyMatch(r -> r.contains("Main.main") && r.contains("1 step")).anyMatch(r -> r.contains("Main.unused") && r.contains("3 steps"));
                title("Orders.place(String)", "2 starting points · 4 methods on the way · ");
                rowsCome(app, "Call trace", "Main.main", "Orders.place", "Calls next", "save(String)", "size()", "+1 way");
                assertThat(rows(trace()).get(0)).as("numbered from the start").contains("1|").contains("line 5 · shop");
                assertThat(rows(trace()).get(1)).contains("2|").contains("the target");

                select(trace(), "Main.main");
                Fx.press(trace(), KeyCode.ENTER);
                CodeView main = app.code();
                Fx.await("the line of the call", () -> "place".equals(main.selectedText()));

                select(starts(), "Main.unused");
                rowsCome(app, "Call trace", "Main.unused", "Main.other", "Orders.again", "Orders.place", "save(String)");
            }
        });
    }

    @Test
    void otherWaysAndNextCallsUnfold() {
        Fx.run(() -> {
            try (App app = new App(home).open(jar)) {
                ask(app, "Orders.class", "place(String");
                rowsCome(app, "Call trace", "+1 way", "save(String)");
                Fx.click(App.find("Maximize the panel"));
                app.layout();
                unfold(app, trace(), "Main.main");
                rowsCome(app, "Call trace", "or Main.other");
                Fx.press(trace(), KeyCode.DOWN);
                Fx.press(trace(), KeyCode.ENTER); // unfolds the way
                rowsCome(app, "Call trace", "or Main.other", "Orders.again");
                assertThat(rows(trace())).as("the way goes on to the target").filteredOn(r -> r.contains("Orders.place")).hasSize(2);

                unfold(app, trace(), "save(String)");
                rowsCome(app, "Call trace", "implements it");
                TreeItem<?> implementation = trace().getSelectionModel().getSelectedItem().getChildren().get(0);
                implementation.setExpanded(true);
                rowsCome(app, "Call trace", "check(String)");
            }
        });
    }

    @Test
    void theFilterKeepsTheTraceAndSaysWhenNothingMatches() {
        Fx.run(() -> {
            try (App app = new App(home).open(jar)) {
                ask(app, "Orders.class", "place(String");
                rowsCome(app, "Starting points", "Main.main", "Main.unused");
                TextField box = App.field("Filter the starting points");
                box.setText("unus");
                app.layout();
                assertThat(rows(starts())).noneMatch(r -> r.contains("Main.main")).anyMatch(r -> r.contains("unus"));
                assertThat(rows(trace())).as("the trace that was looked at stays").anyMatch(r -> r.contains("Main.main"));
                box.setText("nothing like it");
                app.layout();
                assertThat(App.says("No starting point contains that text.")).isTrue();
                Fx.press(box, KeyCode.ESCAPE);
                rowsCome(app, "Starting points", "Main.main", "Main.unused");
            }
        });
    }

    @Test
    void aClassAFieldAndAVariableHaveATraceToo() {
        Fx.run(() -> {
            try (App app = new App(home).open(jar)) {
                ask(app, "Orders.class", "Orders {");
                title("Orders", "2 starting points");
                rowsCome(app, "Call trace", "Its methods and what they call", "again(String)", "place(String)");
                CodeView v = app.code("Orders.class");
                App.caret(v, "store.save");
                app.run("callTrace");
                title("Orders.store", "2 starting points · 6 methods on the way");
                rowsCome(app, "Call trace", "Orders.store", "Called on it", "in 1 method");
                ask(app, "Main.class", "orders.place");
                title("Orders, the class of orders", "2 starting points");
                Fx.click(App.find("Back to the call trace before"));
                title("Orders.store", "2 starting points · 6 methods on the way");
                Fx.click(App.find("Back to the call trace before"));
                title("Orders", "2 starting points");
                Fx.click(App.find("Forward to the call trace after"));
                title("Orders.store", "2 starting points · 6 methods on the way");
                assertThat(Availability.isAvailable((Button) App.find("Stop the search"))).as("nothing runs").isFalse();
            }
        });
    }

    @Test
    void theMenuAsksOnAndCopiesAStackTrace() {
        Fx.run(() -> {
            try (App app = new App(home).open(jar)) {
                ask(app, "Orders.class", "place(String");
                rowsCome(app, "Starting points", "Main.unused");
                select(starts(), "Main.unused");
                rowsCome(app, "Call trace", "Main.other");
                List<MenuItem> m = App.contextMenu(row(starts(), "Main.unused"));
                assertThat(m).extracting(MenuItem::getText).contains("Open", "Open Beside", "Go to Its Declaration", "Show Call Trace", "Callers", "Callees", "Find Usages", "Copy as Stack Trace");
                App.pick(App.item(m, "Copy as Stack Trace"));
                assertThat(Clipboard.getSystemClipboard().getString()).startsWith("Call trace to shop.Orders.place(String)\n\tat shop.Orders.place(Orders.java")
                        .endsWith("\tat shop.Main.unused(Main.java:12)\n");
                app.run("pasteTrace");
                App.awaitText("Call trace to Orders.place(String)");
                assertThat(App.says("4 calls")).isTrue();

                app.run("tw.calltrace");
                select(trace(), "Main.other");
                App.pick(App.item(App.contextMenu(row(trace(), "Main.other")), "Show Call Trace"));
                title("Main.other(String[])", "2 starting points");
            }
        });
    }

    @Test
    void manyStartingPointsComeInParts() throws IOException {
        StringBuilder many = new StringBuilder("package shop; public class Many { static void log() { }\n");
        for (int i = 0; i < 620; i++) {
            many.append("void m").append(i).append("() { log(); }\n");
        }
        Path file = tmp.resolve("many.jar");
        Files.write(file, SampleArchives.jar(SampleArchives.compile(Map.of("shop/Many.java", many.append("}").toString())), false, Map.of()));
        Fx.run(() -> {
            try (App app = new App(home).open(file)) {
                ask(app, "Many.class", "log() {");
                title("Many.log()", "620 starting points");
                TreeItem<?> group = starts().getRoot().getChildren().get(0);
                assertThat(group.getChildren()).as("500 and the row for more").hasSize(501);
                app.layout();
                ((javafx.scene.control.skin.VirtualFlow<?>) starts().lookup(".virtual-flow")).scrollPixels(1e6); // as the wheel does
                rowsCome(app, "Starting points", "First 500 of 620 shown. Show more");
                Fx.press(starts(), KeyCode.HOME);
                rowsCome(app, "Starting points", "Many.m0");
                Fx.press(starts(), KeyCode.END);
                rowsCome(app, "Starting points", "First 500 of 620 shown. Show more");
                Fx.press(starts(), KeyCode.ENTER);
                app.layout();
                assertThat(group.getChildren()).hasSize(620);
                assertThat(rows(trace())).as("the first of the new ones is selected").anyMatch(r -> r.contains("Many.m500"));
            }
        });
    }

    @Test
    void atTheSideTheListsStandOnTopOfEachOther() {
        Fx.run(() -> {
            try (App app = new App(home).open(jar)) {
                ask(app, "Orders.class", "place(String");
                rowsCome(app, "Call trace", "Main.main", "Calls next");
                assertThat(starts().localToScene(0, 0).getX()).isLessThan(trace().localToScene(0, 0).getX());
                App.pick(App.item(App.menuOf("Call Trace: more actions"), "Move to Right"));
                rowsCome(app, "Call trace", "Main.main", "Calls next");
                assertThat(starts().localToScene(0, 0).getY()).isLessThan(trace().localToScene(0, 0).getY());
                assertThat(trace().getWidth()).isGreaterThan(200);
                rowsCome(app, "Starting points", "Main.main");
            }
        });
    }

    @Test
    void theTraceGoesWithItsArchive() {
        Fx.run(() -> {
            try (App app = new App(home).open(jar)) {
                ask(app, "Orders.class", "place(String");
                rowsCome(app, "Call trace", "Main.main");
                app.lens.workspace().close(app.lens.workspace().roots().get(0));
                App.awaitText("Orders.place(String) is not in the open archives any more.");
            }
        });
    }

    @Test
    void aClassInTheHierarchyOffersItsCallTrace() {
        Fx.run(() -> {
            try (App app = new App(home).open(jar)) {
                CodeView v = app.code("Orders.class");
                app.members();
                App.caret(v, "Orders {");
                app.run("typeHierarchy");
                App.awaitText("subtypes");
                Fx.click(App.find("Callers"));
                app.layout();
                Fx.click(App.find("Show Call Trace"));
                title("Orders", "2 starting points");
            }
        });
    }
}

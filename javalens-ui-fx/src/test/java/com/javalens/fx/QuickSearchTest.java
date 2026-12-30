package com.javalens.fx;

import com.javalens.fx.components.RowView;
import com.javalens.fx.components.code.CodeView;
import com.javalens.testkit.SampleArchives;
import com.javalens.ui.common.platform.Keybindings;
import javafx.scene.Node;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Shift Shift, and the usages under a line of code. */
class QuickSearchTest {
    @TempDir
    static Path tmp;
    static Path ear;
    Path home;

    @BeforeAll
    static void archives() throws IOException {
        ear = SampleArchives.writeOrderServiceEar(tmp.resolve("order-service.ear"));
    }

    @BeforeEach
    void ownHome(TestInfo t) {
        home = tmp.resolve(t.getTestMethod().orElseThrow().getName());
    }

    private static TextField box() {
        return App.field("Quick search");
    }

    private static boolean isOpen() {
        return App.has("Quick search");
    }

    private static ListView<?> list(String name) {
        return (ListView<?>) App.visible().stream().filter(n -> n instanceof ListView && name.equals(n.getAccessibleText())).findFirst().orElse(null);
    }

    private static List<String> rows() {
        ListView<?> l = list("Results");
        if (l == null) {
            return List.of();
        }
        Fx.layout(l.getScene().getRoot());
        return SearchTest.rows(l);
    }

    private static void awaitRow(String text) {
        Fx.await("a row with " + text, () -> rows().stream().anyMatch(r -> r.contains(text)));
    }

    private static String selected() {
        return list("Results").lookupAll(".indexed-cell").stream().filter(c -> c instanceof javafx.scene.control.ListCell<?> l && l.isSelected() && l.getGraphic() instanceof RowView)
                .map(c -> ((RowView) ((javafx.scene.control.ListCell<?>) c).getGraphic()).content().text()).findFirst().orElse(null);
    }

    private static void open(App app) {
        app.run(Keybindings.QUICK_SEARCH);
    }

    @Test
    void aClassIsTwoKeysAway() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                open(app);
                assertThat(box().getScene().getFocusOwner()).isSameAs(box());
                box().setText("OrdServ");
                Fx.press(box(), KeyCode.ENTER); // before the results are there
                CodeView v = app.code();
                assertThat(isOpen()).isFalse();
                Fx.await("the class", () -> v.selectedText().equals("OrderService"));
                assertThat(App.focus()).isSameAs(v);
            }
        });
    }

    @Test
    void aResultLeadsToItsTypeHierarchy() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                open(app);
                box().setText("OrderRepository");
                awaitRow("OrderRepository");
                Fx.layout(list("Results").getScene().getRoot());
                Node row = list("Results").lookupAll(".list-cell").stream().filter(c -> c instanceof javafx.scene.control.ListCell<?> l && l.isSelected()).findFirst().orElseThrow();
                App.item(App.contextMenu(row), "Type Hierarchy").fire();
                assertThat(isOpen()).isFalse();
                Fx.await("the types below it", () -> App.has("Hierarchy") && App.says("OrderRepository"));
            }
        });
    }

    @Test
    void theArrowsPassTheHeadings() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                open(app);
                box().setText("placeOrder");
                awaitRow("Members");
                Fx.await("all of it", () -> rows().stream().anyMatch(r -> r.startsWith("Search the code and the references")));
                assertThat(selected()).startsWith("PlaceOrderCommand");
                Fx.press(box(), KeyCode.DOWN);
                rows();
                assertThat(selected()).as("not the heading").startsWith("placeOrder(");
                Fx.press(box(), KeyCode.UP);
                Fx.press(box(), KeyCode.UP);
                rows();
                assertThat(selected()).as("round to the last one").startsWith("Search the code and the references");
                Fx.press(box(), KeyCode.ENTER);
                assertThat(isOpen()).isFalse();
                assertThat(SearchTest.box().getText()).isEqualTo("placeOrder");
                Fx.await("the panel searched everything", () -> App.has("Code, 11"));
            }
        });
    }

    @Test
    void commandsAndLines() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                CodeView v = app.code("OrderService.class");
                app.members();
                open(app);
                box().setText("> split");
                awaitRow("Split Right");
                Fx.press(box(), KeyCode.ENTER);
                assertThat(app.workbench.editors().isSplit()).isTrue();

                open(app);
                assertThat(box().getText()).as("a command is done, so it doesn't come back").isEmpty();
                assertThat(rows()).contains("Recent files");
                box().setText("> stop index");
                awaitRow("Stop Indexing");
                assertThat(rows().get(0)).as("a command that can't run says why").contains("Nothing is being indexed");
                box().setText(":7");
                awaitRow("Go to line 7");
                Fx.press(box(), KeyCode.ENTER);
                CodeView now = app.code();
                Fx.await("line 7", () -> App.says("Ln 7:1"));
                assertThat(now.document().text()).isEqualTo(v.document().text());
                app.run("back");
                assertThat(App.says("Ln 7:1")).as("Back returns").isFalse();
            }
        });
    }

    @Test
    void keysOfTheOtherSearchesWorkInTheBox() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.run("gotoClass");
                assertThat(SearchTest.chosen()).isEqualTo("Types");
                box().setText("OrderService");
                awaitRow("OrderService");
                Fx.press(box(), KeyCode.N, KeyCode.CONTROL, KeyCode.SHIFT);
                assertThat(SearchTest.chosen()).isEqualTo("Files");
                Fx.press(box(), KeyCode.N, KeyCode.CONTROL);
                awaitRow("OrderService");
                Fx.press(box(), KeyCode.F7, KeyCode.ALT);
                assertThat(isOpen()).isFalse();
                Fx.await("its usages", () -> SearchTest.results("Usages") != null);

                app.run("gotoSymbol");
                box().setText("placeOrder");
                awaitRow("placeOrder(");
                Fx.press(box(), KeyCode.F, KeyCode.CONTROL, KeyCode.SHIFT);
                assertThat(isOpen()).isFalse();
                assertThat(SearchTest.chosen()).isEqualTo("Code");
                SearchTest.awaitRows("placeOrder");
            }
        });
    }

    @Test
    void withoutATextItOffersWhatWasOpenBefore() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                open(app);
                assertThat(App.says("Type to find types, members, strings and files.")).isTrue();
                Fx.press(box(), KeyCode.ESCAPE);
                assertThat(isOpen()).isFalse();
                app.code("OrderService.class");
                app.code("web.xml");
                open(app);
                assertThat(rows()).contains("Recent files").anyMatch(r -> r.startsWith("OrderService"));
                box().setText("servlet-name");
                awaitRow("<servlet-name>orders</servlet-name>");
                assertThat(rows()).as("a line of a file declares nothing").noneMatch(r -> r.contains("declaration"));
                Fx.press(box(), KeyCode.ESCAPE);
                open(app);
                assertThat(box().getText()).as("it starts with what was asked last").isEqualTo("servlet-name");
                assertThat(box().getSelectedText()).isEqualTo("servlet-name");
                box().setText("web");
                awaitRow("web.xml");
                Fx.press(box(), KeyCode.ENTER, KeyCode.CONTROL);
                // The row can still be one for the letters before; the key then counts once the new ones are there.
                Fx.await("Ctrl+Enter opens beside", () -> app.workbench.editors().isSplit());
            }
        });
    }

    @Test
    void theHintOverAMethodShowsItsUsagesInPlace() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                CodeView v = app.code("OrderService.class");
                app.members();
                App.caret(v, "placeOrder(");
                app.run("showUsages");
                Fx.await("the usages", () -> list("Usages") != null && !list("Usages").getItems().isEmpty());
                assertThat(App.says("Usages of placeOrder()")).isTrue();
                int n = list("Usages").getItems().size();
                Fx.await("lines of the source", () -> {
                    Fx.layout(list("Usages").getScene().getRoot());
                    return SearchTest.rows(list("Usages")).stream().anyMatch(r -> r.contains(".placeOrder("));
                });
                Fx.click(App.find("Open in Search"));
                Fx.await("the same in the panel", () -> SearchTest.results("Usages") != null && App.says(n + " results in"));

                app.workbench.editors().focus();
                app.run("showUsages");
                Fx.await("the usages again", () -> list("Usages") != null && !list("Usages").getItems().isEmpty());
                Fx.press(list("Usages").getScene().getFocusOwner(), KeyCode.ESCAPE);
                assertThat(list("Usages")).as("Esc closes it").isNull();
                assertThat(App.focus()).isSameAs(v);

                app.run("showUsages");
                Fx.await("and again", () -> list("Usages") != null && !list("Usages").getItems().isEmpty());
                Fx.press(list("Usages"), KeyCode.ENTER);
                assertThat(list("Usages")).isNull();
                Fx.await("the line that calls it", () -> app.code() != v && app.code().selectedText().equals("placeOrder"));
            }
        });
    }

    @Test
    void aNameWithoutASymbolSaysSo() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                CodeView v = app.code("OrderService.class");
                app.members();
                App.caret(v, "package ");
                app.run("usages");
                App.awaitText("No class, method or field here");
                Node at = App.focus();
                assertThat(at).isSameAs(v);

                App.caret(v, "    public Order placeOrder(");
                app.run("usages");
                Fx.await("a line that declares one thing is about that", () -> App.says("Usages of placeOrder(OrderRequest) : Order"));
            }
        });
    }
}

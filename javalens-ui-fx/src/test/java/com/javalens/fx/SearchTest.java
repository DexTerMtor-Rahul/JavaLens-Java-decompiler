package com.javalens.fx;

import com.javalens.fx.components.Menus;
import com.javalens.fx.components.RowView;
import com.javalens.fx.components.TabStrip;
import com.javalens.fx.components.code.CodeView;
import com.javalens.testkit.SampleArchives;
import com.javalens.ui.common.platform.Keybindings;
import com.javalens.ui.common.search.ResultRow;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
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
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The Search panel: one box for every kind of search, and tabs for usages and the security scan. */
class SearchTest {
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

    // ------------------------------------------------------------------ what is on the screen

    static TextField box() {
        return App.field("Search");
    }

    static ToggleButton chip(String kind) {
        return App.visible().stream().filter(n -> n instanceof ToggleButton b && kind.equals(b.getText())).map(ToggleButton.class::cast).findFirst()
                .orElseThrow(() -> new AssertionError("No chip " + kind));
    }

    static String chosen() {
        return App.visible().stream().filter(n -> n instanceof ToggleButton b && b.isSelected() && !b.getText().isEmpty() && n.getParent().getStyleClass().contains("jl-kinds"))
                .map(n -> ((ToggleButton) n).getText()).findFirst().orElse(null);
    }

    @SuppressWarnings("unchecked")
    static TreeView<ResultRow> results(String name) {
        return (TreeView<ResultRow>) App.visible().stream().filter(n -> n instanceof TreeView && name.equals(n.getAccessibleText())).findFirst().orElse(null);
    }

    static TreeView<ResultRow> results() {
        return results("Results");
    }

    /** What the rows on the screen say. */
    static List<String> rows(Node list) {
        List<String> out = new ArrayList<>();
        for (Node n : list.lookupAll(".jl-row")) {
            if (n instanceof RowView r && r.getScene() != null && r.getParent().isVisible() && r.content() != null) {
                out.add(r.content().text());
            }
        }
        return out;
    }

    static Node row(Node list, String text) {
        return list.lookupAll(".jl-row").stream().filter(n -> n.getParent().isVisible() && ((RowView) n).content().text().contains(text)).findFirst().map(Node::getParent)
                .orElseThrow(() -> new AssertionError("No row " + text + " in " + rows(list)));
    }

    static void awaitRows(String text) {
        Fx.await("a row with " + text, () -> {
            TreeView<ResultRow> t = results();
            if (t != null) {
                Fx.layout(t);
            }
            return t != null && rows(t).stream().anyMatch(r -> r.contains(text));
        });
    }

    private static String selected() {
        TreeItem<ResultRow> i = results().getSelectionModel().getSelectedItem();
        return i == null ? null : String.valueOf(i.getValue());
    }

    /** Asks something in the panel, with Enter. */
    private static void search(App app, String command, String text) {
        app.run(command);
        box().setText(text);
        Fx.press(box(), KeyCode.ENTER);
    }

    private static CodeView preview() {
        return App.visible().stream().filter(n -> n instanceof CodeView && "Code of the selected result".equals(n.getAccessibleText())).map(CodeView.class::cast)
                .findFirst().orElse(null);
    }

    // ------------------------------------------------------------------ searching

    @Test
    void theShortcutsLandOnTheirChip() {
        Fx.run(() -> {
            try (App app = new App(home)) {
                assertThat(app.services.commands().unavailable(app.services.commands().get("findInFiles"))).isNotNull();
                app.open(ear);
                for (String[] c : new String[][]{{"findInFiles", "Code"}, {"searchPool", "References"}, {"tw.strings", "Strings"}}) {
                    app.run(c[0]);
                    assertThat(chosen()).isEqualTo(c[1]);
                    assertThat(App.focus()).as(c[0]).isSameAs(box());
                }
                assertThat(App.has("Types, Methods")).as("only References asks which names").isFalse();
                app.run("searchPool");
                assertThat(App.has("Which names to search for: Types, Methods")).isTrue();
            }
        });
    }

    @Test
    void codeIsSearchedOnEnterAndShownBesideTheResults() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.run("findInFiles");
                box().setText("priceOf");
                Fx.await("it asks for Enter", () -> App.says("Press Enter to search the code for “priceOf”"));
                Fx.press(box(), KeyCode.ENTER);
                awaitRows("priceOf");
                Fx.await("the first result is selected", () -> selected() != null && selected().contains("priceOf"));
                Fx.await("its code", () -> preview() != null && !preview().selectedText().isEmpty() || preview() != null && preview().document().text().contains("priceOf"));
                Fx.await("the search has ended", () -> App.says("matches in"));
                assertThat(App.focus()).as("the user can go on typing").isSameAs(box());
                assertThat(app.workbench.editors().current()).as("nothing was opened yet").isNull();

                String first = selected();
                Fx.press(box(), KeyCode.DOWN);
                Fx.press(box(), KeyCode.DOWN);
                assertThat(selected()).isNotEqualTo(first);
                Fx.press(box(), KeyCode.UP);
                Fx.press(box(), KeyCode.UP);
                assertThat(selected()).isEqualTo(first);
                Fx.press(box(), KeyCode.ENTER);
                CodeView v = app.code();
                Fx.await("the match is selected", () -> v.selectedText().equals("priceOf"));
                assertThat(App.focus()).isSameAs(v);
            }
        });
    }

    @Test
    void namesAreFoundWhileTypingAndEveryChipCounts() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.run("tw.search");
                assertThat(chosen()).isEqualTo("All");
                assertThat(App.says("Type to find types")).isTrue();
                box().setText("placeOrder");
                awaitRows("placeOrder(OrderRequest)");
                awaitRows("Types  1"); // every kind comes when it is ready
                assertThat(App.says("Enter also searches the code")).isTrue();
                assertThat(rows(results())).contains("Members  3");
                Fx.press(box(), KeyCode.ENTER);
                Fx.await("the code is searched too", () -> App.has("Code, 11") && App.has("References, 6"));
                // Another chip shows the rest at once, and going back keeps the place.
                Fx.click(chip("References"));
                awaitRows("declaration");
                assertThat(App.says("6 matches in 4 files · 2 declarations, 4 references")).isTrue();
                Fx.click(row(results(), "declaration"));
                String place = selected();
                Fx.click(chip("Members"));
                awaitRows("placeOrderAsync");
                Fx.click(chip("References"));
                awaitRows("declaration");
                assertThat(selected()).isEqualTo(place);
            }
        });
    }

    /** The rows of the question before are still there for a moment; one of them was selected. */
    @Test
    void theFirstResultIsOneOfTheNewQuestion() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.run("tw.strings");
                Fx.await("all strings", () -> App.says(" strings in "));
                app.run(Keybindings.QUICK_SEARCH);
                App.field("Quick search").setText("placeOrder");
                Fx.await("all of it", () -> App.visible().stream().anyMatch(n -> n instanceof RowView r && r.content() != null && r.content().text().startsWith("Search the code")));
                Fx.press(App.field("Quick search"), KeyCode.UP);
                Fx.press(App.field("Quick search"), KeyCode.ENTER);
                Fx.await("everything", () -> App.has("Code, 11") && App.has("References, 6"));
                assertThat(selected()).isEqualTo("PlaceOrderCommand");
                Fx.await("its code", () -> App.has("Code of the selected result")
                        && ((CodeView) App.find("Code of the selected result")).document().text().contains("class PlaceOrderCommand"));
                box().setText("placeOrderA");
                assertThat(App.says("Select a result to see its code here.")).as("nothing is selected now").isTrue();
            }
        });
    }

    @Test
    void anEmptyResultOffersTheWaysOn() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.run("tw.search");
                Fx.click(chip("Types"));
                box().setText("placeOrderAsync");
                Fx.await("nothing", () -> App.says("No type is named like “placeOrderAsync”."));
                app.layout();
                Fx.click(App.find("Search the code"));
                awaitRows("placeOrderAsync");
                assertThat(chosen()).isEqualTo("Code");

                // A field, while References looks for types and methods.
                search(app, "searchPool", "pricing");
                Fx.await("fields are offered", () -> App.visible().stream().anyMatch(n -> String.valueOf(App.nameOf(n)).matches("Show \\d+ fields?")));
                app.layout();
                Fx.click(App.visible().stream().filter(n -> String.valueOf(App.nameOf(n)).matches("Show \\d+ fields?")).findFirst().orElseThrow());
                awaitRows("pricing");
                assertThat(App.has("Which names to search for: Fields")).isTrue();
                assertThat(app.lens.settings().poolKinds).as("an offer isn't a choice for the next time").doesNotContain("FIELD");
            }
        });
    }

    @Test
    void aRegularExpressionThatIsWrongSaysWhy() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.run("findInFiles");
                Fx.press(box(), KeyCode.R, KeyCode.ALT);
                box().setText("place(");
                assertThat(App.says("Not a regular expression: Unclosed group")).isTrue();
                Fx.press(box(), KeyCode.ENTER);
                assertThat(app.services.tasks().running()).isEmpty();
                box().setText("place\\w+\\(");
                Fx.press(box(), KeyCode.ENTER);
                awaitRows("placeOrder(");
            }
        });
    }

    @Test
    void stringsListsAllOfThemAndAPrefixMovesTheChip() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.run("tw.strings");
                Fx.await("all strings", () -> App.says(" strings in "));
                awaitRows("https://orders");
                Fx.click(row(results(), "https://orders"));
                Fx.await("its code", () -> App.has("Code of the selected result")
                        && ((CodeView) App.find("Code of the selected result")).document().text().contains("interface OrderGateway"));
                box().setText("customer");
                Fx.await("fewer", () -> rows(results()).stream().anyMatch(r -> r.contains("customer")));
                box().setText("m:validate");
                awaitRows("validate(");
                assertThat(chosen()).isEqualTo("Members");
            }
        });
    }

    @Test
    void theScopeIsTheFolderTheUserIsOnAndIsGivenBack() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.code("OrderService.class");
                app.members();
                app.run("selectInProject");
                Fx.await("the class is selected", () -> App.focus() instanceof TreeView);
                @SuppressWarnings("unchecked")
                TreeView<Object> project = (TreeView<Object>) App.focus();
                Fx.press(project, KeyCode.LEFT); // its package
                app.run("findInFiles");
                assertThat(App.has("Where to search: com.acme.order.service")).isTrue();
                box().setText("return");
                Fx.press(box(), KeyCode.ENTER);
                awaitRows("return");
                Fx.await("the end", () -> App.says("matches in"));
                assertThat(rows(results())).noneMatch(r -> r.contains("com.acme.order.model"));

                app.workbench.editors().focus();
                app.run("findInFiles");
                assertThat(App.has("Where to search: Everywhere")).as("the next search isn't about the package").isTrue();
                App.pick(App.item(App.menuOf("Where to search: Everywhere"), "order-web.war"));
                app.workbench.editors().focus();
                app.run("findInFiles");
                assertThat(App.has("Where to search: order-web.war")).as("what the user chose stays").isTrue();
            }
        });
    }

    @Test
    void librariesAreOneSettingForAllSearches() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.run("tw.search");
                CheckBox c = (CheckBox) App.find("Include libraries");
                assertThat(c.isSelected()).isTrue();
                c.setSelected(false);
                assertThat(app.lens.settings().includeLibrariesInSearch).isFalse();
                box().setText("OrderGateway");
                Fx.await("it is in a library", () -> App.has("Include libraries") && App.says("Nothing matches") || App.says("Press Enter to search the code and the references"));
                app.run("tw.security");
                assertThat(((CheckBox) App.find("Include libraries")).isSelected()).isFalse();
            }
        });
    }

    // ------------------------------------------------------------------ the results

    @Test
    void theMenuIsTheSameForEveryKindOfResult() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                List<String> expected = null;
                for (String[] c : new String[][]{{"findInFiles", "placeOrder"}, {"searchPool", "placeOrder"}, {"tw.strings", "customer"}}) {
                    search(app, c[0], c[1]);
                    awaitRows(c[1]);
                    Fx.await("the end", () -> app.services.tasks().running().isEmpty());
                    app.layout();
                    Node r = rowOfResult(c[1]);
                    Fx.click(r);
                    List<MenuItem> m = App.contextMenu(r);
                    List<String> labels = m.stream().map(MenuItem::getText).filter(java.util.Objects::nonNull)
                            .map(t -> t.replace(" of This String", "").replace("Value", "Name").replace("for This String", "for This Name")).toList();
                    expected = expected == null ? labels : expected;
                    assertThat(labels).as(c[0]).isEqualTo(expected).contains("Open", "Open Beside", "Find Usages", "References Only", "Copy Line", "Copy All Results",
                            "Remove from Results", "Expand All", "Collapse All");
                    assertThat(Menus.reason(App.item(m, "References Only")) == null).as(c[0]).isEqualTo(c[0].equals("searchPool"));
                }
            }
        });
    }

    private static Node rowOfResult(String text) {
        return results().lookupAll(".jl-row").stream().filter(n -> n.getParent().isVisible() && ((RowView) n).content().line() > 0
                && ((RowView) n).content().text().contains(text)).findFirst().map(Node::getParent).orElseThrow(() -> new AssertionError("No line in " + rows(results())));
    }

    @Test
    void resultsCanBeCopiedAndRemoved() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                search(app, "findInFiles", "placeOrder");
                Fx.await("the end", () -> App.says("11 matches in"));
                awaitRows("placeOrder");
                Node r = rowOfResult("placeOrder");
                Fx.click(r);
                App.pick(App.item(App.contextMenu(r), "Copy All Results"));
                assertThat(Clipboard.getSystemClipboard().getString().lines()).hasSize(11).allMatch(l -> l.toLowerCase().contains("placeorder")).anyMatch(l -> l.matches("com\\.acme\\..*:\\d+\t.*"));
                Fx.press(results(), KeyCode.DELETE);
                Fx.await("one less", () -> App.says("10 matches in"));
                assertThat(results().getSelectionModel().isEmpty()).as("the next one is selected").isFalse();
                Fx.press(results(), KeyCode.ESCAPE);
                assertThat(App.focus()).as("back to the editor area").isNotSameAs(results());
            }
        });
    }

    @Test
    void referencesOnlyLeavesOutTheDeclarations() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                search(app, "searchPool", "placeOrder");
                awaitRows("declaration");
                Node r = row(results(), "declaration");
                Fx.click(r);
                App.pick(App.item(App.contextMenu(r), "References Only"));
                Fx.await("only those", () -> App.says("0 declarations, 4 references"));
                assertThat(App.has("Which names to search for: Types, Methods, used")).isTrue();
                assertThat(app.lens.settings().poolDeclarations).isTrue();
            }
        });
    }

    // ------------------------------------------------------------------ usages, scan, history

    private static TabStrip.Tab tab(String name) {
        return App.visible().stream().filter(n -> n instanceof TabStrip && "Searches".equals(n.getAccessibleText())).flatMap(n -> ((TabStrip) n).tabs().stream())
                .filter(t -> t.name().equals(name)).findFirst().orElse(null);
    }

    @Test
    void usagesOpenInATabThatCanBePinned() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                CodeView v = app.code("OrderService.class");
                app.members();
                App.caret(v, "placeOrder(");
                app.run("usages");
                Fx.await("the usages", () -> results("Usages") != null && rows(results("Usages")).stream().anyMatch(r -> r.contains("placeOrder")));
                assertThat(App.says("Usages of placeOrder(OrderRequest) : Order")).isTrue();
                assertThat(tab("placeOrder()")).isNotNull();
                assertThat(App.focus()).isSameAs(results("Usages"));
                App.pick(App.item(App.menuOf("Search: more actions"), "Pin These Results"));

                app.workbench.editors().focus();
                App.caret(v, "OrderRepository repository");
                app.run("usages");
                Fx.await("another tab", () -> tab("OrderRepository") != null);
                assertThat(tab("placeOrder()")).as("the pinned one stays").isNotNull();
                Fx.await("kinds to choose from", () -> App.visible().stream().anyMatch(n -> String.valueOf(App.nameOf(n)).startsWith("Declared as, ")));
                app.run("gotoClass");
                App.field("Quick search").setText("OrderService");
                Fx.press(App.field("Quick search"), KeyCode.ENTER);
                Fx.await("the class", () -> app.code().selectedText().equals("OrderService"));
                app.run("usages");
                Fx.await("more kinds", () -> tab("OrderService") != null && App.visible().stream().anyMatch(n -> String.valueOf(App.nameOf(n)).startsWith("Writes, ")));
                app.layout();
                assertThat(chip("Declared as").localToScene(0, 0).getY()).as("one row while there is room").isEqualTo(chip("All").localToScene(0, 0).getY());
                Fx.click(chip("Declared as"));
                app.layout();
                Fx.await("the lines of the declarations", () -> rows(results("Usages")).stream().anyMatch(r -> r.contains("private OrderService delegate;")));
                assertThat(rows(results("Usages"))).noneMatch(r -> r.contains("call in"));
            }
        });
    }

    @Test
    void theScanListsItsRules() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.run("tw.security");
                Fx.await("it ends", () -> App.has("Scan again"));
                app.layout();
                assertThat(App.says("None of the 13 rules") || results("Results of the security scan") != null).isTrue();
                Fx.click(App.find("Scan again"));
                Fx.await("it ends again", () -> App.has("Scan again"));
            }
        });
    }

    @Test
    void lastSearchesComeBackWithTheirChip() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                search(app, "findInFiles", "placeOrder");
                awaitRows("placeOrder");
                search(app, "searchPool", "validate");
                awaitRows("validate");
                List<MenuItem> last = App.menuOf("Search history");
                assertThat(last.stream().map(MenuItem::getText)).containsSubsequence("validate", "placeOrder");
                App.pick(last.stream().filter(i -> "placeOrder".equals(i.getText())).reduce((a, b) -> b).orElseThrow()); // the older one, for Code
                assertThat(chosen()).isEqualTo("Code");
                assertThat(box().getText()).isEqualTo("placeOrder");
                awaitRows("placeOrder");
                App.pick(App.item(App.menuOf("Search history"), "Clear History"));
                assertThat(app.lens.settings().searchHistory).isEmpty();
            }
        });
    }

    @Test
    void closedArchivesTakeTheirResultsWithThem() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.run("tw.search");
                box().setText("OrderService");
                awaitRows("OrderService");
                app.lens.workspace().close(app.lens.workspace().roots().get(0));
                Fx.await("nothing to search in", () -> App.says("Open an archive or a folder to search in it."));
            }
        });
    }
}

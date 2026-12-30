package com.javalens.fx;

import com.javalens.core.BookmarkStore.Bookmark;
import com.javalens.fx.components.code.CodeView;
import com.javalens.testkit.SampleArchives;
import com.javalens.ui.common.editor.EntryKey;
import com.javalens.ui.common.editor.Outline;
import javafx.scene.Node;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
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

/** The panels that belong to the editor: Structure and Bookmarks. */
class PanelsTest {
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

    // ------------------------------------------------------------------ Structure

    @SuppressWarnings("unchecked")
    private static TreeView<Outline.Node> structure() {
        return (TreeView<Outline.Node>) App.visible().stream()
                .filter(n -> n instanceof TreeView && "Structure".equals(n.getAccessibleText()))
                .findFirst().orElseThrow(() -> new AssertionError("Structure shows no members"));
    }

    private static List<String> members() {
        TreeItem<Outline.Node> type = structure().getRoot().getChildren().get(0);
        return type.getChildren().stream().map(i -> i.getValue().sym().name()).toList();
    }

    private static String selected() {
        TreeItem<Outline.Node> i = structure().getSelectionModel().getSelectedItem();
        return i == null ? null : i.getValue().sym().name();
    }

    private static Node row(TreeView<?> tree, String text) {
        return tree.lookupAll(".tree-cell").stream().filter(c -> c.isVisible() && c.lookupAll(".label").stream()
                .anyMatch(l -> ((Labeled) l).getText().startsWith(text))).findFirst().orElseThrow(() -> new AssertionError("No row " + text));
    }

    /** An item of the "…" menu in the header of a panel. */
    private static MenuItem more(String panel, String item) {
        MenuButton b = App.visible().stream().filter(MenuButton.class::isInstance).map(MenuButton.class::cast)
                .filter(m -> String.valueOf(m.getAccessibleText()).contains(panel)).findFirst()
                .orElseThrow(() -> new AssertionError(panel + " has no menu"));
        b.show();
        List<MenuItem> items = List.copyOf(b.getItems());
        b.hide();
        return App.item(items, item);
    }

    @Test
    void structureFollowsTheCaretAndAClickGoesThere() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                assertThat(App.says("Open a class to see what is in it.")).isTrue();
                CodeView v = app.code("OrderService.class");
                app.members();
                assertThat(members()).contains("repository", "pricing", "placeOrder", "validate");
                App.caret(v, "priceOf");
                assertThat(selected()).isEqualTo("placeOrder");
                app.layout();
                Fx.click(row(structure(), "validate"));
                Fx.await("the member", () -> "validate".equals(v.selectedText()));
                app.run("back");
                assertThat(selected()).isEqualTo("placeOrder");
                App.caret(v, "package ");
                assertThat(selected()).as("above everything it is the class").isEqualTo("OrderService");

                app.run("showBytecode");
                CodeView b = app.code();
                App.caret(b, "OrderService.validate (");
                assertThat(selected()).as("an instruction of placeOrder").isEqualTo("placeOrder");
                App.caret(b, "PricingEngine; pricing");
                assertThat(selected()).as("a field has no line number").isEqualTo("pricing");
                App.caret(b, "validate(Lcom/");
                assertThat(selected()).as("the head of a method has none either").isEqualTo("validate");
                App.caret(b, "// class version");
                assertThat(selected()).isEqualTo("OrderService");
                app.workbench.editors().open(app.entry("web.xml"));
                Fx.await("the panel is empty", () -> App.says("Open a class to see what is in it."));
            }
        });
    }

    @Test
    void structureFiltersSortsAndHidesFields() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                CodeView v = app.code("OrderService.class");
                app.members();
                TextField box = App.field("Filter the structure");
                box.setText("val");
                assertThat(members()).containsExactly("validate");
                assertThat(selected()).isEqualTo("validate");
                Fx.press(box, KeyCode.ENTER);
                Fx.await("the member", () -> "validate".equals(v.selectedText()));
                assertThat(app.stage.getScene().getFocusOwner()).isSameAs(v);
                box.setText("nothing like this");
                app.layout();
                assertThat(App.says("No member contains")).isTrue();
                Fx.click(App.find("Clear the filter"));

                App.pick(more("Structure", "Show Fields"));
                assertThat(app.lens.settings().structureFields).isFalse();
                assertThat(members()).doesNotContain("repository", "pricing").contains("placeOrder");
                App.pick(more("Structure", "Sort by Name"));
                assertThat(app.lens.settings().structureByName).isTrue();
                assertThat(members()).isSortedAccordingTo(String.CASE_INSENSITIVE_ORDER);
            }
        });
    }

    // ------------------------------------------------------------------ Bookmarks

    @SuppressWarnings("unchecked")
    private static ListView<Bookmark> bookmarks() {
        return (ListView<Bookmark>) App.visible().stream().filter(n -> n instanceof ListView && "Bookmarks".equals(n.getAccessibleText()))
                .findFirst().orElse(null);
    }

    private static void awaitBookmarks(int count) {
        Fx.await(count + " bookmarks are listed", () -> count == 0 ? App.says("No bookmarks yet.") : bookmarks() != null && bookmarks().getItems().size() == count);
    }

    @Test
    void bookmarksAreSetShownOpenedAndRemoved() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                String key = EntryKey.of(app.entry("OrderService.class"));
                app.run("tw.bookmarks");
                awaitBookmarks(0);
                CodeView v = app.code("OrderService.class");
                App.caret(v, "priceOf");
                int line = v.caretLine() + 1;
                app.run("bookmark");
                App.caret(v, "validate(OrderRequest");
                app.run("bookmark");
                awaitBookmarks(2);
                assertThat(bookmarks().getItems()).extracting(Bookmark::key).containsOnly(key);

                app.run("closeTab");
                bookmarks().getSelectionModel().clearAndSelect(bookmarks().getItems().stream().map(Bookmark::line).toList().indexOf(line));
                Fx.press(bookmarks(), KeyCode.ENTER);
                Fx.await("the class is open again", () -> app.workbench.editors().current() != null);
                CodeView again = app.code();
                Fx.await("the line", () -> again.caretLine() + 1 == line);

                bookmarks().getSelectionModel().clearAndSelect(0);
                Fx.press(bookmarks(), KeyCode.DELETE);
                awaitBookmarks(1);
                app.services.bookmarks().toggle(key, "OrderService", 3, "import");
                awaitBookmarks(2);
                more("Bookmarks", "Remove All").fire();
                awaitBookmarks(0);
                app.layout();
                Fx.click(App.find("Undo"));
                awaitBookmarks(2);
            }
        });
    }
}

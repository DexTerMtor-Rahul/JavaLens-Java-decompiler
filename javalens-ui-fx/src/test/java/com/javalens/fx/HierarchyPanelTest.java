package com.javalens.fx;

import com.javalens.fx.components.code.CodeView;
import com.javalens.testkit.SampleArchives;
import javafx.scene.Node;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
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

/** Type hierarchy, callers and callees in their panel. */
class HierarchyPanelTest {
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

    private static TreeView<?> tree() {
        return (TreeView<?>) App.visible().stream().filter(n -> n instanceof TreeView && "Hierarchy".equals(n.getAccessibleText()))
                .findFirst().orElseThrow(() -> new AssertionError("The hierarchy shows no rows"));
    }

    private static List<String> rows() {
        return App.visible().stream().filter(n -> n.getStyleClass().contains("tree-cell") && inTree(n)).flatMap(c -> c.lookupAll(".label").stream())
                .map(l -> ((Labeled) l).getText()).filter(t -> t != null && !t.isBlank()).distinct().toList();
    }

    private static boolean inTree(Node n) {
        TreeView<?> t = tree();
        for (Node p = n; p != null; p = p.getParent()) {
            if (p == t) {
                return true;
            }
        }
        return false;
    }

    private static Node row(String text) {
        return tree().lookupAll(".tree-cell").stream().filter(c -> c.isVisible() && c.lookupAll(".label").stream()
                .anyMatch(l -> String.valueOf(((Labeled) l).getText()).startsWith(text))).findFirst().orElseThrow(() -> new AssertionError("No row " + text));
    }

    private static void rowsCome(App app, String text) {
        Fx.await("a row " + text, () -> {
            app.layout();
            return App.visible().stream().anyMatch(n -> n instanceof TreeView && "Hierarchy".equals(n.getAccessibleText()))
                    && rows().stream().anyMatch(r -> r.startsWith(text));
        });
    }

    @Test
    void whileTheClassIsStillReadTheHintSaysSo() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.workbench.editors().open(app.entry("OrderService.class"));
                app.run("callHierarchy");
                Fx.await("the reason", () -> App.says("The class is still being read. Try again in a moment"));
                app.code();
                app.run("callHierarchy");
                Fx.await("no name under the caret", () -> App.says("No method here. Put the caret on the name of a method."));
            }
        });
    }

    private static void select(String text) {
        for (int i = 0; i < tree().getExpandedItemCount(); i++) {
            TreeItem<?> item = tree().getTreeItem(i);
            if (String.valueOf(item.getValue()).contains("node=" + text)) {
                tree().getSelectionModel().select(i);
                return;
            }
        }
        throw new AssertionError("No row " + text);
    }

    @Test
    void callersOpenTheLineOfTheCallAndBackShowsTheHierarchyBefore() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.run("tw.hierarchy");
                assertThat(App.says("Put the caret on a class and press Ctrl+H.")).isTrue();
                CodeView v = app.code("OrderService.class");
                app.members();
                App.caret(v, "placeOrder(OrderRequest");
                app.run("callHierarchy");
                rowsCome(app, "create(");
                assertThat(rows()).anyMatch(r -> r.startsWith("handle(")).anyMatch(r -> r.startsWith("run(")).anyMatch(r -> r.startsWith("placeOrder("));
                App.awaitText("4 callers");

                select("create(");
                Fx.press(tree(), KeyCode.ENTER);
                CodeView c = app.code();
                Fx.await("the line of the call", () -> "placeOrder".equals(c.selectedText()));
                int line = c.caretLine();
                assertThat(c.document().text().substring(c.document().lines().start(line)).lines().findFirst().orElseThrow()).contains("orderService.placeOrder(request)");

                app.run("typeHierarchy");
                rowsCome(app, "OrderService");
                Fx.click(App.find("Back to the hierarchy before"));
                rowsCome(app, "handle(");
                assertThat(((ToggleButton) App.find("Callers")).isSelected()).isTrue();
            }
        });
    }

    @Test
    void theFilterKeepsWhatLeadsToAMatch() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                CodeView v = app.code("OrderService.class");
                app.members();
                App.caret(v, "placeOrder(OrderRequest");
                app.run("callHierarchy");
                rowsCome(app, "create(");
                TextField box = App.field("Filter the hierarchy");
                box.setText("run");
                app.layout();
                assertThat(rows()).anyMatch(r -> r.startsWith("placeOrder(")).as("the marked part").contains("run").noneMatch(r -> r.startsWith("create("));
                Fx.press(box, KeyCode.ESCAPE);
                app.layout();
                assertThat(rows()).anyMatch(r -> r.startsWith("create("));
            }
        });
    }

    @Test
    void aClassHasNoCallersAndThePanelSaysSo() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                CodeView v = app.code("OrderService.class");
                app.members();
                App.caret(v, "OrderService {");
                app.run("typeHierarchy");
                rowsCome(app, "OrderService");
                Fx.click(App.find("Callers"));
                app.layout();
                assertThat(App.says("Only a method or a field has callers")).isTrue();
                Fx.click(App.find("Type"));
                rowsCome(app, "OrderService");
            }
        });
    }

    @Test
    void librariesAreTheSameSwitchAsInTheSearch() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                CodeView v = app.code("OrderService.class");
                app.members();
                App.caret(v, "placeOrder(OrderRequest");
                app.run("callees");
                rowsCome(app, "validate(");
                boolean before = app.lens.settings().includeLibrariesInSearch;
                app.services.preferences().change(s -> s.includeLibrariesInSearch = !before);
                app.layout();
                ToggleButton b = App.visible().stream().filter(n -> n instanceof ToggleButton && "Include libraries".equals(n.getAccessibleText()))
                        .map(ToggleButton.class::cast).findFirst().orElseThrow();
                assertThat(b.isSelected()).isEqualTo(!before);
                rowsCome(app, "validate(");
            }
        });
    }

    @Test
    void theMenuOfARowAsksOn() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                CodeView v = app.code("OrderService.class");
                app.members();
                App.caret(v, "placeOrder(OrderRequest");
                app.run("callees");
                rowsCome(app, "validate(");
                select("validate(");
                List<MenuItem> m = App.contextMenu(row("validate("));
                assertThat(m).extracting(MenuItem::getText).contains("Open", "Open Beside", "Find Usages", "Callers", "Callees", "Copy Qualified Name");
                App.pick(App.item(m, "Callers"));
                App.awaitText("1 caller");
                rowsCome(app, "placeOrder(");
                assertThat(((ToggleButton) App.find("Callers")).isSelected()).isTrue();
            }
        });
    }
}

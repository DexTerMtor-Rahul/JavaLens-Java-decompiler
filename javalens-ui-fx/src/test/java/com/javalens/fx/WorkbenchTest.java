package com.javalens.fx;

import com.javalens.api.vfs.Entry;
import com.javalens.core.WorkspaceListener;
import com.javalens.fx.components.Menus;
import com.javalens.fx.theme.AppTheme;
import com.javalens.testkit.SampleArchives;
import com.javalens.ui.common.platform.ContextKey;
import com.javalens.ui.common.platform.Dock;
import com.javalens.ui.common.project.ProjectNode;
import com.javalens.ui.common.theme.ThemePalette;
import javafx.scene.Node;
import javafx.scene.control.TextField;
import javafx.scene.control.TreeView;
import javafx.scene.input.KeyCode;
import javafx.stage.Window;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** The application as the user drives it: menus, panels, tasks, the project tree and the way back in. */
class WorkbenchTest {
    @TempDir
    static Path tmp;
    static Path ear;
    static Path jar;
    Path home;

    @BeforeAll
    static void archives() throws IOException {
        ear = SampleArchives.writeOrderServiceEar(tmp.resolve("order-service.ear"));
        jar = SampleArchives.writeSpringBootJar(tmp.resolve("boot.jar"));
    }

    @BeforeEach
    void ownHome(TestInfo t) {
        home = tmp.resolve(t.getTestMethod().orElseThrow().getName());
    }

    private static Node focus(App app) {
        return app.stage.getScene().getFocusOwner();
    }

    private static boolean isIn(Node n, String name) {
        for (Node p = n; p != null; p = p.getParent()) {
            if (name.equals(p.getAccessibleText())) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ start, open, exit

    @Test
    void startsWithTheWelcomePageAndTheKeyboardOnOpen() {
        Fx.run(() -> {
            try (App app = new App(home)) {
                assertThat(App.says("Decompile, search and navigate")).isTrue();
                assertThat(App.nameOf(focus(app))).startsWith("Open file…");
                assertThat(app.stage.getTitle()).isEqualTo("JavaLens");
                assertThat(App.has("Recent archives")).as("nothing was opened yet").isFalse();
            }
        });
    }

    @Test
    void openingShowsTheArchiveInTitleTreeAndStatus() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                assertThat(app.stage.getTitle()).isEqualTo("order-service.ear – JavaLens");
                assertThat(isIn(focus(app), "Project")).isTrue();
                assertThat(App.says("Open a class from the Project panel")).isTrue();
                String count = app.lens.workspace().index().classCount() + " classes";
                assertThat(App.has(count)).as(count).isTrue();
                app.open(jar);
                assertThat(app.stage.getTitle()).isEqualTo("order-service.ear and 1 more – JavaLens");
            }
        });
    }

    @Test
    void aFileThatIsNoArchiveIsReportedWithTheReason() {
        Fx.run(() -> {
            Path gone = tmp.resolve("gone.jar");
            try (App app = new App(home)) {
                app.workbench.openFiles(List.of(gone));
                Fx.await("the message", () -> App.says("Can't open gone.jar"));
                assertThat(app.services.messages().entries()).anyMatch(e -> e.text().contains("gone.jar"));
            }
        });
    }

    @Test
    void aLooseClassFileOpensDirectlyAndNeverBecomesAProject() throws IOException {
        Files.createDirectories(home);
        Path loose = home.resolve("Standalone.class");
        Files.write(loose, SampleArchives.compile(Map.of("Standalone.java", "public class Standalone { void run() { } }")).get("Standalone.class"));
        Fx.run(() -> {
            try (App app = new App(home)) {
                app.workbench.openFiles(List.of(loose));
                Fx.await("the class opens in a tab", () -> !app.workbench.editors().inputs().isEmpty());
                assertThat(app.workbench.editors().inputs()).hasSize(1);
                assertThat(app.lens.workspace().roots()).as("a single class is not a project").isEmpty();
                assertThat(app.stage.getTitle()).as("the window does not say a project was opened").isEqualTo("JavaLens");
                Object tab = app.workbench.editors().inputs().get(0);

                // Dropping the same file again reuses the tab instead of opening a duplicate.
                app.workbench.openFiles(List.of(loose));
                Fx.await("the second drop is handled", () -> app.services.messages().entries().stream()
                        .filter(e -> "Standalone.class opened".equals(e.text())).count() == 2);
                app.layout();
                assertThat(app.workbench.editors().inputs()).as("reopened, not duplicated").containsExactly(tab);
                assertThat(app.lens.workspace().roots()).isEmpty();
            }
        });
    }

    @Test
    void closingAnArchiveClosesItsTabsForGood() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear, jar)) {
                app.workbench.editors().open(app.entry("OrderService.class"));
                assertThat(app.workbench.editors().inputs()).hasSize(1);
                app.lens.workspace().close(app.lens.workspace().roots().get(0));
                Fx.await("the tab is gone", () -> app.workbench.editors().inputs().isEmpty());
                app.layout();
                assertThat(app.stage.getTitle()).isEqualTo("boot.jar – JavaLens");
                assertThat(app.services.context().is(ContextKey.CLOSED_TAB)).isFalse();
                assertThat(app.services.context().is(ContextKey.CAN_GO_BACK)).isFalse();
            }
        });
    }

    @Test
    void theNextStartOffersArchivesPanelsAndPlace() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.run("tw.structure");
                app.run("tw.log");
                app.services.layout().move("tw.log", Dock.RIGHT);
                app.stage.setMaximized(false);
                app.stage.setWidth(1000);
                app.stage.setHeight(700);
                Fx.await("the size is known", () -> app.stage.getScene().getWidth() == 1000);
                Fx.await("a later event", () -> true);
                app.run("exit");
                assertThat(app.ended).isTrue();
            }
            try (App app = new App(home)) {
                assertThat(app.services.layout().openIn(Dock.RIGHT)).extracting("id").containsExactly("tw.structure", "tw.log");
                assertThat(app.stage.getWidth()).isEqualTo(1000);
                assertThat(App.has("Recent archives")).isTrue();
                assertThat(app.lens.workspace().roots()).as("not opened without asking").isEmpty();
                app.run("openLast");
                app.opened(1);
                assertThat(app.stage.getTitle()).startsWith("order-service.ear");
            }
        });
    }

    @Test
    void filesFromASecondStartOpenHere() {
        Fx.run(() -> {
            try (App app = new App(home)) {
                app.workbench.openFromOutside(List.of(jar));
                app.opened(1);
                assertThat(app.stage.getTitle()).startsWith("boot.jar");
            }
        });
    }

    // ------------------------------------------------------------------ indexing as a task

    @Test
    void indexingShowsAtOnceStopsAndGoesOn() {
        Fx.run(() -> {
            try (App app = new App(home)) {
                // The second report comes from the indexing itself, after it looked for nested archives.
                AtomicInteger reports = new AtomicInteger();
                CountDownLatch goOn = new CountDownLatch(1);
                app.lens.workspace().addListener(new WorkspaceListener() {
                    @Override
                    public void archivesChanged() {
                        if (reports.incrementAndGet() == 2) {
                            try {
                                goOn.await();
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                            }
                        }
                    }
                });
                try {
                    app.workbench.openFiles(List.of(ear));
                    Fx.await("the task shows", () -> App.has("Stop: Indexing"));
                    assertThat(app.services.context().is(ContextKey.INDEXING)).isTrue();
                    assertThat(App.says("0 classes")).isFalse();
                    app.run("stopIndex");
                    Fx.await("the click is answered", () -> App.says("stopping…"));
                } finally {
                    goOn.countDown();
                }
                app.indexed();
                Fx.await("the result", () -> App.says("Indexing stopped. Searches see nothing yet."));
                assertThat(app.lens.workspace().index().classCount()).isZero();
                assertThat(Menus.reason(App.item(app.menus().get(5).getItems(), "Stop Indexing"))).isNotNull();
                assertThat(app.services.commands().unavailable(app.services.commands().get("continueIndex"))).isNull();
                app.run("continueIndex");
                app.indexed();
                assertThat(app.lens.workspace().index().classCount()).isPositive();
                assertThat(app.services.context().is(ContextKey.INDEX_INCOMPLETE)).isFalse();
            }
        });
    }

    @Test
    void rebuildingAsksFirstAndKeysWaitForTheAnswer() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.run("rebuildIndex");
                assertThat(App.says("Rebuild the indexes?")).isTrue();
                Fx.press(focus(app), KeyCode.DIGIT1, KeyCode.ALT);
                assertThat(app.services.layout().isOpen("tw.project")).as("Alt+1 did nothing").isTrue();
                Fx.press(focus(app), KeyCode.ESCAPE);
                Fx.await("the dialog closes", () -> !App.says("Rebuild the indexes?"));
                assertThat(app.lens.workspace().isIndexing()).isFalse();
            }
        });
    }

    // ------------------------------------------------------------------ panels

    @Test
    void aSideShowsSeveralPanelsAndEachCanMove() {
        Fx.run(() -> {
            try (App app = new App(home)) {
                app.run("tw.structure");
                app.run("tw.hierarchy");
                assertThat(App.has("Hide Structure") && App.has("Hide Hierarchy")).as("both are open").isTrue();
                App.item(App.menuOf("Hierarchy: more actions"), "Move to Bottom").fire();
                app.layout();
                assertThat(app.services.layout().dockOf("tw.hierarchy")).isEqualTo(Dock.BOTTOM);
                assertThat(App.has("Hide Structure") && App.has("Hide Hierarchy")).as("both are still open").isTrue();
                assertThat(App.has("Maximize the panel")).isTrue();
                app.run("resetLayout");
                assertThat(app.services.layout().dockOf("tw.hierarchy")).isEqualTo(Dock.RIGHT);
                assertThat(App.has("Hide Hierarchy")).isFalse();
                assertThat(App.has("Hide Project") && App.has("Hide Structure")).isTrue();
            }
        });
    }

    @Test
    void theKeyOfAPanelGoesThereAndBack() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.workbench.editors().open(app.entry("web.xml"));
                app.layout();
                Node editor = focus(app);
                assertThat(isIn(editor, "Project")).isFalse();
                Fx.press(editor, KeyCode.DIGIT1, KeyCode.ALT);
                assertThat(isIn(focus(app), "Project")).as("it was open: the key only goes there").isTrue();
                Fx.press(focus(app), KeyCode.DIGIT1, KeyCode.ALT);
                app.layout();
                assertThat(app.services.layout().isOpen("tw.project")).isFalse();
                assertThat(App.has("Hide Project")).isFalse();
                assertThat(isIn(focus(app), "Project")).isFalse();
                assertThat(focus(app)).as("the keyboard is in the editor again").isNotNull().isNotSameAs(app.workbench.root());
            }
        });
    }

    @Test
    void theBottomPanelTakesTheWholeHeightAndGivesItBack() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.run("tw.log");
                Fx.click(App.find("Maximize the panel"));
                app.layout();
                assertThat(App.has("Hide Project")).isFalse();
                app.run("tw.project");
                assertThat(App.has("Hide Project")).as("going to another panel ends it").isTrue();
                assertThat(App.has("Maximize the panel")).isTrue();
            }
        });
    }

    // ------------------------------------------------------------------ commands

    @Test
    void aKeyWhoseCommandCannotRunSaysWhy() {
        Fx.run(() -> {
            try (App app = new App(home)) {
                Fx.press(focus(app), KeyCode.N, KeyCode.CONTROL);
                Fx.await("the reason", () -> App.says("Go to Class: open an archive first"));
                Fx.press(focus(app), KeyCode.F4, KeyCode.CONTROL);
                Fx.await("the reason", () -> App.says("Close Tab: no tab is open"));
            }
        });
    }

    @Test
    void shiftTwiceFindsAndRunsACommand() {
        Fx.run(() -> {
            try (App app = new App(home)) {
                Fx.press(focus(app), KeyCode.SHIFT, KeyCode.SHIFT);
                Fx.press(focus(app), KeyCode.SHIFT, KeyCode.SHIFT);
                Fx.await("the box opens", () -> Window.getWindows().size() == 2);
                TextField box = (TextField) App.visible().stream().filter(n -> n instanceof TextField && n.getScene() != app.stage.getScene()).findFirst().orElseThrow();
                box.setText("dark");
                Fx.await("the command is listed", () -> App.says("Dark Theme"));
                Fx.press(box, KeyCode.ENTER);
                Fx.await("the theme changes", () -> AppTheme.palette() == ThemePalette.DARK);
                assertThat(app.lens.settings().theme).isEqualTo(ThemePalette.DARK.id());
            }
        });
    }

    @Test
    void aMenuThatWasClosedIsNotLit() {
        Fx.run(() -> {
            try (App app = new App(home)) {
                var menu = app.menus().get(5);
                menu.show();
                Fx.await("it is open", menu::isShowing);
                Fx.press(focus(app), KeyCode.ESCAPE);
                Fx.await("it is closed", () -> !menu.isShowing());
                Node button = App.visible().stream().filter(n -> n.getStyleClass().contains("menu-button") && "_Tools".equals(App.nameOf(n))
                        || "Tools".equals(App.nameOf(n))).findFirst().orElseThrow();
                assertThat(button.getPseudoClassStates()).extracting(Object::toString).doesNotContain("showing", "hover", "focused");
            }
        });
    }

    // ------------------------------------------------------------------ the project tree and the editor

    private static TreeView<?> tree() {
        return (TreeView<?>) App.visible().stream().filter(TreeView.class::isInstance).findFirst().orElseThrow();
    }

    private static String selected() {
        var i = tree().getSelectionModel().getSelectedItem();
        return i == null ? null : i.getValue() instanceof ProjectNode.FileNode f ? f.entry().name() : String.valueOf(i.getValue());
    }

    @Test
    void theFilterLeadsStraightToAClass() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                Fx.type(focus(app), "OrderServ"); // typing in the tree goes to the box
                TextField box = (TextField) App.find("Filter the project tree");
                assertThat(box.getText()).isEqualTo("OrderServ");
                Fx.await("the match", () -> App.has("1 match"));
                app.layout();
                assertThat(selected()).isEqualTo("OrderService.class");
                Fx.press(box, KeyCode.ENTER);
                Fx.await("the class", () -> app.workbench.editors().current() != null);
                assertThat(app.workbench.editors().current().name()).isEqualTo("OrderService");

                app.run("tw.project");
                Fx.press(tree(), KeyCode.ESCAPE);
                Fx.await("what was found stays selected in the whole tree", () -> "OrderService.class".equals(selected()));
                assertThat(box.getText()).isEmpty();
                assertThat(App.has("1 match")).isFalse();
                Fx.press(tree(), KeyCode.ESCAPE);
                assertThat(isIn(focus(app), "Project")).as("the second Esc goes to the editor").isFalse();

                box.requestFocus();
                Fx.type(box, "web");
                Fx.press(box, KeyCode.ESCAPE);
                assertThat(box.getText()).isEmpty();
                assertThat(focus(app)).as("the first Esc empties the box").isSameAs(box);
                Fx.press(box, KeyCode.ESCAPE);
                assertThat(focus(app)).as("the second leaves it").isNotSameAs(box);
                assertThat(isIn(focus(app), "Project")).isFalse();

                box.setText("no such file");
                Fx.await("the answer", () -> App.says("No file, folder or package contains “no such file”."));
            }
        });
    }

    @Test
    void theKeyboardStaysInAClassWhileItLoads() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.workbench.editors().open(app.entry("OrderService.class"));
                app.layout();
                assertThat(isIn(focus(app), "Project")).isFalse();
                Fx.await("the class is shown", () -> !App.says("Decompiling"));
                app.layout();
                assertThat(isIn(focus(app), "Project")).isFalse();
                assertThat(focus(app)).isNotNull();
                assertThat(App.has("Filter the project tree") && focus(app) == App.find("Filter the project tree")).isFalse();
                Fx.await("its row is selected", () -> "OrderService.class".equals(selected()));
                Fx.await("its version shows", () -> App.has("Java 21"));
            }
        });
    }

    @Test
    void backForwardCloseAndReopen() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                Entry service = app.entry("OrderService.class");
                Entry xml = app.entry("web.xml");
                app.workbench.editors().open(service);
                app.workbench.editors().open(xml);
                app.run("back");
                assertThat(app.workbench.editors().current().input()).isSameAs(service);
                app.run("forward");
                assertThat(app.workbench.editors().current().input()).isSameAs(xml);
                Fx.press(focus(app), KeyCode.F4, KeyCode.CONTROL);
                assertThat(app.workbench.editors().inputs()).containsExactly(service);
                app.run("reopenClosedTab");
                assertThat(app.workbench.editors().current().input()).isSameAs(xml);
                app.run("closeAll");
                app.layout();
                assertThat(app.workbench.editors().current()).isNull();
                assertThat(App.says("Open a class from the Project panel")).isTrue();
            }
        });
    }

    @Test
    void theHomeFolderHoldsWhatIsRemembered() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.run("exit");
            }
        });
        assertThat(home.resolve("session.json")).exists();
        assertThat(Files.exists(home.resolve("settings.json"))).isTrue();
    }
}

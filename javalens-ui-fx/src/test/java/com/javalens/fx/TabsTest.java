package com.javalens.fx;

import com.javalens.api.vfs.Entry;
import com.javalens.fx.components.TabStrip;
import com.javalens.fx.components.code.CodeView;
import com.javalens.fx.components.code.HexView;
import com.javalens.fx.workbench.EditorArea;
import com.javalens.fx.workbench.EditorArea.How;
import com.javalens.testkit.SampleArchives;
import com.javalens.ui.common.editor.Place;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Tabs, the two groups, Back and Forward, and the way they come back after a restart. */
class TabsTest {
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

    /** The strips with tabs, from left to right. */
    private static List<TabStrip> strips() {
        return App.visible().stream().filter(TabStrip.class::isInstance).map(TabStrip.class::cast).filter(s -> !s.tabs().isEmpty()).toList();
    }

    private static List<String> names(TabStrip s) {
        return s.tabs().stream().map(TabStrip.Tab::name).toList();
    }

    private static Node tab(String name) {
        return App.visible().stream().filter(n -> n.getStyleClass().contains("jl-tab") && String.valueOf(n.getAccessibleText()).startsWith(name)).findFirst()
                .orElseThrow(() -> new AssertionError("No tab is called " + name));
    }

    @Test
    void aPreviewIsReplacedByTheNextUntilItIsKept() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                EditorArea editors = app.workbench.editors();
                Node before = app.stage.getScene().getFocusOwner();
                Entry service = app.entry("OrderService.class");
                Entry request = app.entry("OrderRequest.class");
                Entry xml = app.entry("web.xml");
                editors.open(service, null, How.PREVIEW);
                assertThat(app.stage.getScene().getFocusOwner()).as("the keyboard stays in the tree").isSameAs(before);
                editors.open(request, null, How.PREVIEW);
                assertThat(editors.inputs()).containsExactly(request);
                app.layout();
                Fx.click(tab("OrderRequest"), 2, false);
                editors.open(xml, null, How.PREVIEW);
                assertThat(editors.inputs()).containsExactly(request, xml);
                editors.open(xml); // opened for good
                editors.open(service, null, How.PREVIEW);
                assertThat(editors.inputs()).containsExactly(request, xml, service);
            }
        });
    }

    @Test
    void aPinnedTabStaysWhenTheOthersClose() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                EditorArea editors = app.workbench.editors();
                for (String n : List.of("OrderService.class", "OrderRequest.class", "web.xml", "PricingEngine.class")) {
                    editors.open(app.entry(n));
                }
                app.layout();
                App.item(App.contextMenu(tab("web.xml")), "Pin Tab").fire();
                app.layout();
                assertThat(names(strips().get(0))).as("pinned ones come first").containsExactly("web.xml", "OrderService", "OrderRequest", "PricingEngine");
                App.item(App.contextMenu(tab("OrderRequest")), "Close Tabs to the Right").fire();
                app.layout();
                App.item(App.contextMenu(tab("OrderRequest")), "Close Others").fire();
                app.layout();
                assertThat(names(strips().get(0))).containsExactly("web.xml", "OrderRequest");
                app.run("closeAll");
                assertThat(names(strips().get(0))).containsExactly("web.xml");
                app.run("reopenClosedTab");
                assertThat(editors.current().name()).isEqualTo("OrderRequest");
                app.run("reopenClosedTab");
                app.run("reopenClosedTab");
                assertThat(names(strips().get(0))).containsExactlyInAnyOrder("web.xml", "OrderRequest", "OrderService", "PricingEngine");
                Fx.press(App.focus(), KeyCode.F4, KeyCode.CONTROL);
                assertThat(editors.inputs()).hasSize(3);
            }
        });
    }

    @Test
    void tabsWithTheSameNameShowWhatTellsThemApart() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                List<Entry> found = app.lens.workspace().index().findTypes("com/acme/order/model/Order").stream()
                        .map(s -> s.archive().archive().find(s.entryPath()).orElseThrow()).toList();
                assertThat(found).hasSize(2); // the same jar is in the EAR and in the WAR
                found.forEach(app.workbench.editors()::open);
                app.layout();
                assertThat(strips().get(0).tabs()).extracting(TabStrip.Tab::detail).containsExactlyInAnyOrder("order-service.ear", "order-web.war");
                app.run("closeTab");
                assertThat(strips().get(0).tabs()).extracting(TabStrip.Tab::detail).containsExactly((String) null);
            }
        });
    }

    @Test
    void theSecondGroupStartsAtTheSamePlaceAndGoesWithItsLastTab() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                CodeView left = app.code("OrderService.class");
                App.caret(left, "placeOrder");
                app.run("splitRight");
                CodeView right = app.code();
                assertThat(right).isNotSameAs(left);
                assertThat(right.caret()).isEqualTo(left.caret());
                assertThat(strips()).hasSize(2);

                app.workbench.editors().open(app.entry("web.xml"));
                app.layout();
                assertThat(names(strips().get(1))).as("beside the one in front").containsExactly("OrderService", "web.xml");
                App.item(App.contextMenu(tab("web.xml")), "Move to Other Group").fire();
                app.layout();
                assertThat(names(strips().get(0))).containsExactly("OrderService", "web.xml");
                assertThat(app.workbench.editors().current().name()).isEqualTo("web.xml");
                Fx.click(right);
                right.requestFocus();
                assertThat(app.workbench.editors().current().name()).as("the group with the keyboard").isEqualTo("OrderService");
                app.run("closeTab");
                assertThat(strips()).hasSize(1);
                assertThat(app.workbench.editors().isSplit()).isFalse();
            }
        });
    }

    @Test
    void tabsAreMovedWithTheMouseWithinAndBetweenGroups() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.code("OrderService.class");
                app.code("OrderRequest.class");
                app.code("web.xml");
                app.layout();
                Fx.drag(tab("web.xml"), tab("OrderService"), 0.2, 0.5);
                app.layout();
                assertThat(names(strips().get(0))).as("dropped before the first").containsExactly("web.xml", "OrderService", "OrderRequest");
                assertThat(app.workbench.editors().current().name()).isEqualTo("web.xml");

                Fx.drag(tab("OrderRequest"), app.workbench.editors().current().node(), 0.9, 0.5);
                app.layout();
                assertThat(strips()).as("dropped on the right side of the text").hasSize(2);
                assertThat(names(strips().get(0))).containsExactly("web.xml", "OrderService");
                assertThat(names(strips().get(1))).containsExactly("OrderRequest");
                assertThat(app.workbench.editors().current().name()).isEqualTo("OrderRequest");

                Fx.drag(tab("OrderRequest"), tab("web.xml"), 0.8, 0.5);
                app.layout();
                assertThat(strips()).as("a group goes with its last tab").hasSize(1);
                assertThat(names(strips().get(0))).containsExactly("web.xml", "OrderRequest", "OrderService");
            }
        });
    }

    @Test
    void ctrlTabGoesThroughTheFilesLastUsedFirst() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.code("web.xml");
                app.code("OrderRequest.class");
                CodeView v = app.code("OrderService.class");
                Fx.press(v, KeyCode.TAB, KeyCode.CONTROL);
                ListView<?> list = (ListView<?>) App.find("Files by last use");
                assertThat(list.getSelectionModel().getSelectedIndex()).isEqualTo(1);
                app.layout();
                Fx.press(list, KeyCode.TAB, KeyCode.CONTROL);
                Fx.press(list, KeyCode.TAB, KeyCode.CONTROL, KeyCode.SHIFT);
                letGo(list);
                assertThat(app.workbench.editors().current().name()).isEqualTo("OrderRequest");
                Fx.press(App.focus(), KeyCode.TAB, KeyCode.CONTROL);
                letGo(App.find("Files by last use"));
                assertThat(app.workbench.editors().current().name()).as("there and back").isEqualTo("OrderService");
                app.run("nextTab");
                Fx.press(App.find("Files by last use"), KeyCode.ESCAPE);
                Fx.await("the list is closed", () -> !App.has("Files by last use"));
                assertThat(app.workbench.editors().current().name()).isEqualTo("OrderService");
            }
        });
    }

    private static void letGo(Node n) {
        Event.fireEvent(n, new KeyEvent(KeyEvent.KEY_RELEASED, "", "", KeyCode.CONTROL, false, false, false, false));
    }

    @Test
    void backReturnsToTheLineAndTheViewTheUserLeft() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                CodeView v = app.code("OrderService.class");
                app.members();
                App.caret(v, "priceOf");
                int priceOf = v.caret();
                app.workbench.editors().jump(() -> app.workbench.editors().current().show(new Place.Line(3)));
                assertThat(v.caretLine()).isEqualTo(2);
                app.run("showHex");
                app.run("back");
                assertThat(v.isVisible() && v.getScene() != null).isTrue();
                assertThat(v.caretLine()).isEqualTo(2);
                app.run("back");
                assertThat(v.caret()).isEqualTo(priceOf);
                app.run("forward");
                app.run("forward");
                Fx.await("the bytes", () -> App.in(app.workbench.editors().current(), HexView.class) != null);
            }
        });
    }

    @Test
    void theLastSessionComesBackWithItsTabsAndPlaces() {
        int[] caret = {0};
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.code("web.xml");
                app.layout();
                App.item(App.contextMenu(tab("web.xml")), "Pin Tab").fire();
                CodeView v = app.code("OrderService.class");
                App.caret(v, "validate");
                caret[0] = v.caret();
                app.run("splitRight");
                app.code();
                app.run("showHex");
                Fx.await("the bytes", () -> App.in(app.workbench.editors().current(), HexView.class) instanceof HexView h && h.data().length > 0);
                App.in(app.workbench.editors().current(), HexView.class).select(100, 101);
                app.run("exit");
            }
        });
        Fx.run(() -> {
            try (App app = new App(home)) {
                Fx.click(App.find("Reopen last session"));
                app.opened(1);
                Fx.await("the tabs", () -> app.workbench.editors().inputs().size() == 3);
                CodeView v = app.code();
                assertThat(strips()).hasSize(2);
                assertThat(strips().get(0).tabs()).extracting(TabStrip.Tab::pinned).containsExactly(true, false);
                assertThat(app.workbench.editors().current().name()).isEqualTo("OrderService");
                Fx.await("the place", () -> v.caret() == caret[0]);
                Fx.await("the bytes at their place", () -> App.visible().stream().anyMatch(n -> n instanceof HexView h && h.caret() == 100));
            }
        });
    }

    @Test
    void closingTheArchivesAtTheEndDoesNotForgetThem() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear, jar)) {
                app.run("exit");
                app.lens.workspace().close();
                Fx.await("the title says that nothing is open", () -> app.stage.getTitle().equals("JavaLens"));
            }
            try (App app = new App(home)) {
                assertThat(app.services.session().last().archives).hasSize(2);
            }
        });
    }

    /** A large class takes much memory, so nothing may hold on to its editor: not the look, the Structure panel, Find or the history. */
    @Test
    void aClosedFileLeavesTheMemory() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.workbench.showView("tw.structure");
                List<WeakReference<?>> closed = new ArrayList<>();
                for (String path : List.of("OrderService.class", "OrderRequest.class")) {
                    CodeView text = app.code(path);
                    app.members();
                    app.run("find");
                    app.run("zoomIn");
                    closed.add(new WeakReference<>(text));
                    closed.add(new WeakReference<>(app.workbench.editors().current()));
                }
                app.workbench.editors().open(app.entry("web.xml"));
                app.workbench.editors().close(app.entry("OrderService.class"));
                app.workbench.editors().close(app.entry("OrderRequest.class"));
                app.code();
                Fx.await("the closed files are gone", () -> {
                    System.gc();
                    return closed.stream().allMatch(w -> w.get() == null);
                });
            }
        });
    }

    @Test
    void theItemsOfATabSayWhyTheyCannotRun() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                app.code("web.xml");
                List<MenuItem> m = App.contextMenu(tab("web.xml"));
                App.item(m, "Close Others").fire();
                assertThat(app.workbench.editors().inputs()).hasSize(1);
                assertThat(m).extracting(MenuItem::getText).contains("Close", "Copy Path", "Select in Project", "Split Right", "Show Tabs in Several Rows");

                app.code("OrderService.class");
                App.item(App.contextMenu(tab("web.xml")), "Select in Project").fire();
                assertThat(app.workbench.editors().current().name()).as("the tab comes to the front").isEqualTo("web.xml");
            }
        });
    }
}

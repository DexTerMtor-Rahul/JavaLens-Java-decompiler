package com.javalens.fx;

import com.javalens.fx.theme.AppTheme;
import com.javalens.testkit.SampleArchives;
import com.javalens.ui.common.theme.ThemePalette;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollBar;
import javafx.scene.input.KeyCode;
import javafx.scene.text.Text;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Rules for every screen, checked on the running application with all panels open. */
class ScreenRulesTest {
    @TempDir
    static Path tmp;
    static Path ear;

    @BeforeAll
    static void archive() throws IOException {
        ear = SampleArchives.writeOrderServiceEar(tmp.resolve("order-service.ear"));
    }

    private static App withEverythingOpen(String home) {
        App app = new App(tmp.resolve(home)).open(ear);
        for (String v : List.of("tw.bookmarks", "tw.structure", "tw.hierarchy", "tw.search")) {
            app.workbench.showView(v);
        }
        app.workbench.editors().open(app.entry("OrderService.class"));
        Fx.await("the class is shown", () -> !App.says("Decompiling"));
        app.layout();
        return app;
    }

    @Test
    void everyControlHasANameForScreenReaders() {
        Fx.run(() -> {
            try (App app = new App(tmp.resolve("names"))) {
                assertNamed();
            }
            try (App app = withEverythingOpen("names")) {
                assertNamed();
            }
        });
    }

    private static void assertNamed() {
        List<Node> controls = App.visible().stream().filter(n -> n.isFocusTraversable() && !(n instanceof ScrollBar)).toList();
        assertThat(controls).hasSizeGreaterThan(5);
        assertThat(controls.stream().filter(n -> App.nameOf(n) == null || App.nameOf(n).isBlank())).as("without a name").isEmpty();
    }

    /** Tab goes round through the window and comes back, so nobody gets stuck. */
    @Test
    void tabReachesEveryPart() {
        Fx.run(() -> {
            try (App app = withEverythingOpen("tab")) {
                Set<Node> seen = new LinkedHashSet<>();
                Node at = app.stage.getScene().getFocusOwner();
                while (seen.add(at)) {
                    Fx.press(at, KeyCode.TAB);
                    at = app.stage.getScene().getFocusOwner();
                }
                Set<String> names = new LinkedHashSet<>();
                seen.forEach(n -> names.add(App.nameOf(n)));
                assertThat(names).contains("Project", "Filter the project tree", "Collapse All", "OrderService", "OrderService.class", "Log", "Search");
                assertThat(seen).hasSizeGreaterThan(15);
            }
        });
    }

    @Test
    void nothingSticksOutOfTheWindow() {
        Fx.run(() -> {
            try (App app = withEverythingOpen("size")) {
                for (boolean compact : List.of(false, true)) {
                    AppTheme.apply(ThemePalette.DARK, compact);
                    assertFits(app, compact ? "compact" : "normal");
                }
            }
        });
    }

    /** The name of the button also says which page is shown. */
    private static String pageMenu() {
        return App.visible().stream().map(App::nameOf).filter(n -> n != null && n.startsWith("Page: ")).findFirst().orElse(null);
    }

    private static void assertFits(App app, String as) {
        for (int[] size : new int[][]{{1280, 800}, {720, 480}}) {
            app.stage.setWidth(size[0]);
            app.stage.setHeight(size[1]);
            Fx.await("the window has its new size", () -> app.stage.getScene().getWidth() == size[0]);
            app.layout();
            assertInside(app.workbench.root(), app.stage.getScene().getWidth(), app.stage.getScene().getHeight(), as + " " + size[0]);
        }
    }

    /** The comparison, every page of the settings, the stack traces and the export dialog. */
    @Test
    void theRulesHoldForTabsThatAreNoFiles() {
        Fx.run(() -> {
            try (App app = withEverythingOpen("others")) {
                app.workbench.showView("tw.traces");
                app.run("compare");
                Fx.await("the engines have answered", () -> !App.says("Decompiling"));
                assertNamed();
                assertFits(app, "compare");
                app.run("settings"); // the window is narrow now, so the pages are in a menu
                List<String> pages = App.menuOf(pageMenu()).stream().map(MenuItem::getText).toList();
                assertThat(pages).hasSize(9);
                for (String page : pages) {
                    app.stage.setWidth(720);
                    Fx.await("the pages are in a menu", () -> {
                        app.layout();
                        return pageMenu() != null;
                    });
                    App.pick(App.item(App.menuOf(pageMenu()), page));
                    app.layout();
                    assertThat(App.has(page)).as(page).isTrue();
                    assertNamed();
                    assertFits(app, page);
                }
                app.run("exportSources");
                Fx.await("it knows what is in it", () -> !App.says("Looking into"));
                app.layout();
                assertNamed();
                assertFits(app, "export");
            }
        });
    }

    private static void assertInside(Node n, double width, double height, String as) {
        if (!n.isVisible() || n instanceof Text t && t.getText().isEmpty()) {
            return;
        }
        Bounds b = n.localToScene(n.getLayoutBounds());
        assertThat(b.getMinX() >= -0.5 && b.getMinY() >= -0.5 && b.getMaxX() <= width + 0.5 && b.getMaxY() <= height + 0.5)
                .as("%s: %s is at %s", as, n, b).isTrue();
        if (n.getClip() == null && n instanceof javafx.scene.Parent p) {
            p.getChildrenUnmodifiable().forEach(c -> assertInside(c, width, height, as));
        }
    }
}

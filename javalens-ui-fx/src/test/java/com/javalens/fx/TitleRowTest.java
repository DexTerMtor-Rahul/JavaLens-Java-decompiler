package com.javalens.fx;

import com.javalens.fx.components.MenuStrip;
import com.javalens.fx.components.SearchBox;
import com.javalens.fx.theme.WindowFrame;
import com.javalens.fx.theme.WindowFrame.Part;
import com.javalens.testkit.SampleArchives;
import com.javalens.ui.common.platform.Dock;
import com.javalens.ui.common.platform.Keybindings;
import com.javalens.ui.common.platform.Layout;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.Region;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The title bar the application draws. Windows itself is not there in tests; its side was checked with messages to a real window. */
class TitleRowTest {
    @TempDir
    static Path tmp;
    Path home;

    @BeforeEach
    void ownHome(TestInfo t) {
        home = tmp.resolve(t.getTestMethod().orElseThrow().getName());
    }

    private static Region row(App app) {
        return (Region) app.stage.getScene().lookup(".jl-title-bar");
    }

    /** With the icon and the window buttons, as on Windows. */
    private static WindowFrame.Bar ownFrame(App app) throws ReflectiveOperationException {
        Region row = row(app);
        Method m = row.getClass().getDeclaredMethod("setOwnFrame", boolean.class);
        m.setAccessible(true);
        m.invoke(row, true);
        app.layout();
        return (WindowFrame.Bar) row;
    }

    private static void width(App app, double width) {
        app.stage.setMaximized(false);
        app.stage.setWidth(width);
        Fx.await("the window is " + width + " wide", () -> Math.abs(app.stage.getScene().getWidth() - width) < 1);
        app.layout();
    }

    private static Bounds place(Node n) {
        return n.localToScene(n.getLayoutBounds());
    }

    private static Node group(App app, int which) {
        return row(app).lookupAll(".jl-title-group").stream().sorted(Comparator.comparingDouble(n -> place(n).getMinX())).toList().get(which);
    }

    /** The middle of Back, Forward and the search box together. */
    private static double middle(App app) {
        return (place(group(app, 0)).getMinX() + place(row(app).lookup(".jl-search-box")).getMaxX()) / 2;
    }

    private static Part at(WindowFrame.Bar bar, Node n) {
        Bounds b = place(n);
        return bar.partAt(b.getCenterX(), b.getCenterY());
    }

    @Test
    void theSearchIsInTheMiddleOfTheWindow() {
        Fx.run(() -> {
            try (App app = new App(home)) {
                ownFrame(app);
                width(app, 1280);
                assertThat(middle(app)).isBetween(638.5, 641.5);
                double before = middle(app);
                for (double width = 1260; width >= 1020; width -= 20) {
                    width(app, width);
                    assertThat(middle(app)).as("no jump at " + width).isBetween(before - 21, before + 21);
                    if (width >= 1100) { // below that the menus leave no more room
                        assertThat(row(app).lookup(".jl-search-box").getLayoutBounds().getWidth()).as("rather beside the middle than too short").isGreaterThan(318);
                    }
                    before = middle(app);
                }
            }
        });
    }

    @Test
    void nothingOverlapsInANarrowWindow() {
        Fx.run(() -> {
            try (App app = new App(home)) {
                ownFrame(app);
                for (double width : new double[]{720, 800, 900, 1250}) {
                    width(app, width);
                    double end = 0;
                    for (Node n : row(app).getChildrenUnmodifiable()) {
                        Bounds b = place(n);
                        assertThat(b.getMinX()).as(n + " at " + width).isGreaterThanOrEqualTo(end - 0.5);
                        end = b.getMaxX();
                    }
                    assertThat(end).as("up to the corner").isBetween(width - 1, width + 0.5);
                    assertThat(row(app).lookup(".jl-search-box").getLayoutBounds().getWidth()).isGreaterThanOrEqualTo(150);
                }
                width(app, 720);
                assertThat(App.has("More menus")).isTrue();
                List<String> last = app.menus().get(app.menus().size() - 1).getItems().stream().filter(MenuItem::isVisible).map(MenuItem::getText).toList();
                assertThat(last).contains("_Tools", "_Help");
            }
        });
    }

    @Test
    void windowsKnowsWhatIsWhere() {
        Fx.run(() -> {
            try (App app = new App(home)) {
                WindowFrame.Bar bar = ownFrame(app);
                width(app, 1200);
                Region row = row(app);
                assertThat(at(bar, row.lookup(".jl-search-box"))).isEqualTo(Part.CONTENT);
                assertThat(at(bar, row.lookup(".menu-bar"))).isEqualTo(Part.CONTENT);
                assertThat(at(bar, App.find("Minimize"))).isEqualTo(Part.MINIMIZE);
                assertThat(at(bar, App.find("Maximize"))).isEqualTo(Part.MAXIMIZE);
                assertThat(bar.partAt(row.getWidth() - 0.5, 0)).as("the corner of a maximized window").isEqualTo(Part.CLOSE);
                assertThat(bar.partAt(16, 16)).isEqualTo(Part.ICON);
                assertThat(bar.partAt(place(group(app, 1)).getMinX() - 4, 16)).as("beside the search").isEqualTo(Part.CAPTION);
                assertThat(bar.partAt(500, row.getHeight() + 30)).isEqualTo(Part.CONTENT);
                for (Node n : group(app, 1).lookupAll(".toggle-button")) {
                    assertThat(at(bar, n)).isEqualTo(Part.CONTENT);
                }
            }
        });
    }

    @Test
    void theWindowButtonsWork() {
        Fx.run(() -> {
            try (App app = new App(home)) {
                WindowFrame.Bar bar = ownFrame(app);
                boolean before = app.stage.isMaximized();
                assertThat(App.has("Restore")).isEqualTo(before);
                bar.click(Part.MAXIMIZE);
                assertThat(app.stage.isMaximized()).isEqualTo(!before);
                assertThat(App.has("Restore")).isEqualTo(!before);
                bar.click(Part.MAXIMIZE);
                assertThat(app.stage.isMaximized()).isEqualTo(before);
                bar.click(Part.MINIMIZE);
                assertThat(app.stage.isIconified()).isTrue();
                app.stage.setIconified(false);
                bar.click(Part.CLOSE);
                assertThat(app.ended).isTrue();
            }
        });
    }

    @Test
    void theButtonsOfTheSidesFollowThePanels() {
        Fx.run(() -> {
            try (App app = new App(home)) {
                Layout layout = app.services.layout();
                List<ToggleButton> sides = group(app, 1).lookupAll(".toggle-button").stream().map(ToggleButton.class::cast)
                        .sorted(Comparator.comparingDouble(n -> place(n).getMinX())).toList();
                assertThat(sides).extracting(App::nameOf).containsExactly("Left Panels", "Bottom Panel", "Right Panels");
                ToggleButton left = sides.get(0);
                assertThat(left.isSelected()).isTrue();
                left.fire();
                assertThat(layout.openIn(Dock.LEFT)).isEmpty();
                assertThat(left.isSelected()).isFalse();
                left.fire();
                assertThat(layout.openIn(Dock.LEFT)).isNotEmpty();
                app.run("tw.search");
                assertThat(sides.get(1).isSelected()).as("opened another way").isTrue();
            }
        });
    }

    @Test
    void theSearchBoxNamesWhatIsOpenAndSurvivesNewKeys() throws Exception {
        Path ear = SampleArchives.writeOrderServiceEar(tmp.resolve("order-service.ear"));
        Fx.run(() -> {
            try (App app = new App(home)) {
                app.open(ear);
                assertThat(App.says("Search order-service.ear")).isTrue();
                app.services.keys().use(Keybindings.Preset.of("eclipse"), Map.of());
                app.layout();
                assertThat(App.says("Search order-service.ear")).as("the bar was built again").isTrue();
                ((SearchBox) row(app).lookup(".jl-search-box")).fire();
                app.layout();
                assertThat(App.field("Quick search").isFocused()).isTrue();
                assertThat(row(app).lookupAll(".jl-search-box")).hasSize(1);
                assertThat(row(app).getChildrenUnmodifiable()).filteredOn(MenuStrip.class::isInstance).hasSize(1);
            }
        });
    }
}

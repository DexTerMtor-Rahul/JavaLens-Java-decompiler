package com.javalens.fx.components;

import com.javalens.fx.Fx;
import com.javalens.fx.theme.WindowFrame.Part;
import javafx.beans.property.ReadOnlyDoubleWrapper;
import javafx.css.PseudoClass;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.image.ImageView;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** What the title bar is made of. */
class TitlePartsTest {
    private static final List<String> TITLES = List.of("File", "Edit", "View", "Navigate", "Search");

    private static List<String> shown(MenuStrip s) {
        return ((MenuBar) s.lookup(".menu-bar")).getMenus().stream().map(MenuItem::getText).toList();
    }

    @Test
    void menusWithoutRoomAreBehindTheLastOne() {
        Fx.run(() -> {
            List<String> filled = new ArrayList<>();
            MenuStrip strip = new MenuStrip(TITLES, t -> {
                filled.add(t);
                return List.of(new MenuItem(t + " item"));
            });
            Fx.show(new StackPane(strip), 900, 60);

            double all = strip.fit(900);
            assertThat(shown(strip)).isEqualTo(TITLES);
            double some = strip.fit(all - 1);
            assertThat(some).isLessThan(all);
            assertThat(shown(strip)).hasSizeLessThanOrEqualTo(TITLES.size()).startsWith("File", "Edit").endsWith("\u2026");

            Menu more = ((MenuBar) strip.lookup(".menu-bar")).getMenus().get(shown(strip).size() - 1);
            List<String> behind = more.getItems().stream().filter(MenuItem::isVisible).map(MenuItem::getText).toList();
            List<String> together = new ArrayList<>(shown(strip).subList(0, shown(strip).size() - 1));
            together.addAll(behind);
            assertThat(together).as("every menu once").isEqualTo(TITLES);

            strip.fit(0);
            assertThat(shown(strip)).containsExactly("\u2026");
            assertThat(strip.fit(900)).isEqualTo(all);
            assertThat(shown(strip)).isEqualTo(TITLES);
        });
    }

    @Test
    void theIconIsOnWholePixels() {
        Fx.run(() -> {
            Logo icon = Logo.icon();
            Pane root = new Pane(icon);
            Fx.show(root, 100, 60);
            for (double at : new double[]{8, 8.4, 9.5, 12.8}) {
                icon.relocate(at, at + 0.3);
                Fx.layout(root);
                Point2D p = icon.getChildrenUnmodifiable().get(0).localToScene(0, 0);
                assertThat(p.getX()).isCloseTo(Math.rint(p.getX()), within(1e-6)).isCloseTo(at, within(0.51));
                assertThat(p.getY()).isCloseTo(Math.rint(p.getY()), within(1e-6));
            }
        });
    }

    /** The window learns the scaling of its screen late, and it can change with the screen. */
    @Test
    void theIconHasThePictureForTheScalingOfTheWindow() {
        Fx.run(() -> {
            Logo icon = Logo.icon();
            ImageView picture = (ImageView) icon.getChildrenUnmodifiable().get(0);
            Stage window = Fx.show(new Pane(icon), 100, 60);
            assertThat(picture.getImage().getWidth()).isEqualTo(20);
            for (double scale : new double[]{1.25, 1.5, 1.75, 2, 1}) {
                Field f = Window.class.getDeclaredField("outputScaleX");
                f.setAccessible(true);
                ((ReadOnlyDoubleWrapper) f.get(window)).set(scale);
                assertThat(picture.getImage().getWidth()).as("at " + scale).isEqualTo(20 * scale);
            }
        });
    }

    @Test
    void theSearchBoxSaysWhatItSearches() {
        Fx.run(() -> {
            int[] opened = {0};
            SearchBox box = new SearchBox("Shift Shift", "Quick search", () -> opened[0]++);
            StackPane root = new StackPane(box);
            box.setMinWidth(0);
            box.setMaxWidth(500);
            box.setPrefWidth(500);
            Fx.show(root, 600, 60);
            assertThat(texts(box)).contains("Search");
            box.setPlace("order-service.ear");
            Fx.layout(root);
            assertThat(texts(box)).contains("Search order-service.ear", "Shift");
            assertThat(box.getAccessibleText()).isEqualTo("Search");

            box.setMaxWidth(200);
            Fx.layout(root);
            assertThat(texts(box)).as("no room for the keys").contains("Search order-service.ear").doesNotContain("Shift");
            box.fire();
            assertThat(opened[0]).isEqualTo(1);
        });
    }

    private static List<String> texts(Node n) {
        List<String> all = new ArrayList<>();
        n.lookupAll(".label").forEach(l -> {
            boolean seen = true;
            for (Node p = l; p != null; p = p.getParent()) {
                seen &= p.isVisible();
            }
            if (seen) {
                all.add(((javafx.scene.control.Label) l).getText());
            }
        });
        return all;
    }

    @Test
    void theWindowButtonsShowWhatWindowsSaysAboutTheMouse() {
        Fx.run(() -> {
            List<Part> clicked = new ArrayList<>();
            WindowButtons b = new WindowButtons(clicked::add);
            Fx.show(new StackPane(b), 400, 60);
            Button max = (Button) b.getChildren().get(1);
            Button close = (Button) b.getChildren().get(2);
            PseudoClass over = PseudoClass.getPseudoClass("over");
            PseudoClass down = PseudoClass.getPseudoClass("down");

            b.mouse(Part.CLOSE, true);
            assertThat(close.getPseudoClassStates()).contains(over, down);
            assertThat(max.getPseudoClassStates()).doesNotContain(over, down);
            b.mouse(Part.MAXIMIZE, false);
            assertThat(max.getPseudoClassStates()).contains(over).doesNotContain(down);
            b.mouse(Part.CONTENT, false);
            assertThat(max.getPseudoClassStates()).doesNotContain(over, down);

            assertThat(max.getAccessibleText()).isEqualTo("Maximize");
            b.setMaximized(true);
            assertThat(max.getAccessibleText()).isEqualTo("Restore");

            var middle = max.localToScene(max.getWidth() / 2, max.getHeight() / 2);
            assertThat(b.partAt(middle.getX(), middle.getY())).isEqualTo(Part.MAXIMIZE);
            assertThat(b.partAt(1, 1)).isEqualTo(Part.CONTENT);
            close.fire(); // screen readers do this
            assertThat(clicked).containsExactly(Part.CLOSE);
        });
    }
}

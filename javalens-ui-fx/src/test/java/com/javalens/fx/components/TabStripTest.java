package com.javalens.fx.components;

import com.javalens.fx.Fx;
import com.javalens.fx.components.TabStrip.Tab;
import com.javalens.ui.common.theme.DesignTokens;
import javafx.scene.Node;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TabStripTest {
    private static Tab tab(String name) {
        return new Tab(name, null, name, null, null, false, false, true, null);
    }

    private static TabStrip strip(String... names) {
        TabStrip s = new TabStrip("Open files");
        for (String n : names) {
            s.tabs().add(tab(n));
        }
        Fx.show(new VBox(s), 600, 200);
        return s;
    }

    private static Node node(TabStrip s, String name) {
        return s.lookupAll(".jl-tab").stream().filter(n -> n.getAccessibleText().startsWith(name)).findFirst().orElseThrow();
    }

    private static String selected(TabStrip s) {
        return s.selectedProperty().get() == null ? null : s.selectedProperty().get().name();
    }

    @Test
    void closingATabSelectsItsNeighbour() {
        Fx.run(() -> {
            TabStrip s = strip("a", "b", "c");
            s.select("b");
            Fx.press(node(s, "b"), KeyCode.DELETE);
            assertThat(selected(s)).isEqualTo("c");
            Fx.press(node(s, "c"), KeyCode.DELETE);
            assertThat(selected(s)).isEqualTo("a");
            node(s, "a").fireEvent(Fx.mouse(MouseEvent.MOUSE_CLICKED, node(s, "a"), MouseButton.MIDDLE, 1, false));
            assertThat(s.tabs()).isEmpty();
            assertThat(selected(s)).isNull();
        });
    }

    @Test
    void closingAnotherTabKeepsTheSelection() {
        Fx.run(() -> {
            TabStrip s = strip("a", "b", "c");
            s.select("c");
            s.tabs().remove(0);
            assertThat(selected(s)).isEqualTo("c");
        });
    }

    @Test
    void theArrowsMoveBetweenTabsAndTabReachesOnlyTheSelectedOne() {
        Fx.run(() -> {
            TabStrip s = strip("a", "b");
            s.select("a");
            Fx.press(node(s, "a"), KeyCode.RIGHT);
            assertThat(selected(s)).isEqualTo("b");
            assertThat(node(s, "b").isFocusTraversable()).isTrue();
            assertThat(node(s, "a").isFocusTraversable()).isFalse();
            Fx.press(node(s, "b"), KeyCode.RIGHT);
            assertThat(selected(s)).isEqualTo("b");
        });
    }

    @Test
    void aDoubleClickKeepsAPreviewTab() {
        Fx.run(() -> {
            TabStrip s = strip("a");
            s.tabs().add(new Tab("p", null, "p", null, null, false, true, true, null));
            Fx.layout(s);
            assertThat(node(s, "p").getAccessibleText()).isEqualTo("p, preview");
            Fx.click(node(s, "p"), 2, false);
            assertThat(s.tabs().get(1).preview()).isFalse();
            assertThat(selected(s)).isEqualTo("p");
            assertThat(tab("x").withPinned(true).pinned()).isTrue();
        });
    }

    @Test
    void theSelectedTabIsScrolledIntoViewAndRowsWrap() {
        Fx.run(() -> {
            TabStrip s = strip("PaymentHandler1", "PaymentHandler2", "PaymentHandler3", "PaymentHandler4", "PaymentHandler5", "PaymentHandler6");
            var window = Fx.show(new VBox(s), 400, 200);
            s.select("PaymentHandler6");
            Fx.layout(s);
            Fx.layout(s);
            Node last = node(s, "PaymentHandler6");
            assertThat(last.getBoundsInParent().getMaxX()).isBetween(300.0, 400.0);
            assertThat(s.getHeight()).isEqualTo(DesignTokens.BAR);
            s.select("PaymentHandler1");
            Fx.layout(s);
            assertThat(node(s, "PaymentHandler1").getBoundsInParent().getMinX()).isZero();

            s.select("PaymentHandler3");
            Fx.layout(s);
            window.setWidth(250);
            Fx.await("the window is narrower", () -> s.getWidth() < 300);
            Fx.layout(s);
            assertThat(node(s, "PaymentHandler3").getBoundsInParent().getMinX()).as("still in view").isGreaterThanOrEqualTo(0);
            assertThat(node(s, "PaymentHandler3").getBoundsInParent().getMaxX()).isLessThanOrEqualTo(s.getWidth());
            window.setWidth(400);
            Fx.await("the window is wide again", () -> s.getWidth() == 400);

            s.wrapProperty().set(true);
            Fx.layout(s);
            assertThat(s.getHeight()).isGreaterThan(DesignTokens.BAR);
            List<Node> all = List.copyOf(s.lookupAll(".jl-tab"));
            assertThat(all).allSatisfy(n -> assertThat(n.getBoundsInParent().getMaxX()).isLessThanOrEqualTo(400));
        });
    }
}

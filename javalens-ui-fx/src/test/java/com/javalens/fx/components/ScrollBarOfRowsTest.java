package com.javalens.fx.components;

import com.javalens.fx.Fx;
import javafx.geometry.Orientation;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.layout.Region;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The filter of the project tree replaces the whole tree: many rows, then few, then very many. */
class ScrollBarOfRowsTest {
    private static TreeItem<String> rows(int n) {
        TreeItem<String> root = new TreeItem<>("root");
        for (int i = 0; i < n; i++) {
            root.getChildren().add(new TreeItem<>("row " + i));
        }
        root.setExpanded(true);
        return root;
    }

    @Test
    void theHandleStaysLargeEnoughToGrabAndFitsAgainAfterwards() {
        Fx.run(() -> {
            TreeView<String> tree = Rows.tree("Rows", s -> RowContent.of(null, s), new RowActions<>());
            tree.setRoot(rows(200));
            Fx.show(tree, 300, 400);
            frames(tree);
            double before = thumb(tree);
            tree.setRoot(rows(3));
            Fx.await("the bar goes", () -> !bar(tree).isVisible());
            tree.setRoot(rows(20_000));
            Rows.reveal(tree, tree.getRoot().getChildren().get(4));
            frames(tree);
            double many = thumb(tree);
            assertThat(bar(tree).getWidth()).isEqualTo(10);
            tree.setRoot(rows(200));
            Rows.reveal(tree, tree.getRoot().getChildren().get(100));
            frames(tree);
            assertThat(many).as("handle in a very long list").isGreaterThanOrEqualTo(24);
            assertThat(thumb(tree)).isEqualTo(before);
        });
    }

    /** Otherwise a row that was laid out without a bar beside it brings up a second bar below the list. */
    @Test
    void rowsAskForNoWidth() {
        Fx.run(() -> {
            TreeView<String> tree = Rows.tree("Rows", s -> RowContent.of(null, s), new RowActions<>());
            tree.setRoot(rows(12));
            Fx.show(tree, 300, 500);
            assertThat(tree.lookupAll(".tree-cell")).hasSizeGreaterThan(10).allMatch(c -> c.prefWidth(-1) == 0 && ((Region) c).getWidth() > 250);
        });
    }

    private static void frames(TreeView<?> t) {
        for (int i = 0; i < 20; i++) {
            Fx.await("a frame", () -> true);
            Fx.layout(t);
        }
    }

    private static ScrollBar bar(TreeView<?> t) {
        return bar(t, Orientation.VERTICAL);
    }

    private static ScrollBar bar(TreeView<?> t, Orientation o) {
        return (ScrollBar) t.lookupAll(".scroll-bar").stream().filter(b -> ((ScrollBar) b).getOrientation() == o).findFirst().orElseThrow();
    }

    private static double thumb(TreeView<?> t) {
        return ((Region) bar(t).lookup(".thumb")).getHeight();
    }
}

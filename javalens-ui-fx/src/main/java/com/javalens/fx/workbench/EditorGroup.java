package com.javalens.fx.workbench;

import com.javalens.fx.components.TabStrip;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.input.DragEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

import java.util.function.Consumer;

/** One row of tabs with the editor in front. There are two of them after a split. */
final class EditorGroup extends BorderPane {
    private static final PseudoClass RIGHT_HALF = PseudoClass.getPseudoClass("right-half");

    final TabStrip tabs;
    private final StackPane middle = new StackPane();
    /** Shows where a tab will go that is dragged over the editor. */
    private final Region mark = new Region();
    private final Consumer<Boolean> dropped;

    /** @param dropped a tab was dropped on the editor; true when on its right half to open a second group */
    EditorGroup(String name, Consumer<Boolean> dropped) {
        this.dropped = dropped;
        tabs = new TabStrip(name);
        mark.getStyleClass().add("jl-drop-mark");
        mark.setMouseTransparent(true);
        mark.setVisible(false);
        middle.setMinSize(0, 0);
        setMinSize(0, 0);
        setTop(tabs);
        setCenter(middle);
        middle.addEventFilter(DragEvent.DRAG_OVER, this::over);
        middle.addEventFilter(DragEvent.DRAG_EXITED_TARGET, e -> mark.setVisible(false));
        middle.addEventFilter(DragEvent.DRAG_DROPPED, e -> {
            if (TabStrip.isDragging() && mark.isVisible()) {
                mark.setVisible(false);
                dropped.accept(isRight(e));
                e.setDropCompleted(true);
                e.consume();
            }
        });
    }

    private boolean canSplit = true;

    /** @param can false while there are two groups already */
    void setCanSplit(boolean can) {
        canSplit = can;
    }

    private boolean isRight(DragEvent e) {
        return canSplit && middle.sceneToLocal(e.getSceneX(), e.getSceneY()).getX() > middle.getWidth() / 2;
    }

    private void over(DragEvent e) {
        boolean right = isRight(e);
        boolean can = TabStrip.isDragging() && (!tabs.isDraggingFromHere() || right && tabs.tabs().size() > 1);
        mark.setVisible(can);
        if (can) {
            mark.pseudoClassStateChanged(RIGHT_HALF, right);
            StackPane.setMargin(mark, null);
            mark.setTranslateX(right ? middle.getWidth() / 2 : 0);
            mark.setMaxWidth(right ? middle.getWidth() / 2 : Double.MAX_VALUE);
            StackPane.setAlignment(mark, javafx.geometry.Pos.CENTER_LEFT);
            e.acceptTransferModes(TransferMode.MOVE);
            e.consume();
        }
    }

    static Editor editor(TabStrip.Tab t) {
        return t == null ? null : (Editor) t.content();
    }

    /** The editor in front, or null. */
    Editor front() {
        return editor(tabs.selectedProperty().get());
    }

    TabStrip.Tab find(Object input) {
        return tabs.tabs().stream().filter(t -> t.id().equals(input)).findFirst().orElse(null);
    }

    boolean isEmpty() {
        return tabs.tabs().isEmpty();
    }

    /** Puts the editor in front into the middle. */
    void sync() {
        Editor e = front();
        Node n = e == null ? null : e.node();
        if (n == null) {
            middle.getChildren().clear();
        } else if (middle.getChildren().isEmpty() || middle.getChildren().get(0) != n) {
            middle.getChildren().setAll(n, mark);
        }
    }
}

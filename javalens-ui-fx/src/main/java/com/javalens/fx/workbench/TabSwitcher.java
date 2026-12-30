package com.javalens.fx.workbench;

import com.javalens.fx.components.Popups;
import com.javalens.fx.components.RowActions;
import com.javalens.fx.components.RowContent;
import com.javalens.fx.components.Rows;
import com.javalens.ui.common.theme.DesignTokens;
import javafx.event.EventHandler;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import javafx.stage.Popup;

import java.util.List;

/**
 * Ctrl+Tab: the open files, the last used first. Each further press goes one on; letting go of
 * Ctrl opens. A quick press and release is the way to the file before and back again.
 */
final class TabSwitcher {
    private static final int WIDTH = 480;
    private static final int ROWS = 14;

    private final EditorArea editors;
    private ListView<EditorArea.Recent> list;
    private Popup popup;
    private Scene owner;
    /** Ctrl can be let go over the popup or over the window, whichever has the keyboard. */
    private final EventHandler<KeyEvent> released = e -> {
        if (e.getCode() == KeyCode.CONTROL) {
            choose();
        }
    };

    TabSwitcher(EditorArea editors) {
        this.editors = editors;
    }

    void step(boolean forward) {
        if (popup == null) {
            open();
        }
        int n = list.getItems().size();
        int now = list.getSelectionModel().getSelectedIndex();
        Rows.select(list, (now + (forward ? 1 : n - 1)) % n);
    }

    private void open() {
        List<Object> inputs = editors.inputs();
        list = Rows.list("Files by last use", r -> RowContent.of(r.glyph(), r.name()).detail(r.where()).tip(r.tip()),
                new RowActions<EditorArea.Recent>().onOpen(r -> {
                    choose();
                    return true;
                }).openOnClick());
        // A file that was restored but never in front comes last.
        list.getItems().setAll(editors.recent().stream().filter(r -> inputs.contains(r.input())).toList());
        editors.editors().stream().filter(e -> list.getItems().stream().noneMatch(r -> r.input().equals(e.input())))
                .forEach(e -> list.getItems().add(new EditorArea.Recent(e.input(), e.glyph(), e.name(), e.where(), e.tip())));
        list.getSelectionModel().select(0);
        StackPane box = new StackPane(list);
        box.setPrefSize(WIDTH, DesignTokens.ROW * Math.min(ROWS, list.getItems().size()) + 2 * DesignTokens.SPACE_1);
        Bounds b = editors.localToScreen(editors.getBoundsInLocal());
        popup = Popups.at(box, editors, b.getCenterX() - WIDTH / 2.0, b.getMinY() + b.getHeight() * 0.15);
        popup.setOnHidden(e -> gone());
        owner = editors.getScene();
        owner.addEventFilter(KeyEvent.KEY_RELEASED, released);
        popup.getScene().addEventFilter(KeyEvent.KEY_RELEASED, released);
        popup.getScene().addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.TAB && e.isControlDown()) {
                step(!e.isShiftDown());
                e.consume();
            } else if (e.getCode() == KeyCode.ESCAPE) {
                popup.hide(); // the list has the keyboard and would keep the key
                e.consume();
            } else if (e.getCode() == KeyCode.DOWN || e.getCode() == KeyCode.UP) {
                step(e.getCode() == KeyCode.DOWN); // with Ctrl held, which would only move the focus
                e.consume();
            }
        });
        ((Node) list).requestFocus();
    }

    private void choose() {
        if (popup != null) {
            EditorArea.Recent r = list.getSelectionModel().getSelectedItem();
            popup.hide();
            if (r != null) {
                editors.open(r.input());
            }
        }
    }

    private void gone() {
        owner.removeEventFilter(KeyEvent.KEY_RELEASED, released);
        popup = null;
    }
}

package com.javalens.fx.components;

import com.javalens.ui.common.platform.Shortcut;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;

/** Takes a shortcut by pressing it. Tab, Esc and Enter without Ctrl or Alt keep their meaning in the dialog around it. */
public final class KeyField extends HBox {
    private final ReadOnlyObjectWrapper<Shortcut> value = new ReadOnlyObjectWrapper<>();

    public KeyField(String name) {
        getStyleClass().add("jl-key-field");
        setAccessibleRole(AccessibleRole.TEXT_FIELD);
        setAccessibleText(name);
        setFocusTraversable(true);
        show(Texts.muted("Press the keys"));
        addEventHandler(MouseEvent.MOUSE_PRESSED, e -> requestFocus());
        addEventHandler(KeyEvent.KEY_PRESSED, this::pressed);
    }

    private void pressed(KeyEvent e) {
        KeyCode k = e.getCode();
        boolean alone = !e.isControlDown() && !e.isAltDown();
        if (k == KeyCode.TAB && alone || !Shortcut.isKey(k.getCode())) {
            return;
        }
        Shortcut s = new Shortcut(k.getCode(), e.isControlDown(), e.isAltDown(), e.isShiftDown());
        show(Chips.keys(s.text()));
        setAccessibleHelp(s.text());
        value.set(s);
        e.consume();
    }

    private void show(Node n) {
        getChildren().setAll(n);
    }

    /** Null until a key was pressed. */
    public ReadOnlyObjectProperty<Shortcut> valueProperty() {
        return value.getReadOnlyProperty();
    }
}

package com.javalens.fx.workbench;

import com.javalens.ui.common.platform.Commands;
import com.javalens.ui.common.platform.Keybindings;
import com.javalens.ui.common.platform.Shortcut;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.stage.PopupWindow;
import javafx.stage.Window;

import java.util.function.BooleanSupplier;

/** Runs commands by their keys, before any control sees the key. Also Shift pressed twice. */
final class Keys {
    private static final long TWICE_NANOS = 400_000_000L;

    private final Keybindings keys;
    private final Commands commands;
    private final BooleanSupplier paused;
    /** Shift went down and nothing else happened since. */
    private boolean onlyShift;
    private long lastShift;

    /** @param paused true while a dialog waits for an answer */
    Keys(Keybindings keys, Commands commands, BooleanSupplier paused) {
        this.keys = keys;
        this.commands = commands;
        this.paused = paused;
    }

    void install(Scene scene) {
        scene.addEventFilter(KeyEvent.KEY_PRESSED, this::pressed);
        scene.addEventFilter(KeyEvent.KEY_RELEASED, this::released);
        scene.addEventFilter(MouseEvent.MOUSE_PRESSED, e -> forgetShift());
    }

    private void forgetShift() {
        onlyShift = false;
        lastShift = 0;
    }

    private void pressed(KeyEvent e) {
        if (e.getCode() == KeyCode.SHIFT) {
            onlyShift = !e.isControlDown() && !e.isAltDown();
            return;
        }
        forgetShift();
        if (paused.getAsBoolean() || isMenuOpen()) {
            return;
        }
        String id = keys.command(new Shortcut(e.getCode().getCode(), e.isControlDown(), e.isAltDown(), e.isShiftDown()));
        if (id != null && commands.has(id)) {
            e.consume();
            commands.run(id);
        }
    }

    private void released(KeyEvent e) {
        if (e.getCode() != KeyCode.SHIFT || !onlyShift) {
            return;
        }
        onlyShift = false;
        long now = System.nanoTime();
        if (now - lastShift < TWICE_NANOS && !paused.getAsBoolean() && !isMenuOpen()) {
            lastShift = 0;
            commands.run(Keybindings.QUICK_SEARCH);
        } else {
            lastShift = now;
        }
    }

    /** Menus and pop-up lists have keys of their own. */
    private static boolean isMenuOpen() {
        return Window.getWindows().stream().anyMatch(w -> w instanceof PopupWindow && w.isShowing() && w.isFocused());
    }
}

package com.javalens.fx.workbench;

import com.javalens.fx.components.Overlay;
import com.javalens.fx.components.Tone;
import com.javalens.ui.common.platform.Keybindings;
import com.javalens.ui.common.platform.Layout;
import com.javalens.ui.common.platform.Services;
import javafx.scene.Node;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.stage.Stage;

/** Nothing but the code, on the whole screen. */
final class ZenMode {
    static final String COMMAND = "zenMode";

    private final Services services;
    private final Runnable toCode;
    private BorderPane frame;
    private Node menus;
    private Node bar;
    private Node status;
    private Overlay root;
    private Stage stage;
    /** The panels as they were, or null while it is off. */
    private Layout.State before;

    /** @param toCode puts the keyboard into the code */
    ZenMode(Services services, Runnable toCode) {
        this.services = services;
        this.toCode = toCode;
    }

    /** @param frame what is around the code: menus at the top, activity bar at the left, status at the bottom */
    void setContent(BorderPane frame, Overlay root) {
        this.frame = frame;
        this.root = root;
        menus = frame.getTop();
        bar = frame.getLeft();
        status = frame.getBottom();
        root.addEventHandler(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ESCAPE && isOn() && !root.isAsking()) { // nothing else wanted it
                e.consume();
                toggle();
            }
        });
    }

    void setStage(Stage s) {
        stage = s;
        s.setFullScreenExitHint("");
        s.setFullScreenExitKeyCombination(KeyCombination.NO_MATCH); // Esc closes the find bar first
        s.fullScreenProperty().addListener((o, was, now) -> {
            if (!now && isOn()) {
                toggle(); // the system ended it
            }
        });
    }

    boolean isOn() {
        return before != null;
    }

    void toggle() {
        if (isOn()) {
            Layout.State then = before;
            before = null;
            show(true);
            services.layout().reopen(then);
            stage.setFullScreen(false);
        } else {
            before = services.layout().state();
            show(false);
            services.layout().hideAll();
            stage.setFullScreen(true);
            String key = services.keys().text(COMMAND);
            root.toast(Tone.INFO, "Zen mode. Esc" + (key == null || key.isEmpty() ? "" : " or " + key) + " brings everything back.");
        }
        toCode.run();
    }

    private void show(boolean on) {
        frame.setTop(on ? menus : null);
        frame.setLeft(on ? bar : null);
        frame.setBottom(on ? status : null);
    }

    /** The panels to open at the next start: never the empty screen of this mode. */
    Layout.State layout() {
        Layout.State now = services.layout().state();
        if (isOn()) {
            now.open.clear();
            now.open.addAll(before.open);
        }
        return now;
    }
}

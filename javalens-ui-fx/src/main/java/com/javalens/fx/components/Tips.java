package com.javalens.fx.components;

import com.javalens.ui.common.theme.DesignTokens;
import javafx.scene.Node;
import javafx.scene.control.Tooltip;
import javafx.util.Duration;

/** Tooltips: one delay, one width, the shortcut at the end. */
public final class Tips {
    private Tips() {
    }

    /** Puts a tooltip on a node, replacing the one it had; an empty text removes it. */
    public static void set(Node node, String text) {
        Tooltip old = (Tooltip) node.getProperties().remove(Tips.class);
        if (old != null) {
            Tooltip.uninstall(node, old);
        }
        if (text != null && !text.isBlank()) {
            Tooltip t = of(text);
            Tooltip.install(node, t);
            node.getProperties().put(Tips.class, t);
        }
    }

    public static void set(Node node, String text, String shortcut) {
        set(node, shortcut == null || shortcut.isBlank() ? text : text + "  " + shortcut);
    }

    /** Text of the tooltip on a node, or null. */
    public static String text(Node node) {
        Tooltip t = (Tooltip) node.getProperties().get(Tips.class);
        return t == null ? null : t.getText();
    }

    public static Tooltip of(String text) {
        Tooltip t = new Tooltip(text);
        t.setShowDelay(Duration.millis(DesignTokens.TOOLTIP_DELAY_MS));
        t.setShowDuration(Duration.seconds(20));
        t.setHideDelay(Duration.millis(DesignTokens.FADE_MS));
        t.setMaxWidth(DesignTokens.CARD_WIDTH);
        t.setWrapText(true);
        return t;
    }
}

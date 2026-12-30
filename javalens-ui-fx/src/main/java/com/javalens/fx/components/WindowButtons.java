package com.javalens.fx.components;

import com.javalens.fx.theme.WindowFrame.Part;
import com.javalens.ui.common.icons.Glyph;
import javafx.css.PseudoClass;
import javafx.scene.control.Button;
import javafx.scene.layout.HBox;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Minimize, maximize and close, for a title bar the application draws. Windows itself follows the
 * mouse over them, so it can offer its layouts at the maximize button; {@link #mouse} shows what it
 * says. They are not reached with Tab, as in every window: Alt+Space opens the same as a menu.
 */
public final class WindowButtons extends HBox {
    private static final PseudoClass OVER = PseudoClass.getPseudoClass("over");
    private static final PseudoClass DOWN = PseudoClass.getPseudoClass("down");

    private final Map<Part, Button> buttons = new EnumMap<>(Part.class);

    public WindowButtons(Consumer<Part> onClick) {
        getStyleClass().add("jl-window-buttons");
        add(Part.MINIMIZE, "window-minimize", "Minimize", onClick);
        add(Part.MAXIMIZE, "window-maximize", "Maximize", onClick);
        add(Part.CLOSE, "window-close", "Close", onClick);
        buttons.get(Part.CLOSE).getStyleClass().add("jl-window-close");
    }

    private void add(Part p, String icon, String name, Consumer<Part> onClick) {
        Button b = Buttons.icon(icon, name, () -> onClick.accept(p));
        b.setFocusTraversable(false);
        buttons.put(p, b);
        getChildren().add(b);
    }

    /** The button at a point of the scene, or {@link Part#CONTENT}. */
    public Part partAt(double x, double y) {
        for (Map.Entry<Part, Button> b : buttons.entrySet()) {
            if (isVisible() && b.getValue().contains(b.getValue().sceneToLocal(x, y))) {
                return b.getKey();
            }
        }
        return Part.CONTENT;
    }

    public void mouse(Part over, boolean down) {
        buttons.forEach((p, b) -> {
            b.pseudoClassStateChanged(OVER, p == over);
            b.pseudoClassStateChanged(DOWN, p == over && down);
        });
    }

    public void setMaximized(boolean on) {
        Button b = buttons.get(Part.MAXIMIZE);
        ((Icon) b.getGraphic()).show(on ? "window-restore" : "window-maximize", Glyph.Tone.NORMAL);
        b.setAccessibleText(on ? "Restore" : "Maximize");
        Tips.set(b, on ? "Restore" : "Maximize");
    }
}

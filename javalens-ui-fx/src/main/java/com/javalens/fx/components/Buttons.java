package com.javalens.fx.components;

import com.javalens.ui.common.icons.Glyph;
import com.javalens.ui.common.theme.DesignTokens;
import javafx.collections.ObservableList;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ToggleButton;

import java.util.List;
import java.util.function.Supplier;

/**
 * Every button of the application. A screen has at most one {@link #primary}; toolbars and headers
 * use {@link #icon}. Use {@link Availability} instead of {@code setDisable}.
 */
public final class Buttons {
    private Buttons() {
    }

    // ------------------------------------------------------------------ with text

    /** The one action the screen is for. */
    public static Button primary(String text, Runnable action) {
        return button(text, null, action, "accent");
    }

    public static Button normal(String text, Runnable action) {
        return button(text, null, action);
    }

    public static Button normal(String text, String icon, Runnable action) {
        return button(text, icon, action);
    }

    /** No frame until the pointer is over it. */
    public static Button quiet(String text, String icon, Runnable action) {
        return button(text, icon, action, "flat");
    }

    /** Deletes or overwrites something. */
    public static Button danger(String text, Runnable action) {
        return button(text, null, action, "danger");
    }

    /** An action inside a sentence or a message. */
    public static Button link(String text, Runnable action) {
        return button(text, null, action, "flat", "jl-link");
    }

    private static Button button(String text, String icon, Runnable action, String... styles) {
        Button b = new Button(text);
        b.setMnemonicParsing(false);
        b.getStyleClass().addAll(styles);
        if (icon != null) {
            b.setGraphic(new Icon(icon, styles.length > 0 && styles[0].equals("accent") ? Glyph.Tone.ON_ACCENT : Glyph.Tone.NORMAL));
        }
        b.setOnAction(e -> action.run());
        return b;
    }

    // ------------------------------------------------------------------ icons only

    public static Button icon(String icon, String name, Runnable action) {
        return icon(icon, name, null, action);
    }

    /**
     * A 28 px button with an icon.
     *
     * @param name     what it does, for the tooltip and for screen readers
     * @param shortcut the key that does the same, or null
     */
    public static Button icon(String icon, String name, String shortcut, Runnable action) {
        Button b = new Button();
        b.setOnAction(e -> action.run());
        return iconOnly(b, icon, DesignTokens.ICON, name, shortcut);
    }

    /** An icon button that stays pressed in. */
    public static ToggleButton toggle(String icon, String name, String shortcut) {
        return iconOnly(new ToggleButton(), icon, DesignTokens.ICON, name, shortcut);
    }

    /** A button of the activity bar: shows or hides a view and stays lit while it is open. */
    public static ToggleButton activity(String icon, String name, String shortcut) {
        ToggleButton b = iconOnly(new ToggleButton(), icon, DesignTokens.ICON_BAR, name, shortcut);
        b.getStyleClass().add("jl-activity");
        return b;
    }

    /** A 12 px mark inside a tab, field or row. */
    static Button mark(String icon, String name, Runnable action) {
        Button b = new Button();
        b.setOnAction(e -> action.run());
        b.setFocusTraversable(false);
        return iconOnly(b, icon, DesignTokens.ICON_SMALL, name, null);
    }

    static <B extends ButtonBase> B iconOnly(B b, String icon, int size, String name, String shortcut) {
        b.getStyleClass().addAll("flat", "button-icon");
        b.setGraphic(new Icon(icon, size, Glyph.Tone.NORMAL));
        b.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        b.setAccessibleText(name);
        Tips.set(b, name, shortcut);
        return b;
    }

    // ------------------------------------------------------------------ with a menu

    /** A button that opens a menu; {@code name} says what is chosen there. */
    public static MenuButton dropDown(String text, String icon, String name, List<? extends MenuItem> items) {
        MenuButton b = new MenuButton(text);
        b.setMnemonicParsing(false);
        if (icon != null) {
            b.setGraphic(new Icon(icon));
        }
        b.setAccessibleText(name + ": " + text);
        b.textProperty().addListener((o, was, now) -> b.setAccessibleText(name + ": " + now));
        Tips.set(b, name);
        fill(b, items);
        return b;
    }

    /** The same for a menu that is different each time it opens. */
    public static MenuButton dropDown(String text, String icon, String name, Supplier<? extends List<? extends MenuItem>> items) {
        MenuButton b = dropDown(text, icon, name, items.get()); // JavaFX doesn't open a menu that is empty
        b.setOnShowing(e -> b.getItems().setAll(items.get()));
        return b;
    }

    /** An icon button that opens a menu, for example "More actions". */
    public static MenuButton iconMenu(String icon, String name, List<? extends MenuItem> items) {
        MenuButton b = iconOnly(new MenuButton(), icon, DesignTokens.ICON, name, null);
        fill(b, items);
        return b;
    }

    /** The same for a menu that is different each time it opens. */
    public static MenuButton iconMenu(String icon, String name, Supplier<? extends List<? extends MenuItem>> items) {
        // Filled at once as well: JavaFX doesn't open a menu that is empty.
        MenuButton b = iconMenu(icon, name, items.get());
        b.setOnShowing(e -> b.getItems().setAll(items.get()));
        return b;
    }

    private static void fill(MenuButton b, List<? extends MenuItem> items) {
        ObservableList<MenuItem> list = b.getItems();
        list.setAll(items);
        Menus.explain(b);
    }
}

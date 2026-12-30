package com.javalens.fx.components;

import com.javalens.ui.common.icons.Glyph;
import javafx.event.ActionEvent;
import javafx.event.Event;
import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Menu items for the menu bar, context menus and drop-down buttons. The shortcut is shown, not
 * registered: the keymap runs the action, so a key can't fire twice.
 */
public final class Menus {
    private static final String REASON = "unavailable-reason";
    private static final String ACTION = "unavailable-action";

    private Menus() {
    }

    /** Text in the shortcut column that never reacts to a key itself; also fits "Shift Shift". */
    private static final class Shown extends KeyCombination {
        private final String text;

        Shown(String text) {
            this.text = text;
        }

        @Override
        public boolean match(KeyEvent event) {
            return false;
        }

        @Override
        public String getDisplayText() {
            return text;
        }

        @Override
        public String getName() {
            return text;
        }

        @Override
        public boolean equals(Object o) {
            return o == this;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(this);
        }
    }

    /**
     * An item that runs an action.
     *
     * @param icon     name of its icon, or null
     * @param shortcut key shown at its right, or null
     */
    public static MenuItem item(String icon, String text, String shortcut, Runnable action) {
        MenuItem i = new MenuItem(text, icon == null ? null : new Icon(icon));
        i.setMnemonicParsing(true);
        if (shortcut != null && !shortcut.isBlank()) {
            i.setAccelerator(new Shown(shortcut));
        }
        i.setOnAction(e -> action.run());
        return i;
    }

    /** An item with the picture of a thing rather than of an action. */
    public static MenuItem item(Glyph glyph, String text, Runnable action) {
        MenuItem i = item((String) null, text, null, action);
        i.setMnemonicParsing(false);
        i.setGraphic(new GlyphView(glyph));
        return i;
    }

    public static CheckMenuItem check(String text, boolean on, Consumer<Boolean> action) {
        CheckMenuItem i = new CheckMenuItem(text);
        i.setSelected(on);
        i.setOnAction(e -> action.accept(i.isSelected()));
        return i;
    }

    public static CheckMenuItem check(String text, boolean on, Consumer<Boolean> action, String shortcut) {
        CheckMenuItem i = check(text, on, action);
        if (shortcut != null) {
            i.setAccelerator(new Shown(shortcut));
        }
        return i;
    }

    public static RadioMenuItem choice(String text, boolean on, ToggleGroup group, Runnable action) {
        RadioMenuItem i = new RadioMenuItem(text);
        i.setToggleGroup(group);
        i.setSelected(on);
        i.setOnAction(e -> action.run());
        return i;
    }

    public static RadioMenuItem choice(String text, boolean on, String shortcut, Runnable action) {
        RadioMenuItem i = choice(text, on, (ToggleGroup) null, action);
        if (shortcut != null) {
            i.setAccelerator(new Shown(shortcut));
        }
        return i;
    }

    /** One of several choices that are made again each time the menu opens. */
    public static RadioMenuItem choice(String text, boolean on, Runnable action) {
        return choice(text, on, (ToggleGroup) null, action);
    }

    /** A heading over the items that follow. */
    public static MenuItem section(String text) {
        MenuItem i = new MenuItem(text);
        i.setMnemonicParsing(false);
        i.getStyleClass().add("jl-menu-section");
        i.setDisable(true); // the arrow keys pass over it
        return i;
    }

    public static MenuItem line() {
        return new SeparatorMenuItem();
    }

    public static Menu sub(String icon, String text, List<? extends MenuItem> items) {
        Menu m = new Menu(text, icon == null ? null : new Icon(icon));
        m.setMnemonicParsing(false);
        m.getItems().setAll(items);
        explain(m);
        return m;
    }

    /** A menu of the menu bar. {@code fill} gives its items each time it opens. */
    static Menu top(String title, Function<String, List<MenuItem>> fill) {
        Menu m = new Menu(title);
        // JavaFX doesn't open a menu without items, so it can't be left empty until then.
        m.getItems().setAll(fill.apply(title));
        m.setOnShowing(e -> {
            if (e.getTarget() == m) { // not a sub menu
                m.getItems().setAll(fill.apply(title));
            }
        });
        explain(m);
        return m;
    }

    /**
     * The menu of the right mouse button. JavaFX itself leaves such a menu open on a click into the
     * node it belongs to, which can be the whole editor, so that click closes it here.
     */
    public static ContextMenu context(List<? extends MenuItem> items) {
        ContextMenu m = new ContextMenu();
        m.getItems().setAll(items);
        EventHandler<Event> away = e -> m.hide();
        m.setOnShown(e -> {
            explain(m.getItems());
            Node owner = m.getOwnerNode();
            if (owner != null) {
                owner.addEventFilter(MouseEvent.MOUSE_PRESSED, away);
                owner.addEventFilter(ContextMenuEvent.CONTEXT_MENU_REQUESTED, away); // the next menu takes its place
                m.setOnHidden(h -> {
                    owner.removeEventFilter(MouseEvent.MOUSE_PRESSED, away);
                    owner.removeEventFilter(ContextMenuEvent.CONTEXT_MENU_REQUESTED, away);
                });
            }
        });
        return m;
    }

    /** Dims an item that can't run now and says why in its tooltip; null makes it available again. */
    public static <I extends MenuItem> I unavailable(I item, String reason) {
        item.getStyleClass().remove("jl-unavailable");
        if (item.getProperties().remove(REASON) != null) {
            @SuppressWarnings("unchecked")
            EventHandler<ActionEvent> action = (EventHandler<ActionEvent>) item.getProperties().remove(ACTION);
            item.setOnAction(action);
        }
        if (reason != null) {
            item.getStyleClass().add("jl-unavailable");
            item.getProperties().put(REASON, reason);
            item.getProperties().put(ACTION, item.getOnAction());
            item.setOnAction(null);
        }
        return item;
    }

    /** Why an item can't run, or null when it can. */
    public static String reason(MenuItem item) {
        return (String) item.getProperties().get(REASON);
    }

    static void explain(MenuButton b) {
        b.addEventHandler(MenuButton.ON_SHOWN, e -> explain(b.getItems()));
    }

    public static void explain(Menu m) {
        m.addEventHandler(Menu.ON_SHOWN, e -> explain(m.getItems()));
    }

    /** The rows exist only while the menu is open, so tooltips are put on them then. */
    private static void explain(List<MenuItem> items) {
        EventHandler<MouseEvent> stay = MouseEvent::consume;
        for (MenuItem i : new ArrayList<>(items)) {
            String reason = reason(i);
            Node row = i.getStyleableNode();
            if (reason == null || row == null || row.getProperties().put(REASON, reason) != null) {
                continue;
            }
            row.addEventFilter(MouseEvent.MOUSE_PRESSED, stay);
            row.addEventFilter(MouseEvent.MOUSE_RELEASED, stay);
            Tips.set(row, reason);
        }
    }
}

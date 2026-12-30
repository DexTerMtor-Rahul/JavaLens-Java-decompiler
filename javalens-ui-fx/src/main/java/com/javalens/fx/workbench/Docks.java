package com.javalens.fx.workbench;

import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.Menus;
import com.javalens.fx.components.PanelHeader;
import com.javalens.fx.components.SideStack;
import com.javalens.fx.components.SplitBox;
import com.javalens.fx.components.TabStrip;
import com.javalens.ui.common.icons.Glyph;
import com.javalens.ui.common.platform.ContextKey;
import com.javalens.ui.common.platform.Dock;
import com.javalens.ui.common.platform.Layout;
import com.javalens.ui.common.platform.Services;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * The editor area with the panels around it, always as {@link Layout} says. The sides show their
 * open views one above the other; the bottom shows one, with a tab for each. A view is built when
 * it is first shown and keeps its state while it is hidden or moved.
 */
final class Docks extends StackPane {
    private final Services services;
    private final Layout layout;
    private final CommandMenus menus;
    private final Runnable focusEditor;
    private final Map<String, Supplier<ViewContent>> makers = new HashMap<>();
    private final Map<String, ViewContent> made = new HashMap<>();
    /** The frame around a view at a side, by view. */
    private final Map<String, Node> panels = new HashMap<>();
    private final SideStack<String> left;
    private final SideStack<String> right;
    private final TabStrip tabs = new TabStrip("Panels at the bottom");
    private final BorderPane bottom = new BorderPane();
    private final SplitBox aboveBottom;
    private final Map<Dock, SplitBox> boxes = new HashMap<>();
    private final Map<Dock, List<String>> shown = new HashMap<>();
    private boolean maximized;
    private boolean syncing;

    Docks(Services services, Map<String, Supplier<ViewContent>> makers, CommandMenus menus, Node editor, Runnable focusEditor) {
        this.services = services;
        this.layout = services.layout();
        this.makers.putAll(makers);
        this.menus = menus;
        this.focusEditor = focusEditor;
        left = new SideStack<>("left", layout::share, layout::setShare);
        right = new SideStack<>("right", layout::share, layout::setShare);
        for (Node side : List.of(left, right, bottom)) {
            side.getStyleClass().add("jl-panel");
        }
        bottom.setTop(tabs);
        SplitBox besideRight = box(Dock.RIGHT, "the panels at the right", Orientation.HORIZONTAL, editor, right, false);
        SplitBox sides = box(Dock.LEFT, "the panels at the left", Orientation.HORIZONTAL, left, besideRight, true);
        aboveBottom = sides;
        getChildren().add(box(Dock.BOTTOM, "the panel at the bottom", Orientation.VERTICAL, sides, bottom, false));
        tabs.setOnClose(t -> hide((String) t.id()));
        tabs.setMenu(t -> placeMenu((String) t.id()));
        tabs.selectedProperty().addListener((o, was, now) -> {
            if (!syncing && now != null) {
                show((String) now.id());
            }
        });
        layout.onChange(this::sync);
        services.keys().onChange(() -> {
            panels.clear();
            shown.clear();
            sync();
        });
        sceneProperty().addListener((o, was, now) -> {
            if (now != null) {
                now.focusOwnerProperty().addListener((x, a, b) -> services.context().set(ContextKey.VIEW_FOCUSED, focused() != null));
            }
        });
        sync();
    }

    private SplitBox box(Dock d, String name, Orientation way, Node first, Node second, boolean firstKeepsSize) {
        SplitBox b = new SplitBox(name, way, first, second, firstKeepsSize, d.normal(), d.least());
        b.sizeProperty().set(layout.size(d));
        b.sizeProperty().addListener((o, was, now) -> layout.setSize(d, now.intValue()));
        boxes.put(d, b);
        return b;
    }

    // ------------------------------------------------------------------ following the layout

    private void sync() {
        boxes.forEach((d, b) -> b.sizeProperty().set(layout.size(d)));
        side(left, Dock.LEFT);
        side(right, Dock.RIGHT);
        List<Layout.View> all = layout.in(Dock.BOTTOM);
        List<Layout.View> open = layout.openIn(Dock.BOTTOM);
        bottom.setVisible(!open.isEmpty());
        if (open.isEmpty()) {
            setMaximized(false);
            shown.remove(Dock.BOTTOM);
            return;
        }
        Layout.View v = open.get(0);
        List<String> now = new ArrayList<>(all.stream().map(Layout.View::id).toList());
        now.add(v.id());
        if (now.equals(shown.put(Dock.BOTTOM, now))) {
            return;
        }
        syncing = true;
        tabs.tabs().setAll(all.stream().map(x -> new TabStrip.Tab(x.id(), Glyph.icon(x.icon()), x.title(), null, null, false, false, false, null)).toList());
        tabs.select(v.id());
        syncing = false;
        ViewContent c = content(v.id());
        List<Node> tools = new ArrayList<>(c.actions());
        tools.add(Buttons.iconMenu("ellipsis", v.title() + ": more actions", () -> more(v.id())));
        tools.add(Buttons.icon(maximized ? "chevron-down" : "chevron-up", maximized ? "Restore the panel" : "Maximize the panel", () -> setMaximized(!maximized)));
        tools.add(Buttons.icon("hide", "Hide " + v.title(), menus.key("hideView"), () -> hide(v.id())));
        tabs.setTools(tools);
        bottom.setCenter(c.node());
    }

    private void side(SideStack<String> stack, Dock d) {
        List<String> open = layout.openIn(d).stream().map(Layout.View::id).toList();
        if (!open.equals(shown.put(d, open))) {
            stack.show(open, id -> panels.computeIfAbsent(id, this::panel));
        }
    }

    private Node panel(String id) {
        ViewContent c = content(id);
        PanelHeader header = new PanelHeader(layout.view(id).title(), c.actions(), () -> more(id), menus.key("hideView"), () -> hide(id));
        if (c.count() != null) {
            header.setCount(c.count().getValue());
            c.count().addListener((o, was, now) -> header.setCount(now));
        }
        BorderPane p = new BorderPane(c.node(), header, null, null, null);
        p.setMinSize(0, 0);
        return p;
    }

    private ViewContent content(String id) {
        ViewContent c = made.get(id);
        if (c == null) {
            c = makers.get(id).get();
            made.put(id, c);
        }
        return c;
    }

    /** The bottom panel over the whole height, for long results. */
    private void setMaximized(boolean on) {
        if (maximized != on) {
            maximized = on;
            aboveBottom.setVisible(!on);
            shown.remove(Dock.BOTTOM);
            sync();
        }
    }

    // ------------------------------------------------------------------ menus

    private List<MenuItem> more(String id) {
        List<MenuItem> items = new ArrayList<>(content(id).more());
        if (!items.isEmpty()) {
            items.add(Menus.line());
        }
        items.addAll(placeMenu(id));
        return items;
    }

    List<MenuItem> placeMenu(String id) {
        List<MenuItem> items = new ArrayList<>();
        for (Dock d : Dock.values()) {
            if (d != layout.dockOf(id)) {
                items.add(Menus.item(null, "Move to " + d.label(), null, () -> {
                    panels.remove(id);
                    layout.move(id, d);
                    focus(id);
                }));
            }
        }
        if (layout.isOpen(id)) {
            items.add(Menus.line());
            items.add(Menus.item("hide", "Hide", focusedOrNull(id), () -> hide(id)));
        }
        return items;
    }

    private String focusedOrNull(String id) {
        return id.equals(focused()) ? menus.key("hideView") : null;
    }

    // ------------------------------------------------------------------ showing and hiding

    /** Opens a view and puts the keyboard into it. */
    void show(String id) {
        if (maximized && layout.dockOf(id) != Dock.BOTTOM) {
            setMaximized(false);
        }
        layout.open(id);
        focus(id);
    }

    private void focus(String id) {
        applyCss(); // a panel shown just now can only take the focus when it has its controls
        layout();
        content(id).focus();
    }

    void hide(String id) {
        boolean inIt = id.equals(focused());
        layout.hide(id);
        if (inIt) {
            focusEditor.run();
        }
    }

    /** What the key of a view does: go there, or away again when the user is in it already. */
    void toggle(String id) {
        if (id.equals(focused())) {
            hide(id);
        } else {
            show(id);
        }
    }

    /** Closes all panels of a side, or opens those again that were closed this way. */
    void toggle(Dock d) {
        String id = focused();
        if (d != Dock.BOTTOM && maximized) {
            setMaximized(false); // the sides can't be seen behind it
        }
        layout.toggle(d);
        if (id != null && !layout.isOpen(id)) {
            focusEditor.run();
        }
    }

    void hideFocused() {
        String id = focused();
        if (id != null) {
            hide(id);
        }
    }

    /** The view the keyboard is in, or null. */
    String focused() {
        return around(getScene() == null ? null : getScene().getFocusOwner());
    }

    /** What is selected in the view around a control; {@link Subject#NONE} when it is in no view. */
    Subject subject(Node of) {
        String id = around(of);
        return id == null ? Subject.NONE : content(id).subject();
    }

    private String around(Node inner) {
        for (Node n = inner; n != null; n = n.getParent()) {
            if (n == bottom) {
                List<Layout.View> open = layout.openIn(Dock.BOTTOM);
                return open.isEmpty() ? null : open.get(0).id();
            }
            for (Map.Entry<String, Node> p : panels.entrySet()) {
                if (p.getValue() == n) {
                    return p.getKey();
                }
            }
        }
        return null;
    }

    boolean isMaximized() {
        return maximized;
    }
}

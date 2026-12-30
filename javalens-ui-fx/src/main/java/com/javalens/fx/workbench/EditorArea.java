package com.javalens.fx.workbench;

import com.javalens.api.vfs.Entry;
import com.javalens.fx.components.Menus;
import com.javalens.fx.components.SplitBox;
import com.javalens.fx.components.TabStrip;
import com.javalens.ui.common.editor.Place;
import com.javalens.ui.common.icons.Glyph;
import com.javalens.ui.common.platform.ContextKey;
import com.javalens.ui.common.platform.NavigationHistory;
import com.javalens.ui.common.platform.Services;
import com.javalens.ui.common.platform.Session;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * The open files in the middle of the window, in one or two groups of tabs, or the start page while
 * there are none. It also knows where the user has been, for Back and Forward.
 */
public final class EditorArea extends StackPane {
    /** How to open something. */
    public enum How {
        /** In a tab that stays. The keyboard goes there. */
        KEEP,
        /** In the one tab that the next preview replaces. The keyboard stays where it is. */
        PREVIEW,
        /** In the other group, which is made when there is only one. */
        BESIDE
    }

    /** A file the user had in front, for Recent Files and Ctrl+Tab. */
    public record Recent(Object input, Glyph glyph, String name, String where, String tip) {
    }

    private record Location(Object input, Place place) {
        @Override
        public boolean equals(Object o) {
            return o instanceof Location l && input.equals(l.input) && Place.same(place, l.place);
        }

        @Override
        public int hashCode() {
            return input.hashCode();
        }
    }

    private record Closed(Object input, Place place, boolean pinned) {
    }

    private static final int REOPENED = 20;
    private static final int RECENT = 30;
    private static final double LEAST = 160;

    private final Services services;
    private final List<EditorProvider> providers = new ArrayList<>();
    private final EditorGroup first = group("Open files");
    private final EditorGroup second = group("Open files at the right");
    private final SplitBox split = new SplitBox("the open files at the left", Orientation.HORIZONTAL, first, second, true, LEAST, LEAST);
    private EditorGroup active = first;
    private final Deque<Closed> closed = new ArrayDeque<>();
    private final Deque<Recent> recent = new ArrayDeque<>();
    private final NavigationHistory<Location> history = new NavigationHistory<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final List<Runnable> caretListeners = new CopyOnWriteArrayList<>();
    private Supplier<Node> startPage = BorderPane::new;
    private Function<Object, List<MenuItem>> menuExtras = i -> List.of();
    private Node start;
    private CommandMenus menus;
    /** The editor that the newest place of the history belongs to. */
    private Editor here;
    /** Several things change together; the rest of the window hears of it once, at the end. */
    private boolean busy;
    /** On the way back or forward: the place that is reached is in the history already. */
    private boolean stepping;
    private int share;
    private boolean fitting;

    EditorArea(Services services) {
        this.services = services;
        share = services.session().last().split;
        getStyleClass().add("jl-editor");
        setMinSize(0, 0);
        split.widthProperty().addListener(o -> fit());
        split.sizeProperty().addListener((o, was, now) -> {
            if (!fitting && split.getWidth() > 0) {
                share = (int) Math.round(100 * now.doubleValue() / split.getWidth());
                if (now.doubleValue() == LEAST) {
                    share = 50; // a double-click on the line: both the same again
                    fit();
                }
            }
        });
        for (EditorGroup g : List.of(first, second)) {
            g.tabs.wrapProperty().set(services.lens().settings().wrapTabs);
            services.preferences().follow(s -> s.wrapTabs, g.tabs.wrapProperty()::set);
        }
        history.onChange(() -> {
            services.context().set(ContextKey.CAN_GO_BACK, history.canGoBack());
            services.context().set(ContextKey.CAN_GO_FORWARD, history.canGoForward());
        });
        sceneProperty().addListener((o, was, now) -> {
            if (now != null) {
                now.focusOwnerProperty().addListener((x, a, b) -> focused(b));
            }
        });
    }

    private EditorGroup group(String name) {
        EditorGroup[] g = new EditorGroup[1];
        g[0] = new EditorGroup(name, right -> dropped(g[0], right));
        g[0].tabs.setOnClose(t -> close(g[0], t));
        g[0].tabs.setMenu(t -> menuOf(g[0], t));
        g[0].tabs.setOnMovedIn(t -> {
            active = g[0];
            refresh();
            focus();
        });
        g[0].tabs.selectedProperty().addListener(o -> refresh());
        g[0].addEventFilter(MouseEvent.MOUSE_PRESSED, e -> activate(g[0]));
        return g[0];
    }

    private void fit() {
        fitting = true;
        split.sizeProperty().set(split.getWidth() * share / 100);
        fitting = false;
    }

    void setMenus(CommandMenus m) {
        menus = m;
    }

    /** Items at the end of a tab's menu, for the input of the tab. */
    public void setTabMenu(Function<Object, List<MenuItem>> extras) {
        menuExtras = extras;
    }

    void addProvider(EditorProvider p) {
        providers.add(p);
    }

    void setStartPage(Supplier<Node> page) {
        startPage = page;
    }

    // ------------------------------------------------------------------ what is open

    /** The file that a tab shows or is about, or null. */
    public static Entry fileOf(Object input) {
        return input instanceof Entry e ? e : input instanceof AboutFile a ? a.entry() : null;
    }

    /** The editor being worked in, or null. */
    public Editor current() {
        return active.front();
    }

    /** Called when another tab, or none, is worked in, and when the content of the current one changed. */
    public void onChange(Runnable r) {
        listeners.add(r);
    }

    /** Called when the caret of the current editor moved. */
    public void onCaret(Runnable r) {
        caretListeners.add(r);
    }

    /** The files of all tabs, from left to right. */
    public List<Object> inputs() {
        return editors().stream().map(Editor::input).toList();
    }

    public List<Editor> editors() {
        List<Editor> all = new ArrayList<>();
        first.tabs.tabs().forEach(t -> all.add(EditorGroup.editor(t)));
        second.tabs.tabs().forEach(t -> all.add(EditorGroup.editor(t)));
        return all;
    }

    /** The files that were in front, the latest first. Also those that are closed now. */
    public List<Recent> recent() {
        return List.copyOf(recent);
    }

    public boolean isSplit() {
        return !second.isEmpty();
    }

    /** From an editor: its caret moved. */
    public void caretMoved(Editor e) {
        if (e == current() && !busy) {
            caretListeners.forEach(Runnable::run);
        }
    }

    /** From an editor: it shows something else, for example the class it was reading. */
    public void contentChanged(Editor e) {
        if (e == current() && !busy) {
            listeners.forEach(Runnable::run);
        }
    }

    // ------------------------------------------------------------------ keeping the window in step

    void showSelected() {
        refresh();
    }

    private void focused(Node owner) {
        for (Node n = owner; n != null; n = n.getParent()) {
            if (n == first || n == second) {
                activate((EditorGroup) n);
                return;
            }
        }
    }

    /** The user went to a group. While tabs move, the keyboard moves with them and that says nothing. */
    private void activate(EditorGroup g) {
        if (!busy && g != active && !g.isEmpty()) {
            active = g;
            refresh();
        }
    }

    /** Does something that may change several tabs, then tells everyone once. */
    private void change(Runnable r) {
        if (busy) {
            r.run();
            return;
        }
        note();
        busy = true;
        try {
            r.run();
        } finally {
            busy = false;
        }
        arrive();
    }

    private void refresh() {
        change(() -> { });
    }

    /** The place being left, as it is now. */
    private void note() {
        if (here != null) {
            history.moved(new Location(here.input(), here.place()));
        }
    }

    private void arrive() {
        if (first.isEmpty() && !second.isEmpty()) {
            closeUp();
        }
        if (active.isEmpty()) {
            active = first;
        }
        names();
        first.sync();
        second.sync();
        second.setVisible(!second.isEmpty());
        first.setCanSplit(second.isEmpty());
        second.setCanSplit(false);
        first.tabs.setGroupFocused(active == first);
        second.tabs.setGroupFocused(active == second);
        Editor e = current();
        services.context().set(ContextKey.TAB_OPEN, e != null);
        services.context().set(ContextKey.FILE_OPEN, e != null && e.isFile());
        services.context().set(ContextKey.CLASS_OPEN, e != null && e.isClass());
        services.context().set(ContextKey.TWO_TABS, first.tabs.tabs().size() + second.tabs.tabs().size() > 1);
        services.context().set(ContextKey.CLOSED_TAB, !closed.isEmpty());
        if (e != null) {
            show(split);
            Location l = new Location(e.input(), e.place());
            if (stepping) {
                history.moved(l);
            } else {
                history.visit(l);
            }
            remember(e);
        } else {
            if (start == null) {
                start = startPage.get();
            }
            show(start);
        }
        here = e;
        listeners.forEach(Runnable::run);
    }

    private void show(Node n) {
        if (getChildren().size() != 1 || getChildren().get(0) != n) {
            getChildren().setAll(n);
        }
    }

    private void remember(Editor e) {
        recent.removeIf(r -> r.input().equals(e.input()));
        recent.push(new Recent(e.input(), e.glyph(), e.name(), e.where(), e.tip()));
        while (recent.size() > RECENT) {
            recent.removeLast();
        }
    }

    /** The left group has no tabs left, so the right one takes its place. */
    private void closeUp() {
        busy = true;
        TabStrip.Tab front = second.tabs.selectedProperty().get();
        List<TabStrip.Tab> all = List.copyOf(second.tabs.tabs());
        second.tabs.tabs().clear();
        first.tabs.tabs().setAll(all);
        first.tabs.select(front.id());
        active = first;
        busy = false;
    }

    /** Tabs with the same name also show what tells them apart. */
    private void names() {
        Map<Object, String> details = new HashMap<>();
        List<Editor> all = editors();
        all.forEach(e -> details.put(e.input(), detail(e, all.stream().filter(x -> x.name().equals(e.name()) && !x.input().equals(e.input())).toList())));
        busy = true;
        for (EditorGroup g : List.of(first, second)) {
            for (TabStrip.Tab t : List.copyOf(g.tabs.tabs())) {
                String detail = details.get(t.id());
                if (!Objects.equals(detail, t.detail())) {
                    g.tabs.update(t.withDetail(detail));
                }
            }
        }
        busy = false;
    }

    /** The first of package, archive and the archive around it that no other tab with the name has. */
    private static String detail(Editor e, List<Editor> namesakes) {
        if (namesakes.isEmpty()) {
            return null;
        }
        for (Function<Editor, String> f : List.<Function<Editor, String>>of(Editor::where, Editor::origin, Editor::outside)) {
            if (namesakes.stream().noneMatch(x -> f.apply(x).equals(f.apply(e)))) {
                return f.apply(e);
            }
        }
        return e.tip();
    }

    // ------------------------------------------------------------------ opening

    /** Opens something in a tab that stays, or goes to its tab. False when no feature can show it. */
    public boolean open(Object input) {
        return open(input, null, How.KEEP);
    }

    /**
     * Opens something at a place.
     *
     * @param place null for where it was left, or the start
     */
    public boolean open(Object input, Place place, How how) {
        boolean[] done = {false};
        change(() -> done[0] = reveal(input, place, how));
        if (done[0] && how != How.PREVIEW) {
            focus();
        }
        return done[0];
    }

    /** Moves within the current file, so that Back returns to where the user was. */
    public void jump(Runnable go) {
        change(go);
    }

    private boolean reveal(Object input, Place place, How how) {
        for (EditorProvider p : providers) {
            Object accepted = p.accept(input);
            if (accepted != null) {
                reveal(p, accepted, place, how);
                return true;
            }
        }
        return false;
    }

    private void reveal(EditorProvider p, Object input, Place place, How how) {
        EditorGroup g = how == How.BESIDE ? other(active) : active;
        TabStrip.Tab t = g.find(input);
        if (t == null && how != How.BESIDE && other(g).find(input) != null) {
            g = other(g);
            t = g.find(input);
        }
        if (t == null) {
            Editor e = p.open(input);
            boolean preview = how == How.PREVIEW;
            t = new TabStrip.Tab(input, e.glyph(), e.name(), null, e.tip(), false, preview, true, e);
            TabStrip.Tab before = !preview ? null : g.tabs.tabs().stream().filter(TabStrip.Tab::preview).findFirst().orElse(null);
            if (before != null) {
                g.tabs.tabs().set(g.tabs.tabs().indexOf(before), t);
                EditorGroup.editor(before).closed();
            } else {
                // Beside the tab the user came from, not at the far end, but never among the pinned ones.
                TabStrip.Tab from = g.tabs.selectedProperty().get();
                int pinned = (int) g.tabs.tabs().stream().filter(TabStrip.Tab::pinned).count();
                g.tabs.tabs().add(Math.max(pinned, from == null ? 0 : g.tabs.tabs().indexOf(from) + 1), t);
            }
        } else if (how != How.PREVIEW && t.preview()) {
            g.tabs.update(t.kept());
        }
        g.tabs.select(input);
        active = g;
        if (place != null) {
            g.front().show(place);
        }
    }

    private EditorGroup other(EditorGroup g) {
        return g == first ? second : first;
    }

    /** The keyboard goes to the current editor, or to the start page. */
    public void focus() {
        Editor e = current();
        if (e != null) {
            e.focus();
        } else if (start != null) {
            start.requestFocus();
        }
    }

    // ------------------------------------------------------------------ closing

    public void close(Object input) {
        for (EditorGroup g : List.of(active, other(active))) {
            TabStrip.Tab t = g.find(input);
            if (t != null) {
                close(g, t);
                return;
            }
        }
    }

    private void close(EditorGroup g, TabStrip.Tab t) {
        change(() -> {
            Editor e = EditorGroup.editor(t);
            closed.removeIf(c -> c.input().equals(t.id()));
            closed.push(new Closed(t.id(), e.place(), t.pinned()));
            while (closed.size() > REOPENED) {
                closed.removeLast();
            }
            remove(g, t);
        });
    }

    private void remove(EditorGroup g, TabStrip.Tab t) {
        g.tabs.tabs().removeIf(x -> x.id().equals(t.id()));
        Editor e = EditorGroup.editor(t);
        if (e == here) {
            here = null;
        }
        e.closed();
    }

    private void closeAll(EditorGroup g, List<TabStrip.Tab> tabs) {
        change(() -> tabs.stream().filter(t -> !t.pinned()).forEach(t -> close(g, t)));
        focus();
    }

    /** Closes tabs whose content is gone, for example because its archive was closed. They can't be reopened. */
    public void closeGone(Predicate<Object> gone) {
        change(() -> {
            closed.removeIf(c -> gone.test(c.input()));
            recent.removeIf(r -> gone.test(r.input()));
            for (EditorGroup g : List.of(first, second)) {
                List.copyOf(g.tabs.tabs()).stream().filter(t -> gone.test(t.id())).forEach(t -> remove(g, t));
            }
            history.forget(l -> gone.test(l.input()));
        });
    }

    void closeCurrent() {
        TabStrip.Tab t = active.tabs.selectedProperty().get();
        if (t != null) {
            close(active, t);
            focus();
        }
    }

    /** All but the pinned ones, as everywhere else. */
    void closeAll() {
        change(() -> {
            for (EditorGroup g : List.of(first, second)) {
                List.copyOf(g.tabs.tabs()).stream().filter(t -> !t.pinned()).forEach(t -> close(g, t));
            }
        });
        focus();
    }

    void reopenClosed() {
        Closed c = closed.poll();
        if (c != null) {
            open(c.input(), c.place(), How.KEEP);
            if (c.pinned()) {
                active.tabs.pin(c.input(), true);
            }
        }
        services.context().set(ContextKey.CLOSED_TAB, !closed.isEmpty());
    }

    // ------------------------------------------------------------------ back and forward

    void back() {
        go(history::back);
    }

    void forward() {
        go(history::forward);
    }

    private void go(Supplier<Location> step) {
        note();
        here = null; // noted already; the step makes another place the current one
        Location l = step.get();
        if (l != null) {
            stepping = true;
            open(l.input(), l.place(), How.KEEP);
            stepping = false;
        }
    }

    // ------------------------------------------------------------------ two groups

    /** Shows the current file a second time in the other group, at the same place. */
    void splitRight() {
        Editor e = current();
        if (e != null) {
            open(e.input(), e.place(), How.BESIDE);
        }
    }

    void moveToOtherGroup(EditorGroup from, TabStrip.Tab t) {
        change(() -> {
            EditorGroup to = other(from);
            if (to.find(t.id()) != null) {
                remove(from, t);
            } else {
                from.tabs.tabs().removeIf(x -> x.id().equals(t.id()));
                to.tabs.tabs().add(t);
                to.tabs.pin(t.id(), t.pinned());
            }
            to.tabs.select(t.id());
            active = to;
        });
        focus();
    }

    private void dropped(EditorGroup on, boolean right) {
        change(() -> (right ? other(on) : on).tabs.takeDragged());
        focus();
    }

    // ------------------------------------------------------------------ remembering

    /** Puts the open files into the session. */
    void remember(Session s) {
        List<Session.Tab> list = new ArrayList<>();
        for (EditorGroup g : List.of(first, second)) {
            TabStrip.Tab front = g.tabs.selectedProperty().get();
            for (TabStrip.Tab t : g.tabs.tabs()) {
                String key = providers.stream().map(p -> p.accept(t.id()) == null ? null : p.key(t.id())).filter(Objects::nonNull).findFirst().orElse(null);
                if (key == null) {
                    continue;
                }
                Session.Tab x = new Session.Tab();
                x.key = key;
                x.pinned = t.pinned();
                x.preview = t.preview();
                x.beside = g == second;
                x.selected = front != null && front.id().equals(t.id());
                if (EditorGroup.editor(t).place() instanceof Place.Left l) {
                    x.view = l.view();
                    x.line = l.line();
                    x.column = l.column();
                    x.top = l.top();
                    x.within = l.within();
                }
                list.add(x);
            }
        }
        s.setTabs(list, share);
    }

    /** Finds the files of a session again; in the background, because they can be in archives inside archives. */
    Map<Session.Tab, Object> find(List<Session.Tab> tabs) throws java.io.IOException {
        Map<Session.Tab, Object> found = new LinkedHashMap<>();
        for (Session.Tab t : tabs) {
            for (EditorProvider p : providers) {
                Object input = p.find(t.key);
                if (input != null) {
                    found.put(t, input);
                    break;
                }
            }
        }
        return found;
    }

    /** Opens the files of a session as they were, beside those that are open already. */
    void restore(Map<Session.Tab, Object> tabs) {
        if (tabs.isEmpty()) {
            return;
        }
        change(() -> {
            boolean wasEmpty = first.isEmpty();
            tabs.forEach((t, input) -> {
                if (editors().stream().anyMatch(e -> e.input().equals(input)) && !t.beside) {
                    return;
                }
                active = t.beside && !first.isEmpty() ? second : first;
                if (active.find(input) == null) {
                    Editor e = providers.stream().filter(x -> x.accept(input) != null).findFirst().orElseThrow().open(input);
                    active.tabs.tabs().add(new TabStrip.Tab(input, e.glyph(), e.name(), null, e.tip(), t.pinned, t.preview, true, e));
                    if (t.view != null) {
                        e.show(new Place.Left(t.view, t.line, t.column, t.top, t.within));
                    }
                }
            });
            if (wasEmpty) {
                tabs.forEach((t, input) -> {
                    if (t.selected) {
                        (t.beside && !second.isEmpty() ? second : first).tabs.select(input);
                    }
                });
            }
            active = first;
        });
        focus();
    }

    // ------------------------------------------------------------------ menus

    private List<MenuItem> menuOf(EditorGroup g, TabStrip.Tab t) {
        List<TabStrip.Tab> all = List.copyOf(g.tabs.tabs());
        List<TabStrip.Tab> right = all.subList(all.indexOf(t) + 1, all.size());
        List<MenuItem> items = new ArrayList<>();
        items.add(Menus.item("close", "Close", menus.key("closeTab"), () -> {
            close(g, t);
            focus();
        }));
        items.add(closing("Close Others", g, all.stream().filter(x -> !x.id().equals(t.id())).toList(), "This is the only tab"));
        items.add(closing("Close Tabs to the Right", g, right, "There is no tab to the right"));
        items.add(menus.item("closeAll"));
        items.add(menus.item("reopenClosedTab"));
        items.add(Menus.line());
        items.add(Menus.item("pin", t.pinned() ? "Unpin Tab" : "Pin Tab", null, () -> g.tabs.pin(t.id(), !t.pinned())));
        if (t.preview()) {
            items.add(Menus.item(null, "Keep Open", "Double-click", () -> g.tabs.update(t.kept())));
        }
        items.add(Menus.line());
        items.add(Menus.item("split", "Split Right", g == active && t.id().equals(current().input()) ? menus.key("splitRight") : null, () -> {
            g.tabs.select(t.id());
            active = g;
            splitRight();
        }));
        MenuItem move = Menus.item(null, isSplit() ? "Move to Other Group" : "Move to New Group", null, () -> moveToOtherGroup(g, t));
        items.add(Menus.unavailable(move, isSplit() || all.size() > 1 ? null : "This is the only tab"));
        items.add(Menus.check("Show Tabs in Several Rows", first.tabs.wrapProperty().get(), on -> services.preferences().change(s -> s.wrapTabs = on)));
        List<MenuItem> extras = menuExtras.apply(t.id());
        if (!extras.isEmpty()) {
            items.add(Menus.line());
            items.addAll(extras);
        }
        return items;
    }

    private MenuItem closing(String text, EditorGroup g, List<TabStrip.Tab> tabs, String none) {
        String reason = tabs.isEmpty() ? none : tabs.stream().allMatch(TabStrip.Tab::pinned) ? "The other tabs are pinned" : null;
        return Menus.unavailable(Menus.item(null, text, null, () -> closeAll(g, tabs)), reason);
    }
}

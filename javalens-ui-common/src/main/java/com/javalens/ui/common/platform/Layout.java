package com.javalens.ui.common.platform;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Which view is in which dock, which are open, and how much room they have. The window follows
 * this; nothing about the layout is kept in the window itself. UI thread only.
 */
public final class Layout {
    /**
     * A panel that a feature adds.
     *
     * @param id          also the id of the command that shows it
     * @param home        the dock it starts in
     * @param openAtStart open the first time JavaLens starts
     */
    public record View(String id, String title, String icon, Dock home, boolean openAtStart) {
    }

    /** What is saved. Plain values, so it can be stored as JSON. */
    public static final class State {
        public Map<String, String> docks = new LinkedHashMap<>();
        public List<String> open = new ArrayList<>();
        public Map<String, Integer> sizes = new LinkedHashMap<>();
        /** Share of a side that the view above takes when two or more are open, in percent. */
        public Map<String, Integer> shares = new LinkedHashMap<>();
    }

    private final Map<String, View> views = new LinkedHashMap<>();
    private final Map<String, Dock> docks = new LinkedHashMap<>();
    /** Open views in the order they were opened; the last one of a tabbed dock is the one that shows. */
    private final List<String> open = new ArrayList<>();
    private final Map<Dock, Integer> sizes = new EnumMap<>(Dock.class);
    private final Map<String, Integer> shares = new LinkedHashMap<>();
    private final Map<Dock, String> lastTab = new EnumMap<>(Dock.class);
    /** What was open in a dock when the whole dock was closed. */
    private final Map<Dock, List<String>> closed = new EnumMap<>(Dock.class);
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final State saved;

    /** @param saved the layout of last time, or null */
    public Layout(State saved) {
        this.saved = saved;
        if (saved != null) {
            for (Dock d : Dock.values()) {
                Integer s = saved.sizes == null ? null : saved.sizes.get(d.name());
                if (s != null && s >= d.least()) {
                    sizes.put(d, s);
                }
            }
            if (saved.shares != null) {
                shares.putAll(saved.shares);
            }
        }
    }

    // ------------------------------------------------------------------ views

    public void add(View v) {
        if (views.putIfAbsent(v.id(), v) != null) {
            throw new IllegalStateException("Two views are called " + v.id());
        }
        String dock = saved == null || saved.docks == null ? null : saved.docks.get(v.id());
        docks.put(v.id(), dock == null ? v.home() : dockNamed(dock, v.home()));
        // A view that is new since the last time starts as its feature wants it.
        boolean known = dock != null;
        if (known ? saved.open != null && saved.open.contains(v.id()) : v.openAtStart()) {
            openQuietly(v.id());
        }
        changed();
    }

    private static Dock dockNamed(String name, Dock otherwise) {
        for (Dock d : Dock.values()) {
            if (d.name().equals(name)) {
                return d;
            }
        }
        return otherwise;
    }

    public View view(String id) {
        View v = views.get(id);
        if (v == null) {
            throw new IllegalArgumentException("No view is called " + id);
        }
        return v;
    }

    public Dock dockOf(String id) {
        return docks.get(view(id).id());
    }

    /** All views of a dock, open or not, in the order the features added them. */
    public List<View> in(Dock d) {
        return views.values().stream().filter(v -> docks.get(v.id()) == d).toList();
    }

    /** The views to show in a dock now. */
    public List<View> openIn(Dock d) {
        return in(d).stream().filter(v -> open.contains(v.id())).toList();
    }

    public boolean isOpen(String id) {
        return open.contains(id);
    }

    public void open(String id) {
        view(id);
        if (!open.contains(id)) {
            openQuietly(id);
            changed();
        }
    }

    private void openQuietly(String id) {
        Dock d = docks.get(id);
        if (d.isTabbed()) {
            open.removeIf(o -> docks.get(o) == d);
            lastTab.put(d, id);
        }
        open.add(id);
    }

    public void hide(String id) {
        if (open.remove(id)) {
            changed();
        }
    }

    /** Closes all views of a dock, or opens those again that were closed this way. */
    public void toggle(Dock d) {
        List<String> now = openIn(d).stream().map(View::id).toList();
        if (now.isEmpty()) {
            List<String> then = closed.getOrDefault(d, List.of()).stream().filter(id -> docks.get(id) == d).toList();
            if (then.isEmpty()) {
                String one = lastOf(d);
                then = one == null ? List.of() : List.of(one);
            }
            then.forEach(this::openQuietly);
        } else {
            closed.put(d, now);
            open.removeAll(now);
        }
        changed();
    }

    /** The view a tabbed dock last showed, for opening the dock again; null when it has none. */
    public String lastOf(Dock d) {
        String id = lastTab.get(d);
        if (id != null && docks.get(id) == d) {
            return id;
        }
        List<View> all = in(d);
        return all.isEmpty() ? null : all.get(0).id();
    }

    /** Puts a view into another dock and shows it there. */
    public void move(String id, Dock to) {
        if (dockOf(id) == to) {
            return;
        }
        open.remove(id);
        docks.put(id, to);
        openQuietly(id);
        changed();
    }

    /** Every view back where its feature wants it, with the normal sizes. */
    public void reset() {
        open.clear();
        sizes.clear();
        shares.clear();
        for (View v : views.values()) {
            docks.put(v.id(), v.home());
            if (v.openAtStart()) {
                openQuietly(v.id());
            }
        }
        changed();
    }

    /** Closes every view. {@link #reopen} brings them back. */
    public void hideAll() {
        if (!open.isEmpty()) {
            open.clear();
            changed();
        }
    }

    /** Opens the views that were open at that time and closes all others. Where they are and how large stays. */
    public void reopen(State then) {
        open.clear();
        then.open.stream().filter(views::containsKey).forEach(this::openQuietly);
        changed();
    }

    // ------------------------------------------------------------------ sizes

    public int size(Dock d) {
        return sizes.getOrDefault(d, d.normal());
    }

    /** Doesn't tell the listeners: the window is what changed it. */
    public void setSize(Dock d, int pixels) {
        sizes.put(d, pixels);
    }

    /** Percent of the height a view takes from what is left for it and the views below it. */
    public int share(String id) {
        return Math.max(10, Math.min(90, shares.getOrDefault(id, 50)));
    }

    public void setShare(String id, int percent) {
        shares.put(id, percent);
    }

    // ------------------------------------------------------------------ saving

    public State state() {
        State s = new State();
        docks.forEach((id, d) -> s.docks.put(id, d.name()));
        s.open.addAll(open);
        sizes.forEach((d, n) -> s.sizes.put(d.name(), n));
        s.shares.putAll(shares);
        return s;
    }

    public void onChange(Runnable r) {
        listeners.add(r);
    }

    private void changed() {
        listeners.forEach(Runnable::run);
    }
}

package com.javalens.ui.editor;

import com.formdev.flatlaf.FlatClientProperties;
import com.javalens.api.vfs.Entry;
import com.javalens.ui.icons.Icons;
import com.javalens.ui.theme.Theme;

import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.KeyboardFocusManager;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * The editor tabs (or the welcome screen when nothing is open), in one tab group or two side by
 * side (Split Right). Tabs can be pinned (kept left, never closed by Close Others / Close All),
 * closed with a middle click, and reopened with Reopen Closed Tab. The group last focused or
 * clicked is the active one; {@link #current()} is its selected tab.
 */
public final class EditorArea extends JPanel {

    /** Tab-menu actions that need the application. */
    public interface TabActions {
        void copyPath(EditorTab t);

        void selectInProject(EditorTab t);

        /** Opens the same file in the other tab group. */
        void splitRight(EditorTab t);
    }

    /** A closed tab, kept so it can be reopened (no editor or text is kept). */
    public record ClosedTab(Entry entry, int line, boolean pinned) {
    }

    private static final int MAX_CLOSED = 20;
    private final CardLayout cards = new CardLayout();
    private final JPanel body = new JPanel(new BorderLayout());
    private final List<Group> groups = new ArrayList<>();
    private boolean wrapTabs;
    private final Deque<ClosedTab> closed = new ArrayDeque<>();
    private Group active;
    private JSplitPane split;
    private TabActions actions;
    private Consumer<EditorTab> selectionListener = t -> {
    };

    /** One scrolling row of tabs (default), or wrap them onto several rows like JD-GUI. */
    public void setWrapTabs(boolean wrap) {
        wrapTabs = wrap;
        groups.forEach(g -> g.tabs.setTabLayoutPolicy(wrap ? JTabbedPane.WRAP_TAB_LAYOUT : JTabbedPane.SCROLL_TAB_LAYOUT));
    }

    public EditorArea(JComponent welcome) {
        setLayout(cards);
        add(welcome, "welcome");
        add(body, "tabs");
        active = newGroup();
        groups.add(active);
        body.add(active.tabs, BorderLayout.CENTER);
        cards.show(this, "welcome");
        Theme.onChange(() -> groups.forEach(Group::restyle));
        // The group holding the focus is the active one.
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addPropertyChangeListener("permanentFocusOwner", e -> {
            if (e.getNewValue() instanceof Component c) {
                for (Group g : groups) {
                    if (SwingUtilities.isDescendingFrom(c, g.tabs)) {
                        activate(g);
                    }
                }
            }
        });
    }

    public void onSelection(Consumer<EditorTab> l) {
        this.selectionListener = l;
    }

    public void setTabActions(TabActions a) {
        this.actions = a;
    }

    // ------------------------------------------------------------------ queries

    /** The open tab for {@code e}, preferring the active group. */
    public Optional<EditorTab> find(Entry e) {
        String k = EditorTab.key(e);
        Optional<EditorTab> mine = active.find(k);
        if (mine.isPresent()) {
            return mine;
        }
        for (Group g : groups) {
            Optional<EditorTab> t = g.find(k);
            if (t.isPresent()) {
                return t;
            }
        }
        return Optional.empty();
    }

    /** The open tab for {@code e} in the other (inactive) group, if split. */
    public Optional<EditorTab> findInOtherGroup(Entry e) {
        Group other = other();
        return other == null ? Optional.empty() : other.find(EditorTab.key(e));
    }

    public EditorTab current() {
        return active.current();
    }

    public List<EditorTab> tabs() {
        List<EditorTab> all = new ArrayList<>();
        groups.forEach(g -> all.addAll(g.open));
        return all;
    }

    public boolean isSplit() {
        return groups.size() > 1;
    }

    public boolean isPinned(EditorTab t) {
        Group g = groupOf(t);
        return g != null && g.pinned.contains(t);
    }

    // ------------------------------------------------------------------ opening and selecting

    /** Adds a tab to the active group and selects it. */
    public void add(EditorTab t) {
        active.add(t);
        cards.show(this, "tabs");
        select(t);
    }

    /** Adds a tab to the other group (creating the split) and makes that group active. */
    public void addToOtherGroup(EditorTab t) {
        Group target = other();
        if (target == null) {
            target = newGroup();
            groups.add(target);
            layoutGroups();
        }
        target.add(t);
        cards.show(this, "tabs");
        activate(target);
        select(t);
    }

    public void select(EditorTab t) {
        Group g = groupOf(t);
        if (g != null) {
            int i = g.open.indexOf(t);
            if (i >= 0) {
                g.tabs.setSelectedIndex(i);
            }
            activate(g);
        }
    }

    // ------------------------------------------------------------------ closing

    public void close(EditorTab t) {
        close(t, true);
    }

    private void close(EditorTab t, boolean remember) {
        Group g = groupOf(t);
        if (g == null) {
            return;
        }
        if (remember) {
            closed.push(new ClosedTab(t.entry(), t.caretLine(), g.pinned.contains(t)));
            while (closed.size() > MAX_CLOSED) {
                closed.removeLast();
            }
        }
        g.remove(t);
        t.dispose();
        afterRemoval(g);
    }

    public void closeAll() {
        for (Group g : List.copyOf(groups)) {
            for (EditorTab t : List.copyOf(g.open)) {
                if (!g.pinned.contains(t)) {
                    close(t);
                }
            }
        }
    }

    /** Closes the other unpinned tabs of {@code keep}'s group. */
    public void closeOthers(EditorTab keep) {
        Group g = groupOf(keep);
        if (g != null) {
            for (EditorTab t : List.copyOf(g.open)) {
                if (t != keep && !g.pinned.contains(t)) {
                    close(t);
                }
            }
        }
    }

    /** Closes the unpinned tabs right of {@code from} in its group. */
    public void closeToTheRight(EditorTab from) {
        Group g = groupOf(from);
        if (g != null) {
            List<EditorTab> right = g.open.subList(g.open.indexOf(from) + 1, g.open.size());
            for (EditorTab t : List.copyOf(right)) {
                if (!g.pinned.contains(t)) {
                    close(t);
                }
            }
        }
    }

    /** The most recently closed tab whose archive is still open, or null. */
    public ClosedTab popClosed(Predicate<Entry> stillOpen) {
        while (!closed.isEmpty()) {
            ClosedTab c = closed.pop();
            if (stillOpen.test(c.entry())) {
                return c;
            }
        }
        return null;
    }

    private void afterRemoval(Group g) {
        if (g.open.isEmpty() && groups.size() > 1) {
            groups.remove(g);
            if (active == g) {
                active = groups.get(0);
            }
            layoutGroups();
        }
        if (tabs().isEmpty()) {
            cards.show(this, "welcome");
            selectionListener.accept(null);
        } else {
            selectionListener.accept(current());
        }
    }

    // ------------------------------------------------------------------ pinning and moving

    public void setPinned(EditorTab t, boolean pin) {
        Group g = groupOf(t);
        if (g == null || g.pinned.contains(t) == pin) {
            return;
        }
        boolean selected = g.current() == t;
        g.remove(t);
        if (pin) {
            g.pinned.add(t);
        }
        g.insert(t, g.pinnedCount()); // after the other pinned tabs (pinned) or first unpinned (unpinned)
        if (selected) {
            g.tabs.setSelectedIndex(g.open.indexOf(t));
        }
    }

    /** Moves a tab to the other group (creating the split); the editor itself is kept. */
    public void moveToOtherGroup(EditorTab t) {
        Group from = groupOf(t);
        if (from == null) {
            return;
        }
        boolean pin = from.pinned.contains(t);
        Group to = other(from);
        from.remove(t);
        if (to == null) {
            to = newGroup();
            groups.add(to);
        }
        if (pin) {
            to.pinned.add(t);
        }
        to.add(t);
        afterRemoval(from);
        layoutGroups();
        activate(to);
        select(t);
    }

    /** Refreshes tab icons (kinds become known once indexing finishes). */
    public void refreshIcons() {
        groups.forEach(Group::refreshIcons);
    }

    // ------------------------------------------------------------------ groups

    private Group groupOf(EditorTab t) {
        for (Group g : groups) {
            if (g.open.contains(t)) {
                return g;
            }
        }
        return null;
    }

    private Group other() {
        return other(active);
    }

    private Group other(Group g) {
        for (Group x : groups) {
            if (x != g) {
                return x;
            }
        }
        return null;
    }

    private void activate(Group g) {
        if (active != g) {
            active = g;
            groups.forEach(Group::restyle);
            selectionListener.accept(current());
        }
    }

    private void layoutGroups() {
        body.removeAll();
        split = null;
        if (groups.size() == 1) {
            body.add(groups.get(0).tabs, BorderLayout.CENTER);
        } else {
            split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, true, groups.get(0).tabs, groups.get(1).tabs);
            split.setBorder(null);
            split.setResizeWeight(0.5);
            split.setDividerSize(3);
            body.add(split, BorderLayout.CENTER);
            SwingUtilities.invokeLater(() -> split.setDividerLocation(0.5));
        }
        groups.forEach(Group::restyle);
        body.revalidate();
        body.repaint();
    }

    private Group newGroup() {
        return new Group();
    }

    /** One tab strip with its open editors. */
    private final class Group {
        final JTabbedPane tabs = new JTabbedPane();
        final List<EditorTab> open = new ArrayList<>();
        final Set<EditorTab> pinned = new HashSet<>();

        Group() {
            tabs.putClientProperty(FlatClientProperties.TABBED_PANE_TAB_CLOSABLE, true);
            tabs.putClientProperty(FlatClientProperties.TABBED_PANE_TAB_CLOSE_TOOLTIPTEXT, "Close (Ctrl+F4) · middle-click");
            tabs.putClientProperty(FlatClientProperties.TABBED_PANE_TAB_CLOSE_CALLBACK,
                    (BiConsumer<JTabbedPane, Integer>) (tp, i) -> close(open.get(i)));
            tabs.putClientProperty(FlatClientProperties.TABBED_PANE_TAB_TYPE, FlatClientProperties.TABBED_PANE_TAB_TYPE_UNDERLINED);
            tabs.putClientProperty(FlatClientProperties.TABBED_PANE_SCROLL_BUTTONS_POLICY, FlatClientProperties.TABBED_PANE_POLICY_AS_NEEDED);
            tabs.putClientProperty(FlatClientProperties.TABBED_PANE_SHOW_CONTENT_SEPARATOR, true);
            tabs.putClientProperty(FlatClientProperties.TABBED_PANE_TAB_INSETS, new java.awt.Insets(0, 12, 0, 8));
            tabs.setTabLayoutPolicy(wrapTabs ? JTabbedPane.WRAP_TAB_LAYOUT : JTabbedPane.SCROLL_TAB_LAYOUT);
            tabs.setFont(Theme.uiFont(Font.PLAIN, Theme.FONT_BODY));
            tabs.addChangeListener(e -> {
                if (active == this) {
                    selectionListener.accept(current());
                }
            });
            MouseAdapter ma = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    activate(Group.this);
                    menu(e);
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (SwingUtilities.isMiddleMouseButton(e)) {
                        int i = tabs.indexAtLocation(e.getX(), e.getY());
                        if (i >= 0 && !pinned.contains(open.get(i))) {
                            close(open.get(i));
                        }
                        return;
                    }
                    menu(e);
                }
            };
            tabs.addMouseListener(ma);
        }

        Optional<EditorTab> find(String key) {
            return open.stream().filter(t -> EditorTab.key(t.entry()).equals(key)).findFirst();
        }

        EditorTab current() {
            int i = tabs.getSelectedIndex();
            return i >= 0 && i < open.size() ? open.get(i) : null;
        }

        int pinnedCount() {
            return (int) open.stream().filter(pinned::contains).count();
        }

        void add(EditorTab t) {
            insert(t, open.size());
        }

        void insert(EditorTab t, int index) {
            int i = Math.max(0, Math.min(index, open.size()));
            open.add(i, t);
            tabs.insertTab(t.title(), icon(t), t.component(), t.breadcrumb(), i);
            // Pinned tabs have no close button.
            t.component().putClientProperty(FlatClientProperties.TABBED_PANE_TAB_CLOSABLE, pinned.contains(t) ? false : null);
        }

        void remove(EditorTab t) {
            int i = open.indexOf(t);
            if (i >= 0) {
                open.remove(i);
                tabs.removeTabAt(i);
                pinned.remove(t);
            }
        }

        Icon icon(EditorTab t) {
            return pinned.contains(t) ? new PinnedIcon(t.icon()) : t.icon();
        }

        void refreshIcons() {
            for (int i = 0; i < open.size(); i++) {
                tabs.setIconAt(i, icon(open.get(i)));
            }
        }

        void restyle() {
            tabs.setFont(Theme.uiFont(Font.PLAIN, Theme.FONT_BODY));
            // In a split, only the active group shows the accent underline.
            boolean dim = groups.size() > 1 && active != this;
            tabs.putClientProperty(FlatClientProperties.STYLE, dim ? "underlineColor: $TabbedPane.inactiveUnderlineColor" : null);
        }

        private void menu(MouseEvent e) {
            if (!e.isPopupTrigger()) {
                return;
            }
            int i = tabs.indexAtLocation(e.getX(), e.getY());
            if (i < 0) {
                return;
            }
            EditorTab t = open.get(i);
            JPopupMenu m = new JPopupMenu();
            m.add(item("Close", "close", () -> close(t)));
            m.add(item("Close Others", null, () -> closeOthers(t)));
            m.add(item("Close Tabs to the Right", null, () -> closeToTheRight(t)));
            m.add(item("Close All", null, EditorArea.this::closeAll));
            m.addSeparator();
            boolean pin = pinned.contains(t);
            m.add(item(pin ? "Unpin Tab" : "Pin Tab", "pin", () -> setPinned(t, !pin)));
            m.addSeparator();
            if (actions != null) {
                m.add(item("Copy Path", "copy", () -> actions.copyPath(t)));
                m.add(item("Select in Project", "project", () -> actions.selectInProject(t)));
                m.addSeparator();
                m.add(item("Split Right", "split", () -> actions.splitRight(t)));
            }
            m.add(item(groups.size() > 1 ? "Move to Other Group" : "Move to New Group", "split", () -> moveToOtherGroup(t)));
            m.show(tabs, e.getX(), e.getY());
        }

        private JMenuItem item(String text, String icon, Runnable r) {
            JMenuItem it = new JMenuItem(text, icon == null ? null : Icons.get(icon));
            it.addActionListener(e -> r.run());
            return it;
        }
    }

    /** A tab icon with a small pin drawn after it. */
    private record PinnedIcon(Icon base) implements Icon {
        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            base.paintIcon(c, g, x, y);
            Icons.get("pin", 12, Icons.Tone.ACTIVE).paintIcon(c, g, x + base.getIconWidth() + 3, y + (base.getIconHeight() - 12) / 2);
        }

        @Override
        public int getIconWidth() {
            return base.getIconWidth() + 15;
        }

        @Override
        public int getIconHeight() {
            return base.getIconHeight();
        }
    }
}

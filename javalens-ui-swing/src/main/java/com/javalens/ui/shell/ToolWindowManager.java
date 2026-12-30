package com.javalens.ui.shell;

import com.javalens.ui.Ui;
import com.javalens.ui.theme.Theme;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSplitPane;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * IDE-style tool windows: icon stripes on the left and right edges, one visible window per
 * anchor (left, right, bottom), docked around the editor in resizable splits. The bottom window
 * spans the full width, as in the mockup.
 */
public final class ToolWindowManager extends JPanel {

    public enum Anchor { LEFT, RIGHT, BOTTOM }

    /** A registered tool window. */
    public static final class ToolWindow {
        final String id;
        final String title;
        final String icon;
        final Anchor anchor;
        final JComponent content;
        final JPanel panel;
        final JPanel headerLeft = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        final JPanel headerRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
        /** Fixed header actions after {@link #headerRight}, e.g. Hide. */
        final JPanel headerActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        JToggleButton button;
        KeyStroke key;

        ToolWindow(String id, String title, String icon, Anchor anchor, JComponent content) {
            this.id = id;
            this.title = title;
            this.icon = icon;
            this.anchor = anchor;
            this.content = content;
            this.panel = new JPanel(new BorderLayout());
            // 36 px header: small uppercase title, view actions, Hide; a hairline below.
            JPanel header = new JPanel(new BorderLayout());
            header.setBorder(BorderFactory.createCompoundBorder(Ui.line(false, false, true, false), Ui.pad(0, 12, 0, 4)));
            header.setPreferredSize(new Dimension(10, 36));
            JLabel t = Ui.sectionTitle(title);
            headerLeft.setOpaque(false);
            headerLeft.add(t);
            headerLeft.add(Box.createHorizontalStrut(12));
            headerRight.setOpaque(false);
            headerActions.setOpaque(false);
            JPanel east = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
            east.setOpaque(false);
            east.add(headerRight);
            east.add(headerActions);
            header.add(Ui.vcenter(headerLeft, java.awt.GridBagConstraints.WEST), BorderLayout.CENTER);
            header.add(Ui.vcenter(east, java.awt.GridBagConstraints.EAST), BorderLayout.EAST);
            panel.add(header, BorderLayout.NORTH);
            panel.add(content, BorderLayout.CENTER);
        }

        public String id() {
            return id;
        }

        /** Extra components after the title (e.g. "Usages of …"). */
        public JPanel headerLeft() {
            return headerLeft;
        }

        /** Components on the right of the header (e.g. "Packages ▾"). */
        public JPanel headerRight() {
            return headerRight;
        }
    }

    private final Map<String, ToolWindow> windows = new LinkedHashMap<>();
    private final Map<Anchor, String> active = new EnumMap<>(Anchor.class);
    private final Map<Anchor, Integer> sizes = new EnumMap<>(Anchor.class);
    private final JPanel leftTop = stripeColumn();
    private final JPanel leftBottom = stripeColumn();
    private final JPanel rightTop = stripeColumn();
    private final JPanel center = new JPanel(new BorderLayout());
    private final JComponent editor;
    private BiConsumer<Anchor, Integer> sizeListener = (a, s) -> {
    };

    public ToolWindowManager(JComponent editor) {
        super(new BorderLayout());
        this.editor = editor;
        sizes.put(Anchor.LEFT, 400);
        sizes.put(Anchor.RIGHT, 340);
        sizes.put(Anchor.BOTTOM, 300);

        JPanel left = new JPanel(new BorderLayout());
        left.setBorder(Ui.line(false, false, false, true));
        left.add(leftTop, BorderLayout.NORTH);
        left.add(leftBottom, BorderLayout.SOUTH);
        JPanel right = new JPanel(new BorderLayout());
        right.setBorder(Ui.line(false, true, false, false));
        right.add(rightTop, BorderLayout.NORTH);
        Theme.onChange(() -> {
            // Hidden tool windows are detached from the frame, so the frame-wide UI update misses them.
            for (ToolWindow w : windows.values()) {
                if (w.panel.getParent() == null || !w.panel.isShowing()) {
                    javax.swing.SwingUtilities.updateComponentTreeUI(w.panel);
                }
            }
        });
        add(left, BorderLayout.WEST);
        add(right, BorderLayout.EAST);
        add(center, BorderLayout.CENTER);
        rebuild();
    }

    private static JPanel stripeColumn() {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBorder(Ui.pad(6, 4, 6, 4));
        return p;
    }

    public void setSizeListener(BiConsumer<Anchor, Integer> l) {
        this.sizeListener = l;
    }

    public void setSize(Anchor a, int size) {
        if (size > 80) {
            sizes.put(a, size);
        }
    }

    /**
     * Registers a window. {@code bottomOfLeftStripe} puts a bottom window's button at the bottom
     * of the left stripe (Find, Log), as in the mockup.
     */
    public ToolWindow register(String id, String title, String icon, Anchor anchor, JComponent content, KeyStroke key) {
        ToolWindow w = new ToolWindow(id, title, icon, anchor, content);
        w.key = key;
        JToggleButton b = Ui.stripeButton(icon, title + (key == null ? "" : " (" + keyText(key) + ")"), anchor == Anchor.RIGHT);
        b.addActionListener(e -> toggle(id));
        w.button = b;
        w.headerActions.add(Ui.toolButton("hide", "Hide", () -> hide(id)));
        windows.put(id, w);
        JPanel col = switch (anchor) {
            case LEFT -> leftTop;
            case BOTTOM -> leftBottom;
            case RIGHT -> rightTop;
        };
        col.add(b);
        col.add(Box.createVerticalStrut(4));
        return w;
    }

    static String keyText(KeyStroke k) {
        String m = java.awt.event.InputEvent.getModifiersExText(k.getModifiers());
        String key = java.awt.event.KeyEvent.getKeyText(k.getKeyCode());
        return m.isEmpty() ? key : m + "+" + key;
    }

    public ToolWindow window(String id) {
        return windows.get(id);
    }

    public boolean isVisible(String id) {
        ToolWindow w = windows.get(id);
        return w != null && id.equals(active.get(w.anchor));
    }

    public void toggle(String id) {
        ToolWindow w = windows.get(id);
        if (w == null) {
            return;
        }
        if (id.equals(active.get(w.anchor))) {
            hide(id);
        } else {
            show(id);
        }
    }

    public void show(String id) {
        ToolWindow w = windows.get(id);
        if (w == null) {
            return;
        }
        active.put(w.anchor, id);
        rebuild();
        w.content.requestFocusInWindow();
    }

    public void hide(String id) {
        ToolWindow w = windows.get(id);
        if (w != null && id.equals(active.get(w.anchor))) {
            active.remove(w.anchor);
            rebuild();
        }
    }

    public String active(Anchor a) {
        return active.get(a);
    }

    private void rebuild() {
        for (ToolWindow w : windows.values()) {
            w.button.setSelected(w.id.equals(active.get(w.anchor)));
        }
        JComponent row = editor;
        String r = active.get(Anchor.RIGHT);
        if (r != null) {
            row = new Split(JSplitPane.HORIZONTAL_SPLIT, row, windows.get(r).panel, Anchor.RIGHT, false);
        }
        String l = active.get(Anchor.LEFT);
        if (l != null) {
            row = new Split(JSplitPane.HORIZONTAL_SPLIT, windows.get(l).panel, row, Anchor.LEFT, true);
        }
        JComponent all = row;
        String b = active.get(Anchor.BOTTOM);
        if (b != null) {
            all = new Split(JSplitPane.VERTICAL_SPLIT, row, windows.get(b).panel, Anchor.BOTTOM, false);
        }
        center.removeAll();
        center.add(all, BorderLayout.CENTER);
        center.revalidate();
        center.repaint();
    }

    /** A split that keeps the tool window at its remembered size. */
    private final class Split extends JSplitPane {
        private final Anchor anchor;
        private final boolean toolFirst;
        private boolean placed;

        Split(int orientation, Component a, Component b, Anchor anchor, boolean toolFirst) {
            super(orientation, true, a, b);
            this.anchor = anchor;
            this.toolFirst = toolFirst;
            setResizeWeight(toolFirst ? 0 : 1);
            setBorder(null);
            setDividerSize(3);
            setContinuousLayout(true);
            (toolFirst ? a : b).setMinimumSize(new Dimension(120, 80));
            (toolFirst ? b : a).setMinimumSize(new Dimension(200, 100));
            addPropertyChangeListener(DIVIDER_LOCATION_PROPERTY, e -> {
                if (!placed) {
                    return;
                }
                int total = orientation == HORIZONTAL_SPLIT ? getWidth() : getHeight();
                int loc = getDividerLocation();
                int size = toolFirst ? loc : total - loc - getDividerSize();
                if (size > 80) {
                    sizes.put(anchor, size);
                    sizeListener.accept(anchor, size);
                }
            });
        }

        @Override
        public void doLayout() {
            int total = getOrientation() == HORIZONTAL_SPLIT ? getWidth() : getHeight();
            if (!placed && total > 0) {
                int s = sizes.get(anchor);
                s = Math.min(s, total * 2 / 3);
                setDividerLocation(toolFirst ? s : total - s - getDividerSize());
                placed = true;
            }
            super.doLayout();
        }
    }
}

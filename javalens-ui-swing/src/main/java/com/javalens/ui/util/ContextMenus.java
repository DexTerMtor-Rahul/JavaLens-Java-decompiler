package com.javalens.ui.util;

import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.tree.TreePath;
import java.awt.Rectangle;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.function.Supplier;

/**
 * Uniform right-click behaviour: the row under the mouse is selected first (Swing lists and
 * trees do not do that by themselves), then the component's menu opens there. Right-clicks never
 * run the left-click action.
 */
public final class ContextMenus {
    /** Client property marking components that have a context menu installed. */
    public static final String KEY = "javalens.contextMenu";
    private static JPopupMenu lastShown;

    private ContextMenus() {
    }

    /** The menu most recently shown through {@link #install} (demo script). */
    public static JPopupMenu lastShown() {
        return lastShown;
    }

    /** A menu item running {@code r}. */
    public static JMenuItem item(String text, Runnable r) {
        JMenuItem i = new JMenuItem(text);
        i.addActionListener(e -> r.run());
        return i;
    }

    /** A menu item that is disabled, with {@code whyNot} as its tooltip, when {@code enabled} is false. */
    public static JMenuItem item(String text, Runnable r, boolean enabled, String whyNot) {
        JMenuItem i = item(text, r);
        i.setEnabled(enabled);
        if (!enabled && whyNot != null) {
            i.setToolTipText(whyNot);
        }
        return i;
    }

    /**
     * Shows {@code menu.get()} on right-click (the platform popup trigger), after selecting the
     * row under the mouse in a {@link JTree}, {@link JList} or {@link JTable}. A null menu shows
     * nothing.
     */
    public static void install(JComponent c, Supplier<JPopupMenu> menu) {
        c.putClientProperty(KEY, Boolean.TRUE);
        c.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (SwingUtilities.isRightMouseButton(e)) {
                    selectUnderMouse(c, e);
                }
                maybeShow(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                maybeShow(e);
            }

            private void maybeShow(MouseEvent e) {
                if (!e.isPopupTrigger()) {
                    return;
                }
                JPopupMenu m = menu.get();
                if (m != null && m.getComponentCount() > 0) {
                    lastShown = m;
                    m.show(c, e.getX(), e.getY());
                }
            }
        });
    }

    /** Shows {@code m} at (x, y) in {@code c}, for views that build their menus themselves. */
    public static void show(JPopupMenu m, java.awt.Component c, int x, int y) {
        lastShown = m;
        m.show(c, x, y);
    }

    /** Copy, Copy Line and Select All for a read-only text component. */
    public static JPopupMenu textMenu(javax.swing.text.JTextComponent a) {
        JPopupMenu m = new JPopupMenu();
        m.add(item("Copy", a::copy, a.getSelectionStart() != a.getSelectionEnd(), "Select some text first"));
        m.add(item("Copy Line", () -> {
            try {
                javax.swing.text.Element root = a.getDocument().getDefaultRootElement();
                javax.swing.text.Element line = root.getElement(root.getElementIndex(a.getCaretPosition()));
                String text = a.getDocument().getText(line.getStartOffset(), line.getEndOffset() - line.getStartOffset());
                copy(text.strip());
            } catch (javax.swing.text.BadLocationException ignored) {
                // empty document
            }
        }));
        m.add(item("Select All", a::selectAll));
        return m;
    }

    /** Puts {@code text} on the system clipboard. */
    public static void copy(String text) {
        java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(text), null);
    }

    /** Selects the row under the mouse unless it is already part of the selection. */
    public static void selectUnderMouse(JComponent c, MouseEvent e) {
        if (c instanceof JTree t) {
            TreePath p = t.getPathForLocation(e.getX(), e.getY());
            if (p == null) {
                TreePath close = t.getClosestPathForLocation(e.getX(), e.getY());
                Rectangle r = close == null ? null : t.getPathBounds(close);
                if (r != null && e.getY() >= r.y && e.getY() < r.y + r.height) {
                    p = close;
                }
            }
            if (p != null && !t.isPathSelected(p)) {
                t.setSelectionPath(p);
            }
        } else if (c instanceof JList<?> l) {
            int i = l.locationToIndex(e.getPoint());
            if (i >= 0 && l.getCellBounds(i, i).contains(e.getPoint()) && !l.isSelectedIndex(i)) {
                l.setSelectedIndex(i);
            }
        } else if (c instanceof JTable tb) {
            int row = tb.rowAtPoint(e.getPoint());
            if (row >= 0 && !tb.isRowSelected(row)) {
                tb.setRowSelectionInterval(row, row);
            }
        }
        c.requestFocusInWindow();
    }
}

package com.javalens.ui;

import com.formdev.flatlaf.FlatClientProperties;
import com.javalens.ui.icons.Icons;
import com.javalens.ui.theme.Theme;

import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import javax.swing.border.Border;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.util.function.Supplier;

/** Small Swing helpers shared by every view. */
public final class Ui {
    private Ui() {
    }

    public static void edt(Runnable r) {
        if (SwingUtilities.isEventDispatchThread()) {
            r.run();
        } else {
            SwingUtilities.invokeLater(r);
        }
    }

    public static JButton toolButton(String icon, String tooltip, Runnable action) {
        JButton b = new JButton(Icons.get(icon));
        b.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        b.setToolTipText(tooltip);
        b.setFocusable(false);
        b.setMargin(new Insets(4, 4, 4, 4));
        if (action != null) {
            b.addActionListener(e -> action.run());
        }
        return b;
    }

    public static JToggleButton stripeButton(String icon, String tooltip) {
        return stripeButton(icon, tooltip, false);
    }

    /**
     * A tool-window stripe button: while its window is open the icon turns accent and a 2 px
     * accent bar marks the edge facing the window ({@code indicatorRight} for the right stripe).
     */
    public static JToggleButton stripeButton(String icon, String tooltip, boolean indicatorRight) {
        JToggleButton b = new JToggleButton(Icons.get(icon, Icons.STRIPE)) {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                if (isSelected()) {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setColor(Theme.p().accent());
                    g2.fillRoundRect(indicatorRight ? getWidth() - 2 : 0, 7, 2, getHeight() - 14, 2, 2);
                    g2.dispose();
                }
            }
        };
        b.setSelectedIcon(Icons.get(icon, Icons.STRIPE, Icons.Tone.ACTIVE));
        b.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        b.setToolTipText(tooltip);
        b.setFocusable(false);
        b.setPreferredSize(new Dimension(36, 36));
        b.setMaximumSize(new Dimension(36, 36));
        return b;
    }

    /**
     * A flat button that opens a menu: text (and an optional leading icon) followed by a muted
     * chevron, used for the engine, workspace and view switchers.
     */
    public static JButton dropdownButton(String text, Icon icon) {
        JButton b = new JButton(text, icon) {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                Icon chevron = Icons.get("chevron-down", 14, Icons.Tone.MUTED);
                Insets in = getInsets();
                chevron.paintIcon(this, g, getWidth() - in.right + 2, (getHeight() - chevron.getIconHeight()) / 2);
            }
        };
        b.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        b.putClientProperty(FlatClientProperties.STYLE, "margin:4,8,4,24");
        b.setFocusable(false);
        b.setIconTextGap(6);
        return b;
    }

    /** A keyboard key cap ("Ctrl", "Shift", "F3") for shortcut hints. */
    public static JComponent keycap(String key) {
        JLabel l = new JLabel(key) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(Theme.p().hover());
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 6, 6);
                g2.setColor(Theme.p().borderStrong());
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 6, 6);
                g2.dispose();
                setForeground(Theme.p().textMuted());
                super.paintComponent(g);
            }
        };
        l.setFont(Theme.uiFont(Font.PLAIN, 11));
        l.setBorder(pad(1, 6, 1, 6));
        l.setOpaque(false);
        return l;
    }

    /** Key caps for a shortcut such as {@code "Ctrl+Shift+F"}, side by side. */
    public static JComponent keycaps(String shortcut) {
        JPanel p = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 3, 0));
        p.setOpaque(false);
        for (String k : shortcut.split("\\+| ")) {
            if (!k.isBlank()) {
                p.add(keycap(k));
            }
        }
        return p;
    }

    /**
     * Asks Windows 11 to round an undecorated popup window and draw its border in the theme's
     * strong border colour. Elsewhere (older Windows, macOS, Linux) this does nothing. Call once
     * the window is displayable, e.g. before {@code setVisible(true)}.
     */
    public static void roundWindow(java.awt.Window w) {
        try {
            if (!com.formdev.flatlaf.ui.FlatNativeWindowsLibrary.isLoaded()
                    || !com.formdev.flatlaf.ui.FlatNativeWindowsLibrary.isDwmRoundedCornersSupported()) {
                return;
            }
            w.addNotify();
            long hwnd = com.formdev.flatlaf.ui.FlatNativeWindowsLibrary.getHWND(w);
            if (hwnd != 0) {
                com.formdev.flatlaf.ui.FlatNativeWindowsLibrary.dwmSetWindowCornerPreference(hwnd,
                        com.formdev.flatlaf.ui.FlatNativeWindowsLibrary.DWMWCP_ROUND);
                com.formdev.flatlaf.ui.FlatNativeWindowsLibrary.dwmSetWindowAttributeCOLORREF(hwnd,
                        com.formdev.flatlaf.ui.FlatNativeWindowsLibrary.DWMWA_BORDER_COLOR, Theme.p().borderStrong());
            }
        } catch (Throwable ignored) {
            // native helper unavailable: keep the plain window
        }
    }

    /** A 1 px outline in the theme's strong border colour, for floating windows. */
    public static Border outline() {
        return new Border() {
            @Override
            public void paintBorder(Component c, Graphics g, int x, int y, int w, int h) {
                g.setColor(Theme.p().borderStrong());
                g.drawRect(x, y, w - 1, h - 1);
            }

            @Override
            public Insets getBorderInsets(Component c) {
                return new Insets(1, 1, 1, 1);
            }

            @Override
            public boolean isBorderOpaque() {
                return true;
            }
        };
    }

    /** A hint "Enter open": key caps followed by a muted description. */
    public static JComponent keyHint(String keys, String what) {
        JPanel p = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 4, 0));
        p.setOpaque(false);
        p.add(keycaps(keys));
        JLabel l = muted(what);
        l.setFont(Theme.uiFont(Font.PLAIN, 12));
        p.add(l);
        return p;
    }

    // ------------------------------------------------------------------ list rows

    private static final String HOVER = "JavaLens.hoverIndex";
    /** Client property: the list's selection looks active even without focus (popups driven by a text field). */
    public static final String ALWAYS_ACTIVE = "JavaLens.alwaysActive";

    /** Tracks the row under the mouse so renderers can paint a hover fill. */
    public static void installHover(javax.swing.JList<?> list) {
        java.awt.event.MouseAdapter ma = new java.awt.event.MouseAdapter() {
            @Override
            public void mouseMoved(java.awt.event.MouseEvent e) {
                int i = list.locationToIndex(e.getPoint());
                java.awt.Rectangle r = i < 0 ? null : list.getCellBounds(i, i);
                set(r != null && r.contains(e.getPoint()) ? i : -1);
            }

            @Override
            public void mouseExited(java.awt.event.MouseEvent e) {
                set(-1);
            }

            private void set(int i) {
                Object old = list.getClientProperty(HOVER);
                if (!Integer.valueOf(i).equals(old)) {
                    list.putClientProperty(HOVER, i);
                    list.repaint();
                }
            }
        };
        list.addMouseMotionListener(ma);
        list.addMouseListener(ma);
    }

    /**
     * Fill for a list row: selection (inactive selection when the list is not focused), hover, or
     * null for none.
     */
    public static Color rowFill(javax.swing.JList<?> list, int index, boolean selected) {
        if (selected) {
            boolean active = list.isFocusOwner() || Boolean.TRUE.equals(list.getClientProperty(ALWAYS_ACTIVE));
            return active ? Theme.p().selection() : Theme.p().selectionInactive();
        }
        return Integer.valueOf(index).equals(list.getClientProperty(HOVER)) ? Theme.p().hover() : null;
    }

    /** Secondary text colour for a row with {@code fill} (stays readable on the selection). */
    public static Color rowMuted(Color fill) {
        return fill != null && fill.equals(Theme.p().selection()) ? Theme.p().textMutedOnSelection() : Theme.p().textMuted();
    }

    /** A list-cell label that paints its fill as a rounded shape inset from the row edges. */
    public static class RowLabel extends JLabel {
        protected Color fill;

        public RowLabel() {
            setOpaque(false);
        }

        public void setFill(Color fill) {
            this.fill = fill;
        }

        @Override
        protected void paintComponent(Graphics g) {
            if (fill != null) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(fill);
                g2.fillRoundRect(4, 1, getWidth() - 8, getHeight() - 2, Theme.RADIUS_ROW * 2, Theme.RADIUS_ROW * 2);
                g2.dispose();
            }
            super.paintComponent(g);
        }
    }

    /** Small uppercase section title (tool-window headers, list sections). */
    public static JLabel sectionTitle(String text) {
        java.util.Map<java.awt.font.TextAttribute, Object> tracking = java.util.Map.of(java.awt.font.TextAttribute.TRACKING, 0.06f);
        return label(text.toUpperCase(java.util.Locale.ROOT), Theme.uiSemibold(11).deriveFont(tracking),
                () -> Theme.p().textMuted());
    }

    /** Wraps {@code c} so it is vertically centred; {@code anchor} is a GridBagConstraints anchor. */
    public static JComponent vcenter(JComponent c, int anchor) {
        JPanel p = new JPanel(new java.awt.GridBagLayout());
        p.setOpaque(false);
        java.awt.GridBagConstraints gc = new java.awt.GridBagConstraints();
        gc.anchor = anchor;
        gc.weightx = 1;
        p.add(c, gc);
        return p;
    }

    public static JButton textButton(String text, Icon icon, Runnable action) {
        JButton b = new JButton(text, icon);
        b.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        b.setFocusable(false);
        b.setHorizontalTextPosition(AbstractButton.LEADING);
        if (action != null) {
            b.addActionListener(e -> action.run());
        }
        return b;
    }

    public static JLabel label(String text, Font font, Supplier<Color> color) {
        JLabel l = new JLabel(text) {
            @Override
            public void updateUI() {
                super.updateUI();
                if (color != null) {
                    setForeground(color.get());
                }
            }
        };
        if (font != null) {
            l.setFont(font);
        }
        if (color != null) {
            l.setForeground(color.get());
        }
        return l;
    }

    public static JLabel muted(String text) {
        return label(text, Theme.uiFont(Font.PLAIN, 13), () -> Theme.p().textMuted());
    }

    public static Border pad(int t, int l, int b, int r) {
        return BorderFactory.createEmptyBorder(t, l, b, r);
    }

    public static Border bottomLine() {
        return new Border() {
            @Override
            public void paintBorder(Component c, Graphics g, int x, int y, int w, int h) {
                g.setColor(Theme.p().border());
                g.fillRect(x, y + h - 1, w, 1);
            }

            @Override
            public Insets getBorderInsets(Component c) {
                return new Insets(0, 0, 1, 0);
            }

            @Override
            public boolean isBorderOpaque() {
                return true;
            }
        };
    }

    /** Hairline borders in the theme's border colour on the chosen sides (re-read on every paint). */
    public static Border line(boolean top, boolean left, boolean bottom, boolean right) {
        return new Border() {
            @Override
            public void paintBorder(Component c, Graphics g, int x, int y, int w, int h) {
                g.setColor(Theme.p().border());
                if (top) {
                    g.fillRect(x, y, w, 1);
                }
                if (bottom) {
                    g.fillRect(x, y + h - 1, w, 1);
                }
                if (left) {
                    g.fillRect(x, y, 1, h);
                }
                if (right) {
                    g.fillRect(x + w - 1, y, 1, h);
                }
            }

            @Override
            public Insets getBorderInsets(Component c) {
                return new Insets(top ? 1 : 0, left ? 1 : 0, bottom ? 1 : 0, right ? 1 : 0);
            }

            @Override
            public boolean isBorderOpaque() {
                return true;
            }
        };
    }

    public static Border topLine() {
        return new Border() {
            @Override
            public void paintBorder(Component c, Graphics g, int x, int y, int w, int h) {
                g.setColor(Theme.p().border());
                g.fillRect(x, y, w, 1);
            }

            @Override
            public Insets getBorderInsets(Component c) {
                return new Insets(1, 0, 0, 0);
            }

            @Override
            public boolean isBorderOpaque() {
                return true;
            }
        };
    }

    /** A rounded "pill" label: chips in search, engine badges in compare. */
    public static JComponent pill(String text, Supplier<Color> fg, Supplier<Color> bg) {
        JLabel l = new JLabel(text) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(bg.get());
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), getHeight(), getHeight());
                g2.dispose();
                setForeground(fg.get());
                super.paintComponent(g);
            }
        };
        l.setFont(Theme.uiFont(Font.PLAIN, 12));
        l.setBorder(pad(3, 10, 3, 10));
        l.setOpaque(false);
        return l;
    }

    public static String html(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    public static String hex(Color c) {
        return String.format("#%02x%02x%02x", c.getRed(), c.getGreen(), c.getBlue());
    }

    public static String formatCount(long n) {
        if (n >= 1_000_000) {
            return String.format("%.1fM", n / 1e6);
        }
        if (n >= 10_000) {
            return String.format("%,d", n);
        }
        return String.valueOf(n);
    }
}

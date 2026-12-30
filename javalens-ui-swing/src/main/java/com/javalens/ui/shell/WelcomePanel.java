package com.javalens.ui.shell;

import com.javalens.ui.Ui;
import com.javalens.ui.icons.Icons;
import com.javalens.ui.theme.Theme;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Start page shown when no archive is open: title, start actions as cards, a drop zone, recent
 * files as hoverable rows and the key shortcut to remember.
 */
public final class WelcomePanel extends JPanel {
    private static final int WIDTH = 580;
    private final JPanel recent = new JPanel();
    private final Consumer<Path> openRecent;
    private Consumer<Path> removeRecent = p -> {
    };

    /** Called by "Remove from Recent" in a recent file's right-click menu. */
    public void onRemoveRecent(Consumer<Path> c) {
        removeRecent = c;
    }

    public WelcomePanel(Runnable open, Runnable openJdk, Consumer<Path> openRecent) {
        super(new GridBagLayout());
        this.openRecent = openRecent;
        JPanel col = new JPanel();
        col.setOpaque(false);
        col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));

        // Dark or light tile, chosen at paint time from the theme.
        JLabel logo = new JLabel(com.javalens.ui.theme.Branding.logoIcon(88));
        JLabel title = Ui.label("JavaLens", Theme.uiSemibold(Theme.FONT_HERO + 6), () -> Theme.p().text());
        JLabel sub = Ui.muted("Decompile, search and navigate Java archives, class files and folders");
        JPanel head = new JPanel(new BorderLayout(16, 0));
        head.setOpaque(false);
        head.add(logo, BorderLayout.WEST);
        JPanel titles = new JPanel(new GridLayout(2, 1, 0, 2));
        titles.setOpaque(false);
        titles.add(title);
        titles.add(sub);
        head.add(Ui.vcenter(titles, java.awt.GridBagConstraints.WEST), BorderLayout.CENTER);
        col.add(fixed(head, 96));
        col.add(Box.createVerticalStrut(Theme.SPACE_6));

        col.add(section("Start"));
        JPanel cards = new JPanel(new GridLayout(1, 2, Theme.SPACE_3, 0));
        cards.setOpaque(false);
        cards.add(new Card(Icons.get("open", Icons.LARGE, Icons.Tone.ACTIVE), "Open…",
                "JAR, WAR, EAR, class or folder", "Ctrl+O", open));
        cards.add(new Card(Icons.get("globe", Icons.LARGE, Icons.Tone.ACTIVE), "Browse JDK runtime",
                "The java.base modules of this JDK", null, openJdk));
        col.add(fixed(cards, 72));
        col.add(Box.createVerticalStrut(Theme.SPACE_3));
        col.add(fixed(dropZone(), 76));
        col.add(Box.createVerticalStrut(Theme.SPACE_6));

        recent.setOpaque(false);
        recent.setLayout(new BoxLayout(recent, BoxLayout.Y_AXIS));
        recent.setAlignmentX(Component.LEFT_ALIGNMENT);
        col.add(recent);
        col.add(Box.createVerticalStrut(Theme.SPACE_4));

        JPanel tip = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        tip.setOpaque(false);
        tip.add(Ui.muted("Search everything:"));
        tip.add(Ui.keycaps("Shift Shift"));
        tip.add(Ui.muted("  ·  Ctrl+click jumps to declarations"));
        col.add(fixed(tip, 24));
        add(col);
        setBackground(Theme.p().editorBg());
        Theme.onChange(() -> setBackground(Theme.p().editorBg()));
    }

    /** Pins a row to the column width. */
    private static JComponent fixed(JComponent c, int height) {
        c.setAlignmentX(Component.LEFT_ALIGNMENT);
        c.setPreferredSize(new Dimension(WIDTH, height));
        c.setMaximumSize(new Dimension(WIDTH, height));
        return c;
    }

    private static JComponent section(String title) {
        JPanel p = new JPanel(new BorderLayout());
        p.setOpaque(false);
        p.add(Ui.sectionTitle(title), BorderLayout.WEST);
        return fixed(p, 26);
    }

    private static JComponent dropZone() {
        JPanel drop = new JPanel(new GridBagLayout()) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(Theme.p().borderStrong());
                g2.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[]{5f, 5f}, 0f));
                int arc = Theme.RADIUS_POPUP * 2;
                g2.drawRoundRect(1, 1, getWidth() - 3, getHeight() - 3, arc, arc);
                g2.dispose();
            }
        };
        drop.setOpaque(false);
        JLabel dl = Ui.muted("Drop archives here");
        dl.setIcon(Icons.get("drop", Icons.LARGE, Icons.Tone.MUTED));
        dl.setIconTextGap(10);
        drop.add(dl);
        return drop;
    }

    public void setRecent(List<String> files) {
        recent.removeAll();
        List<String> existing = files.stream().filter(f -> Files.exists(Path.of(f))).limit(8).toList();
        if (!existing.isEmpty()) {
            recent.add(section("Recent"));
        }
        for (String f : existing) {
            recent.add(fixed(new RecentRow(Path.of(f)), 32));
        }
        recent.revalidate();
        recent.repaint();
    }

    /** Paints a hover background behind a clickable row or card. */
    private abstract static class Hoverable extends JPanel {
        boolean hover;

        Hoverable(java.awt.LayoutManager layout, Runnable action) {
            super(layout);
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    hover = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hover = getMousePosition(true) != null;
                    repaint();
                }

                @Override
                public void mouseClicked(MouseEvent e) {
                    if (javax.swing.SwingUtilities.isLeftMouseButton(e)) {
                        action.run();
                    }
                }
            });
        }
    }

    /** A start action: icon tile, title, description and shortcut. */
    private static final class Card extends Hoverable {
        Card(Icon icon, String title, String description, String shortcut, Runnable action) {
            super(new BorderLayout(Theme.SPACE_3, 0), action);
            setBorder(Ui.pad(0, Theme.SPACE_4, 0, Theme.SPACE_3));
            JLabel tile = new JLabel(icon) {
                @Override
                protected void paintComponent(Graphics g) {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setColor(Theme.p().infoBg());
                    g2.fillRoundRect(0, 0, getWidth(), getHeight(), Theme.RADIUS_CONTROL * 2, Theme.RADIUS_CONTROL * 2);
                    g2.dispose();
                    super.paintComponent(g);
                }
            };
            tile.setPreferredSize(new Dimension(36, 36));
            add(Ui.vcenter(tile, java.awt.GridBagConstraints.CENTER), BorderLayout.WEST);
            JPanel text = new JPanel(new GridLayout(2, 1, 0, 2));
            text.setOpaque(false);
            text.add(Ui.label(title, Theme.uiSemibold(Theme.FONT_TITLE), () -> Theme.p().text()));
            JLabel desc = Ui.muted(description);
            desc.setFont(Theme.uiFont(Font.PLAIN, Theme.FONT_CAPTION));
            text.add(desc);
            add(Ui.vcenter(text, java.awt.GridBagConstraints.WEST), BorderLayout.CENTER);
            if (shortcut != null) {
                add(Ui.vcenter(Ui.keycaps(shortcut), java.awt.GridBagConstraints.EAST), BorderLayout.EAST);
            }
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int arc = Theme.RADIUS_POPUP * 2;
            g2.setColor(hover ? Theme.p().hover() : Theme.p().elevated());
            g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            g2.setColor(hover ? Theme.p().borderStrong() : Theme.p().border());
            g2.setStroke(new BasicStroke(1f));
            g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            g2.dispose();
        }
    }

    /** A recent file: type icon, file name, muted folder; opens on click. */
    private final class RecentRow extends Hoverable {
        RecentRow(Path p) {
            super(new BorderLayout(Theme.SPACE_2, 0), () -> openRecent.accept(p));
            setBorder(Ui.pad(0, Theme.SPACE_2, 0, Theme.SPACE_2));
            String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
            String icon = Files.isDirectory(p) ? "folder" : n.endsWith(".class") ? "file" : "jar";
            JLabel name = Ui.label(p.getFileName().toString(), Theme.uiFont(Font.PLAIN, Theme.FONT_BODY), () -> Theme.p().text());
            name.setIcon(Icons.get(icon));
            name.setIconTextGap(Theme.SPACE_2);
            name.setBorder(Ui.pad(0, 0, 0, Theme.SPACE_1)); // room for the last glyph's overhang
            JLabel folder = Ui.muted(p.getParent() == null ? "" : p.getParent().toString());
            folder.setFont(Theme.uiFont(Font.PLAIN, Theme.FONT_CAPTION));
            add(name, BorderLayout.WEST);
            add(folder, BorderLayout.CENTER);
            setToolTipText(p.toString());
            com.javalens.ui.util.ContextMenus.install(this, () -> {
                javax.swing.JPopupMenu m = new javax.swing.JPopupMenu();
                m.add(com.javalens.ui.util.ContextMenus.item("Open", () -> openRecent.accept(p)));
                m.add(com.javalens.ui.util.ContextMenus.item("Copy Path", () -> java.awt.Toolkit.getDefaultToolkit()
                        .getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(p.toString()), null)));
                m.add(com.javalens.ui.util.ContextMenus.item("Show in Explorer", () -> showInExplorer(p), Files.exists(p),
                        "The file no longer exists"));
                m.addSeparator();
                m.add(com.javalens.ui.util.ContextMenus.item("Remove from Recent", () -> removeRecent.accept(p)));
                return m;
            });
        }

        @Override
        protected void paintComponent(Graphics g) {
            if (hover) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(Theme.p().hover());
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), Theme.RADIUS_ROW * 2, Theme.RADIUS_ROW * 2);
                g2.dispose();
            }
        }
    }

    /** Opens the folder holding {@code p} with the file selected (Windows), or just the folder. */
    private static void showInExplorer(Path p) {
        try {
            if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) {
                new ProcessBuilder("explorer.exe", "/select," + p.toAbsolutePath()).start();
            } else if (java.awt.Desktop.isDesktopSupported()) {
                java.awt.Desktop.getDesktop().open((Files.isDirectory(p) ? p : p.getParent()).toFile());
            }
        } catch (java.io.IOException | RuntimeException ignored) {
            // no file manager
        }
    }
}

package com.javalens.ui.shell;

import com.formdev.flatlaf.FlatClientProperties;
import com.javalens.ui.Ui;
import com.javalens.ui.icons.Icons;
import com.javalens.ui.theme.Theme;

import javax.swing.Box;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/**
 * The slim main toolbar, which doubles as the window title bar: logo, menu, workspace switcher,
 * back/forward, engine picker, the Search Everywhere box and the theme toggle.
 */
public final class MainToolbar extends JPanel {
    public final JButton menu = Ui.toolButton("menu", "Main menu", null);
    public final JButton workspace = Ui.dropdownButton("No workspace", null);
    public final JButton back = Ui.toolButton("back", "Back (Ctrl+Alt+Left)", null);
    public final JButton forward = Ui.toolButton("forward", "Forward (Ctrl+Alt+Right)", null);
    public final JButton engine = Ui.dropdownButton("", Icons.get("engine"));
    public final JButton theme = Ui.toolButton(Theme.p().dark() ? "sun" : "moon", "Switch theme", null);
    private final JPanel searchField = new SearchBox();
    private Runnable onSearch = () -> {
    };
    private String engineName = "";

    public MainToolbar() {
        super(new BorderLayout());
        setBorder(javax.swing.BorderFactory.createCompoundBorder(Ui.bottomLine(), Ui.pad(4, 10, 4, 6)));
        setPreferredSize(new Dimension(100, 44));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        left.setOpaque(false);
        left.add(new Logo());
        left.add(Box.createHorizontalStrut(4));
        left.add(menu);
        workspace.setFont(Theme.uiSemibold(Theme.FONT_TITLE));
        workspace.setToolTipText("Open archives and recent files");
        left.add(workspace);
        left.add(Box.createHorizontalStrut(8));
        left.add(back);
        left.add(forward);
        add(Ui.vcenter(left, java.awt.GridBagConstraints.WEST), BorderLayout.WEST);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        right.setOpaque(false);
        engine.setFont(Theme.uiFont(java.awt.Font.PLAIN, Theme.FONT_BODY));
        engine.setToolTipText("Decompiler engine (Alt+E)");
        right.add(engine);
        right.add(searchField);
        right.add(theme);
        // Reserves room for the window buttons when the toolbar doubles as the title bar.
        JPanel buttonsPlaceholder = new JPanel();
        buttonsPlaceholder.setOpaque(false);
        buttonsPlaceholder.putClientProperty(FlatClientProperties.FULL_WINDOW_CONTENT_BUTTONS_PLACEHOLDER, "win");
        JPanel east = new JPanel(new BorderLayout());
        east.setOpaque(false);
        east.add(Ui.vcenter(right, java.awt.GridBagConstraints.EAST), BorderLayout.CENTER);
        east.add(buttonsPlaceholder, BorderLayout.EAST);
        add(east, BorderLayout.EAST);
        // Empty toolbar space drags the window, like a title bar.
        putClientProperty(FlatClientProperties.COMPONENT_TITLE_BAR_CAPTION, true);
        left.putClientProperty(FlatClientProperties.COMPONENT_TITLE_BAR_CAPTION, true);
        right.putClientProperty(FlatClientProperties.COMPONENT_TITLE_BAR_CAPTION, true);
        east.putClientProperty(FlatClientProperties.COMPONENT_TITLE_BAR_CAPTION, true);
        Theme.onChange(() -> setEngineName(engineName)); // the label's muted colour is baked into HTML
    }

    public void setEngineName(String name) {
        engineName = name;
        engine.setText("<html><font color='" + Ui.hex(Theme.p().textMuted()) + "'>Engine</font>&nbsp; " + Ui.html(name)
                + "</html>");
    }

    public void onSearch(Runnable r) {
        this.onSearch = r;
    }

    /** The JavaLens lens glyph (single-colour in High Contrast, chosen at paint time). */
    private static final class Logo extends JLabel {
        Logo() {
            setIcon(com.javalens.ui.theme.Branding.markIcon(28));
            setToolTipText("JavaLens");
            setPreferredSize(new Dimension(28, 28));
        }
    }

    /** Looks like a search field; opens the Search Everywhere popup. Highlights on hover. */
    private final class SearchBox extends JPanel {
        private boolean hover;

        SearchBox() {
            super(new BorderLayout(8, 0));
            setOpaque(false);
            setBorder(Ui.pad(0, 10, 0, 6));
            setPreferredSize(new Dimension(340, 32));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText("Search Everywhere: classes, members, strings, resources, actions");
            JLabel icon = new JLabel(Icons.get("search", Icons.Tone.MUTED));
            JLabel text = Ui.muted("Search Everywhere");
            JComponent keys = Ui.vcenter(Ui.keycaps("Shift Shift"), java.awt.GridBagConstraints.EAST);
            add(icon, BorderLayout.WEST);
            add(text, BorderLayout.CENTER);
            add(keys, BorderLayout.EAST);
            MouseAdapter ma = new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    onSearch.run();
                }

                @Override
                public void mouseEntered(MouseEvent e) {
                    hover = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hover = getMousePosition() != null;
                    repaint();
                }
            };
            for (JComponent c : new JComponent[]{this, icon, text, keys}) {
                c.addMouseListener(ma);
            }
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int arc = Theme.RADIUS_CONTROL * 2;
            g2.setColor(hover ? Theme.p().hover() : Theme.p().elevated());
            g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            g2.setColor(hover ? Theme.p().borderStrong() : Theme.p().border());
            g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            g2.dispose();
        }
    }
}

package com.javalens.ui.editor;

import com.javalens.ui.Ui;
import com.javalens.ui.icons.Icons;
import com.javalens.ui.theme.Theme;

import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/**
 * A slim info strip above an editor, styled like the class editor's banner: an icon, a sentence
 * and one or two link actions, e.g. "Original source · Show decompiled".
 */
public final class InfoBar extends JPanel {
    private final JLabel text = new JLabel();
    private final JPanel links = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 0));

    public InfoBar(String icon) {
        super(new BorderLayout());
        setOpaque(true);
        setBorder(Ui.pad(9, 18, 9, 18));
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        left.setOpaque(false);
        left.add(new JLabel(Icons.get(icon, Icons.Tone.LINK)));
        text.setFont(Theme.uiFont(Font.PLAIN, 13));
        left.add(text);
        links.setOpaque(false);
        left.add(links);
        add(left, BorderLayout.CENTER);
    }

    public InfoBar text(String s) {
        text.setText(s);
        return this;
    }

    /** Adds an underlined link that runs {@code action}. */
    public InfoBar link(String label, String tooltip, Runnable action) {
        JLabel l = new JLabel("<html><u>" + Ui.html(label) + "</u></html>");
        l.setForeground(Theme.p().link());
        l.setFont(Theme.uiFont(Font.PLAIN, 13));
        l.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        l.setToolTipText(tooltip);
        l.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                action.run();
            }
        });
        links.add(l);
        return this;
    }

    @Override
    protected void paintComponent(Graphics g) {
        g.setColor(Theme.p().infoBg());
        g.fillRect(0, 0, getWidth(), getHeight());
    }

    @Override
    public Dimension getPreferredSize() {
        Dimension d = super.getPreferredSize();
        return new Dimension(d.width, Math.max(d.height, 38));
    }
}

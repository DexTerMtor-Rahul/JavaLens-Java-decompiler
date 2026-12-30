package com.javalens.ui.shell;

import com.javalens.ui.Ui;
import com.javalens.ui.icons.Icons;
import com.javalens.ui.theme.Theme;

import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.JRootPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.AlphaComposite;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;

/**
 * A short message floating above the status bar, e.g. "No symbol at the caret". It fades out on
 * its own, so actions that cannot run say why instead of doing nothing.
 */
public final class Toast {
    private static final int SHOW_MS = 3500;
    private static final int FADE_MS = 400;
    private static Toast current;
    private static String last = "";

    private final JLayeredPane layer;
    private final Bubble bubble;
    private final Timer timer;
    private long shownAt;

    private Toast(JRootPane root, String text) {
        this.layer = root.getLayeredPane();
        this.bubble = new Bubble(text);
        Dimension d = bubble.getPreferredSize();
        int w = Math.min(d.width, Math.max(200, layer.getWidth() - 80));
        bubble.setBounds((layer.getWidth() - w) / 2, layer.getHeight() - d.height - 48, w, d.height);
        layer.add(bubble, JLayeredPane.POPUP_LAYER);
        shownAt = System.currentTimeMillis();
        timer = new Timer(40, e -> tick());
        timer.start();
        layer.repaint();
    }

    /** Shows {@code text} over {@code root}'s window, replacing any toast still visible. */
    public static void show(JRootPane root, String text) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> show(root, text));
            return;
        }
        if (current != null) {
            current.dispose();
        }
        last = text;
        current = new Toast(root, text);
    }

    /** The most recent message (demo script and tests). */
    public static String last() {
        return last;
    }

    private void tick() {
        long age = System.currentTimeMillis() - shownAt;
        if (age > SHOW_MS + FADE_MS) {
            dispose();
            return;
        }
        bubble.alpha = age <= SHOW_MS ? 1f : 1f - (age - SHOW_MS) / (float) FADE_MS;
        bubble.repaint();
    }

    private void dispose() {
        timer.stop();
        layer.remove(bubble);
        layer.repaint(bubble.getBounds());
        if (current == this) {
            current = null;
        }
    }

    private static final class Bubble extends JLabel {
        float alpha = 1f;

        Bubble(String text) {
            super(text, Icons.get("info", Icons.Tone.LINK), LEADING);
            setFont(Theme.uiFont(Font.PLAIN, Theme.FONT_BODY));
            setForeground(Theme.p().text());
            setIconTextGap(8);
            setBorder(Ui.pad(8, 14, 8, 16));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setComposite(AlphaComposite.SrcOver.derive(Math.max(0f, alpha)));
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int arc = Theme.RADIUS_ROW * 2 + 4;
            g2.setColor(Theme.p().elevated());
            g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            g2.setColor(Theme.p().borderStrong());
            g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            super.paintComponent(g2);
            g2.dispose();
        }
    }
}

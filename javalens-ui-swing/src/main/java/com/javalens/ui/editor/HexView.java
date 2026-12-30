package com.javalens.ui.editor;

import com.javalens.ui.theme.Theme;

import javax.swing.JComponent;
import javax.swing.JScrollPane;
import javax.swing.Scrollable;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;

/** Hex dump of any entry: offset, 16 bytes in hex, ASCII. Paints only visible rows. */
public final class HexView extends JComponent implements Scrollable {
    private byte[] data = new byte[0];

    public HexView() {
        Theme.bind(this, () -> {
            revalidate();
            repaint();
        });
        com.javalens.ui.util.ContextMenus.install(this, () -> {
            javax.swing.JPopupMenu m = new javax.swing.JPopupMenu();
            boolean small = data.length <= 1 << 20;
            m.add(com.javalens.ui.util.ContextMenus.item("Copy All as Hex", () -> com.javalens.ui.util.ContextMenus.copy(hex()),
                    small, "Too large to copy (over 1 MB)"));
            m.add(com.javalens.ui.util.ContextMenus.item("Copy Size (" + data.length + " bytes)",
                    () -> com.javalens.ui.util.ContextMenus.copy(String.valueOf(data.length))));
            return m;
        });
    }

    private String hex() {
        StringBuilder sb = new StringBuilder(data.length * 3);
        for (int i = 0; i < data.length; i++) {
            sb.append(String.format("%02X", data[i] & 0xFF)).append(i % 16 == 15 ? '\n' : ' ');
        }
        return sb.toString();
    }

    public static JScrollPane scrollable(HexView v) {
        JScrollPane sp = new JScrollPane(v);
        sp.setBorder(null);
        sp.getViewport().setBackground(Theme.p().editorBg());
        Theme.bind(sp, () -> sp.getViewport().setBackground(Theme.p().editorBg()));
        return sp;
    }

    public void setData(byte[] data) {
        this.data = data == null ? new byte[0] : data;
        revalidate();
        repaint();
    }

    private int rowHeight() {
        return getFontMetrics(Theme.codeFont()).getHeight() + 2;
    }

    @Override
    public Dimension getPreferredSize() {
        FontMetrics fm = getFontMetrics(Theme.codeFont());
        int rows = (data.length + 15) / 16;
        return new Dimension(fm.charWidth('0') * 80 + 40, Math.max(1, rows) * rowHeight() + 16);
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        Rectangle clip = g.getClipBounds();
        g2.setColor(Theme.p().editorBg());
        g2.fillRect(clip.x, clip.y, clip.width, clip.height);
        g2.setFont(Theme.codeFont());
        FontMetrics fm = g2.getFontMetrics();
        int cw = fm.charWidth('0');
        int rh = rowHeight();
        int first = Math.max(0, (clip.y - 8) / rh);
        int last = Math.min((data.length + 15) / 16, (clip.y + clip.height) / rh + 1);
        int xHex = 16 + cw * 10;
        int xAscii = xHex + cw * 50;
        for (int row = first; row < last; row++) {
            int y = 8 + row * rh + fm.getAscent();
            int base = row * 16;
            g2.setColor(Theme.p().synLineNumber());
            g2.drawString(String.format("%08X", base), 16, y);
            StringBuilder ascii = new StringBuilder(16);
            for (int i = 0; i < 16; i++) {
                int idx = base + i;
                int x = xHex + cw * (i * 3 + (i >= 8 ? 1 : 0));
                if (idx >= data.length) {
                    break;
                }
                int b = data[idx] & 0xFF;
                g2.setColor(b == 0 ? Theme.p().textFaint() : Theme.p().synNumber());
                g2.drawString(String.format("%02X", b), x, y);
                ascii.append(b >= 32 && b < 127 ? (char) b : '.');
            }
            g2.setColor(Theme.p().synString());
            g2.drawString(ascii.toString(), xAscii, y);
        }
        g2.dispose();
    }

    @Override
    public Dimension getPreferredScrollableViewportSize() {
        return getPreferredSize();
    }

    @Override
    public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
        return rowHeight();
    }

    @Override
    public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
        return visibleRect.height - rowHeight();
    }

    @Override
    public boolean getScrollableTracksViewportWidth() {
        return false;
    }

    @Override
    public boolean getScrollableTracksViewportHeight() {
        return false;
    }
}

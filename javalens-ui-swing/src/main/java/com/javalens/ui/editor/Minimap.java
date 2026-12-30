package com.javalens.ui.editor;

import com.javalens.ui.theme.Theme;
import org.fife.ui.rsyntaxtextarea.Token;

import javax.swing.JComponent;
import javax.swing.JViewport;
import javax.swing.text.BadLocationException;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/**
 * A VS Code-style minimap: every visible line of the editor as a 2 px row of coloured token
 * blocks, with the visible part of the file outlined. Click or drag to scroll. When the file is
 * taller than the minimap, the minimap scrolls along proportionally. Only the rows on screen are
 * painted, so it costs the same for a 50-line and a 50,000-line class.
 */
final class Minimap extends JComponent {
    static final int WIDTH = 96;
    private static final int ROW = 2;
    private static final int MAX_COLUMNS = 120;

    private final SourceView view;

    Minimap(SourceView view) {
        this.view = view;
        setOpaque(true);
        setCursor(Cursor.getDefaultCursor());
        setToolTipText(null);
        MouseAdapter ma = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                scrollTo(e.getY());
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                scrollTo(e.getY());
            }

            @Override
            public void mouseWheelMoved(java.awt.event.MouseWheelEvent e) {
                view.scrollPane().dispatchEvent(javax.swing.SwingUtilities.convertMouseEvent(Minimap.this, e, view.scrollPane()));
            }
        };
        addMouseListener(ma);
        addMouseMotionListener(ma);
        addMouseWheelListener(ma);
    }

    /** Line height of the text area, at least 1. */
    private int lineHeight() {
        return Math.max(1, view.area().getLineHeight());
    }

    /** Visible (unfolded) lines in the text area. */
    private int visualLines() {
        return Math.max(1, (view.area().getHeight() - view.area().getInsets().top - view.area().getInsets().bottom) / lineHeight());
    }

    /** How far the minimap content is scrolled, in minimap pixels. */
    private int minimapScroll() {
        JViewport vp = view.scrollPane().getViewport();
        int content = visualLines() * ROW;
        int overflow = content - getHeight();
        int range = view.area().getHeight() - vp.getHeight();
        if (overflow <= 0 || range <= 0) {
            return 0;
        }
        return (int) ((long) vp.getViewPosition().y * overflow / range);
    }

    private void scrollTo(int y) {
        JViewport vp = view.scrollPane().getViewport();
        int visual = (y + minimapScroll()) / ROW;
        int areaY = visual * lineHeight() - vp.getHeight() / 2;
        int max = Math.max(0, view.area().getHeight() - vp.getHeight());
        vp.setViewPosition(new Point(vp.getViewPosition().x, Math.max(0, Math.min(areaY, max))));
    }

    @Override
    protected void paintComponent(Graphics g) {
        CodeArea a = view.area();
        Graphics2D g2 = (Graphics2D) g.create();
        Rectangle clip = g.getClipBounds();
        g2.setColor(Theme.p().editorBg());
        g2.fillRect(clip.x, clip.y, clip.width, clip.height);
        // a hairline separating it from the code
        g2.setColor(Theme.p().border());
        g2.fillRect(0, 0, 1, getHeight());
        int lh = lineHeight();
        int scroll = minimapScroll();
        int firstVisual = Math.max(0, (clip.y + scroll) / ROW);
        int lastVisual = Math.min(visualLines() - 1, (clip.y + clip.height + scroll) / ROW);
        int top = a.getInsets().top;
        try {
            for (int v = firstVisual; v <= lastVisual; v++) {
                int dl = a.getLineOfOffset(a.viewToModel2D(new Point(0, top + v * lh + lh / 2)));
                int y = v * ROW - scroll;
                boolean hint = view.isHintLine(dl);
                int col = 0;
                for (Token t = a.getTokenListForLine(dl); t != null && t.isPaintable() && col < MAX_COLUMNS; t = t.getNextToken()) {
                    int len = t.length();
                    if (!t.isWhitespace()) {
                        Color c = a.getForegroundForToken(t);
                        g2.setColor(Theme.alpha(c, hint ? 70 : 170));
                        int x = 6 + col * (WIDTH - 10) / MAX_COLUMNS;
                        int w = Math.max(1, Math.min(len, MAX_COLUMNS - col) * (WIDTH - 10) / MAX_COLUMNS);
                        g2.fillRect(x, y, w, ROW - 1 > 0 ? ROW - 1 : 1);
                    }
                    col += len;
                }
            }
        } catch (BadLocationException ignored) {
            // empty document
        }
        // the visible region of the editor
        JViewport vp = view.scrollPane().getViewport();
        int vy = (vp.getViewPosition().y / lh) * ROW - scroll;
        int vh = Math.max(ROW * 3, (vp.getHeight() / lh) * ROW);
        g2.setColor(Theme.alpha(Theme.p().text(), Theme.p().dark() ? 26 : 30));
        g2.fillRect(1, vy, getWidth() - 1, vh);
        g2.setColor(Theme.alpha(Theme.p().text(), 60));
        g2.drawRect(1, vy, getWidth() - 2, vh - 1);
        g2.dispose();
    }
}

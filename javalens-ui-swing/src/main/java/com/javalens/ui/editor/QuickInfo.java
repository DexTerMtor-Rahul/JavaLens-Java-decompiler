package com.javalens.ui.editor;

import com.javalens.ui.Ui;
import com.javalens.ui.theme.Theme;

import javax.swing.Icon;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.Popup;
import javax.swing.PopupFactory;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.text.BadLocationException;
import java.awt.BorderLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.concurrent.CompletableFuture;

/**
 * Hover quick info: when the mouse rests on a symbol, a small card shows what it is: kind icon,
 * signature, declaring type, archive and (filled in asynchronously) how often it is used. Hidden
 * on any key, click, scroll or when the mouse leaves the symbol; never shown on hint lines or
 * while Ctrl is held for Ctrl+Click.
 */
final class QuickInfo {

    /** What the card shows. {@code more} completes later with extra text (e.g. the usage count). */
    record Card(int start, int end, Icon icon, String title, String subtitle, String detail,
                CompletableFuture<String> more) {
    }

    /** Builds the card for a source offset, or returns null when there is nothing to show. */
    interface Provider {
        Card cardAt(int sourceOffset);
    }

    private final SourceView view;
    private final Provider provider;
    private final Timer timer;
    private Point mouse;
    private boolean ctrl;
    private Popup popup;
    private Card shown;

    QuickInfo(SourceView view, Provider provider) {
        this.view = view;
        this.provider = provider;
        timer = new Timer(EditorPrefs.get().hoverDelayMs(), e -> show());
        timer.setRepeats(false);
        CodeArea a = view.area();
        MouseAdapter ma = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                mouse = e.getPoint();
                ctrl = (e.getModifiersEx() & InputEvent.CTRL_DOWN_MASK) != 0;
                if (shown != null && !stillOver(e.getPoint())) {
                    hide();
                }
                if (shown == null && EditorPrefs.get().hoverInfo() && !ctrl) {
                    timer.setInitialDelay(EditorPrefs.get().hoverDelayMs());
                    timer.restart();
                } else {
                    timer.stop();
                }
            }

            @Override
            public void mouseExited(MouseEvent e) {
                timer.stop();
                hide();
            }

            @Override
            public void mousePressed(MouseEvent e) {
                timer.stop();
                hide();
            }
        };
        a.addMouseMotionListener(ma);
        a.addMouseListener(ma);
        a.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                timer.stop();
                hide();
            }
        });
        view.scrollPane().getViewport().addChangeListener(e -> hide());
        a.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override
            public void focusLost(java.awt.event.FocusEvent e) {
                hide();
            }
        });
    }

    private boolean stillOver(Point p) {
        int src = view.toSourceOffset(view.area().viewToModel2D(p));
        return shown != null && src >= shown.start() && src < shown.end();
    }

    /** Shows the card for the symbol at a source offset (Quick Info action, Ctrl+Q). */
    void showAt(int sourceOffset) {
        hide();
        Card c = provider.cardAt(sourceOffset);
        if (c != null) {
            showCard(c);
        }
    }

    private void show() {
        CodeArea a = view.area();
        if (mouse == null || ctrl || !a.isShowing() || popup != null) {
            return;
        }
        int display = a.viewToModel2D(mouse);
        try {
            // Only when the mouse is really over text on that line, not in the empty space after it.
            Rectangle r = a.modelToView2D(display).getBounds();
            if (Math.abs(r.x - mouse.x) > a.getFontMetrics(a.getFont()).charWidth('m') * 2 && display
                    >= a.getLineEndOffset(a.getLineOfOffset(display)) - 1) {
                return;
            }
        } catch (BadLocationException e) {
            return;
        }
        int src = view.toSourceOffset(display);
        if (src < 0) {
            return; // hint line
        }
        Card c;
        try {
            c = provider.cardAt(src);
        } catch (RuntimeException e) {
            return;
        }
        if (c == null) {
            return;
        }
        showCard(c);
    }

    private void showCard(Card c) {
        CodeArea a = view.area();
        JPanel card = build(c);
        try {
            Rectangle line = a.modelToView2D(view.toDisplayOffset(c.start())).getBounds();
            Point p = new Point(line.x, line.y + line.height + 4);
            SwingUtilities.convertPointToScreen(p, a);
            popup = PopupFactory.getSharedInstance().getPopup(a, card, p.x, p.y);
            shown = c;
            popup.show();
        } catch (BadLocationException e) {
            // gone
        }
    }

    private JPanel build(Card c) {
        JPanel card = new JPanel(new BorderLayout(10, 0));
        card.setBackground(Theme.p().elevated());
        card.setBorder(javax.swing.BorderFactory.createCompoundBorder(Ui.outline(), Ui.pad(8, 10, 8, 12)));
        JLabel icon = new JLabel(c.icon());
        icon.setVerticalAlignment(JLabel.TOP);
        icon.setBorder(Ui.pad(2, 0, 0, 0));
        card.add(icon, BorderLayout.WEST);
        JPanel text = new JPanel(new GridLayout(0, 1, 0, 2));
        text.setOpaque(false);
        JLabel title = new JLabel(c.title());
        title.setFont(Theme.codeFont().deriveFont(Font.BOLD));
        title.setForeground(Theme.p().text());
        text.add(title);
        if (c.subtitle() != null) {
            text.add(muted(c.subtitle()));
        }
        JLabel detail = muted(c.detail() == null ? "" : c.detail());
        if (c.detail() != null || c.more() != null) {
            text.add(detail);
        }
        if (c.more() != null) {
            String base = c.detail() == null ? "" : c.detail() + " · ";
            String now = c.more().getNow(null);
            detail.setText(base + (now != null ? now : "…"));
            if (now == null) {
                c.more().thenAccept(s -> SwingUtilities.invokeLater(() -> {
                    if (shown == c) {
                        detail.setText(base + s);
                        fit(card);
                    }
                }));
            }
        }
        JLabel hint = muted("Ctrl+Click: declaration  ·  Alt+F7: usages");
        hint.setFont(Theme.uiFont(Font.PLAIN, 11));
        hint.setForeground(Theme.p().textFaint());
        text.add(hint);
        card.add(text, BorderLayout.CENTER);
        return card;
    }

    /** Grows the shown popup to the card's new preferred size (heavy- or lightweight popup). */
    private void fit(JPanel card) {
        java.awt.Window w = SwingUtilities.getWindowAncestor(card);
        if (w != null && w != SwingUtilities.getWindowAncestor(view)) {
            w.pack();
        } else {
            card.setSize(card.getPreferredSize());
            card.revalidate();
            card.repaint();
        }
    }

    private static JLabel muted(String s) {
        JLabel l = new JLabel(s);
        l.setFont(Theme.uiFont(Font.PLAIN, Theme.FONT_CAPTION));
        l.setForeground(Theme.p().textMuted());
        return l;
    }

    void hide() {
        if (popup != null) {
            popup.hide();
            popup = null;
        }
        shown = null;
    }
}

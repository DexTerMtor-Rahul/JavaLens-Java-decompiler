package com.javalens.ui.editor;

import com.javalens.ui.theme.Theme;
import org.fife.ui.rsyntaxtextarea.Token;
import org.fife.ui.rsyntaxtextarea.folding.Fold;
import org.fife.ui.rsyntaxtextarea.folding.FoldManager;
import org.fife.ui.rsyntaxtextarea.folding.FoldType;

import javax.swing.JComponent;
import javax.swing.text.BadLocationException;
import java.awt.Cursor;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Sticky scroll: while scrolling through a method, its declaration line (and the enclosing
 * class's) stays pinned at the top of the editor, painted with the editor's own syntax colours and
 * line numbers. Clicking a pinned line jumps to it. Uses the fold structure, so it costs one fold
 * lookup per scroll.
 */
final class StickyHeader extends JComponent {
    /** Fold start lines that are not declarations: control flow, lambdas, initialiser blocks of statements. */
    private static final Pattern NOT_A_DECLARATION = Pattern.compile(
            "^(if|else|for|while|do|switch|try|catch|finally|synchronized|case|default|return|\\}).*|.*->\\s*\\{\\s*$");

    private final SourceView view;
    private final List<Integer> lines = new ArrayList<>();
    private int gutterWidth;

    StickyHeader(SourceView view) {
        this.view = view;
        setOpaque(false); // paints its own background; the shadow below shows the code through
        setVisible(false);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        MouseAdapter ma = new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int row = e.getY() / Math.max(1, view.area().getLineHeight());
                if (row >= 0 && row < lines.size()) {
                    view.scrollDisplayLineToTop(lines.get(row), true);
                }
            }

            @Override
            public void mouseWheelMoved(java.awt.event.MouseWheelEvent e) {
                view.scrollPane().dispatchEvent(javax.swing.SwingUtilities.convertMouseEvent(StickyHeader.this, e,
                        view.scrollPane()));
            }
        };
        addMouseListener(ma);
        addMouseWheelListener(ma);
    }

    /** Pinned display lines for the current scroll position; the header hides when there are none. */
    void update(int gutterWidth) {
        this.gutterWidth = gutterWidth;
        List<Integer> next = compute();
        if (!next.equals(lines)) {
            lines.clear();
            lines.addAll(next);
            setVisible(!lines.isEmpty());
            revalidate();
        }
        repaint();
    }

    int headerHeight() {
        return isVisible() ? lines.size() * view.area().getLineHeight() + 1 : 0;
    }

    private List<Integer> compute() {
        CodeArea a = view.area();
        com.javalens.ui.common.editor.EditorPrefs prefs = EditorPrefs.get();
        if (!prefs.stickyScroll() || !a.isCodeFoldingEnabled() || !CodeArea.STYLE_JAVA.equals(a.getSyntaxEditingStyle())) {
            return List.of();
        }
        int lh = Math.max(1, a.getLineHeight());
        int top = view.scrollPane().getViewport().getViewPosition().y;
        List<Integer> result = List.of();
        // The header covers the first rows, so resolve against the line just below it (twice, to settle).
        for (int pass = 0, covered = 0; pass < 3; pass++) {
            result = pinnedAt(a, top + covered, prefs.stickyMaxLines());
            int next = result.isEmpty() ? 0 : result.size() * lh;
            if (next == covered) {
                break;
            }
            covered = next;
        }
        return result;
    }

    private List<Integer> pinnedAt(CodeArea a, int y, int max) {
        try {
            int offset = a.viewToModel2D(new Point(0, y));
            int topLine = a.getLineOfOffset(offset);
            FoldManager fm = a.getFoldManager();
            List<Integer> chain = new ArrayList<>();
            for (Fold f = fm.getDeepestFoldContaining(offset); f != null; f = f.getParent()) {
                int start = f.getStartLine();
                if (start < topLine && f.getFoldType() == FoldType.CODE && isDeclaration(a, start)) {
                    chain.add(0, start);
                }
            }
            return chain.size() > max ? chain.subList(chain.size() - max, chain.size()) : chain;
        } catch (BadLocationException | RuntimeException e) {
            return List.of();
        }
    }

    private static boolean isDeclaration(CodeArea a, int line) throws BadLocationException {
        int s = a.getLineStartOffset(line);
        int e = a.getLineEndOffset(line);
        String text = a.getText(s, e - s).trim().toLowerCase(Locale.ROOT);
        return !text.isEmpty() && !NOT_A_DECLARATION.matcher(text).matches();
    }

    @Override
    protected void paintComponent(Graphics g) {
        CodeArea a = view.area();
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        int lh = a.getLineHeight();
        int h = lines.size() * lh;
        g2.setColor(Theme.p().editorBg());
        g2.fillRect(0, 0, getWidth(), h);
        int scrollX = view.scrollPane().getViewport().getViewPosition().x;
        FontMetrics codeFm = g2.getFontMetrics(Theme.codeFont());
        for (int i = 0; i < lines.size(); i++) {
            int dl = lines.get(i);
            int y = i * lh;
            int baseline = y + (lh - codeFm.getHeight()) / 2 + codeFm.getAscent();
            // line number in the gutter column
            int src = view.sourceLineOfDisplayLine(dl);
            if (src > 0) {
                String n = String.valueOf(src);
                g2.setFont(Theme.codeFont());
                g2.setColor(Theme.p().synLineNumber());
                g2.drawString(n, view.lineNumberRight() - codeFm.stringWidth(n), baseline);
            }
            // code, clipped to the text area part
            Graphics2D code = (Graphics2D) g2.create(gutterWidth, y, Math.max(0, getWidth() - gutterWidth), lh);
            float x = a.getInsets().left - scrollX;
            for (Token t = a.getTokenListForLine(dl); t != null && t.isPaintable(); t = t.getNextToken()) {
                String lexeme = t.getLexeme();
                java.awt.Font f = a.getFontForToken(t);
                code.setFont(f);
                code.setColor(a.getForegroundForToken(t));
                code.drawString(lexeme, x, baseline - y);
                x += (float) code.getFontMetrics(f).getStringBounds(lexeme, code).getWidth();
            }
            code.dispose();
        }
        // hairline plus a short shadow, so pinned lines read as a layer above the code
        g2.setColor(Theme.p().border());
        g2.fillRect(0, h, getWidth(), 1);
        java.awt.Color shadow = Theme.alpha(java.awt.Color.BLACK, Theme.p().dark() ? 140 : 40);
        g2.setPaint(new GradientPaint(0, h + 1, shadow, 0, h + 6, Theme.alpha(java.awt.Color.BLACK, 0)));
        g2.fillRect(0, h + 1, getWidth(), 5);
        g2.dispose();
    }
}

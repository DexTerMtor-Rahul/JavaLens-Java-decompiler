package com.javalens.ui.editor;

import com.javalens.ui.theme.Theme;
import org.fife.ui.rsyntaxtextarea.LinkGenerator;
import org.fife.ui.rsyntaxtextarea.LinkGeneratorResult;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.event.HyperlinkEvent;
import javax.swing.text.BadLocationException;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.InputEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.IntConsumer;

/**
 * Shows source text with code-vision hint lines inserted above declarations. The text area holds
 * the display text; this class maps between display and source offsets and lines, so callers
 * always work in source coordinates. A custom gutter numbers source lines and skips hint rows.
 *
 * <p>Re-setting the same text with different hint texts (usage counts arriving) rewrites only the
 * hint lines, so caret, selection, find marks and folds survive.
 */
public final class SourceView extends JPanel {

    /** A hint above source line {@code line} (1-based); {@code payload} is returned on click. */
    public record Hint(int line, String text, Object payload) {
    }

    /** Hyperlink callbacks in source coordinates. */
    public interface Links {
        /** Range [start, end) of a link at the source offset, or null. */
        int[] linkAt(int sourceOffset);

        void open(int sourceOffset);
    }

    /** Caret, selection and content changes, in source coordinates. */
    public interface ViewListener {
        /**
         * @param line 1-based source line of the caret
         * @param column 1-based column
         * @param selectedChars selected source characters (hint lines never count)
         * @param selectedLines line breaks inside the selection
         */
        default void caretChanged(int line, int column, int selectedChars, int selectedLines) {
        }

        /** The text was replaced (or its hint lines rewritten). */
        default void contentChanged() {
        }
    }

    private final CodeArea area;
    private final JScrollPane scroll;
    private final Gutter gutter = new Gutter();
    private final OverviewScrollBar overview = new OverviewScrollBar(this);
    private final StickyHeader sticky = new StickyHeader(this);
    private final Minimap minimap = new Minimap(this);
    private boolean minimapAllowed = true;
    /** Bookmarked source lines (shown in the gutter and on the scrollbar); set by the editor. */
    private java.util.function.IntPredicate bookmarked = l -> false;
    /** Original (class-file) line per source line, index = source line; null when there is no line map. */
    private int[] originalLines;
    private int maxOriginal;
    private java.util.function.Consumer<String> lineModeChanged;
    private IntConsumer bookmarkToggle;
    private String source = "";
    /** source line (1-based index) → offset of its first character in {@link #source}; [0] unused */
    private int[] srcLineStart = {0, 0};
    /** display line (0-based) → source line (1-based), 0 for hints */
    private int[] displayToSource = new int[0];
    /** source line (1-based index) → display line (0-based) */
    private int[] sourceToDisplay = new int[1];
    private final TreeMap<Integer, Hint> hintByDisplayLine = new TreeMap<>();
    private Links links;
    private IntConsumer caretListener = l -> {
    };
    private final List<ViewListener> viewListeners = new CopyOnWriteArrayList<>();
    private java.util.function.Consumer<Hint> hintClick = h -> {
    };
    /** Right-click: (event, source offset or -1 on a hint line, hint or null). */
    private ContextMenu contextMenu;

    /** Shows the editor's context menu. */
    public interface ContextMenu {
        void show(MouseEvent e, int sourceOffset, Hint hint);
    }
    /** Bumped by explicit navigation so a pending viewport restore does not undo it. */
    private int navSeq;

    public SourceView(String style) {
        super(new BorderLayout());
        area = new CodeArea(style) {
            @Override
            public void copy() {
                String sel = getSelectedText();
                if (sel != null) {
                    // Hint lines are display-only: strip them from copied text.
                    StringBuilder sb = new StringBuilder();
                    for (String l : sel.split("\n", -1)) {
                        if (!isHintText(l)) {
                            sb.append(l).append('\n');
                        }
                    }
                    if (!sb.isEmpty() && !sel.endsWith("\n")) {
                        sb.setLength(sb.length() - 1);
                    }
                    Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(sb.toString()), null);
                }
            }

            @Override
            public void scrollRectToVisible(Rectangle r) {
                // Keep the caret out from under the sticky header.
                int h = sticky == null ? 0 : sticky.headerHeight();
                super.scrollRectToVisible(h == 0 ? r : new Rectangle(r.x, r.y - h, r.width, r.height + h));
            }
        };
        scroll = new JScrollPane(area);
        scroll.setBorder(null);
        scroll.setVerticalScrollBar(overview);
        scroll.setRowHeaderView(gutter);
        scroll.getVerticalScrollBar().setUnitIncrement(18);
        // The minimap takes a column at the right of the code, left of the overview scrollbar.
        scroll.setLayout(new javax.swing.ScrollPaneLayout() {
            @Override
            public void layoutContainer(java.awt.Container parent) {
                super.layoutContainer(parent);
                if (minimap.isVisible() && viewport != null) {
                    Rectangle v = viewport.getBounds();
                    int w = Math.min(Minimap.WIDTH, Math.max(0, v.width / 4));
                    viewport.setBounds(v.x, v.y, v.width - w, v.height);
                    minimap.setBounds(v.x + v.width - w, v.y, w, v.height);
                } else {
                    minimap.setBounds(0, 0, 0, 0);
                }
            }
        });
        scroll.add(minimap);
        applyMinimapPref();
        com.javalens.ui.Channel.bind(this, () -> {
            applyMinimapPref();
            sticky.update(gutter.getWidth());
            gutter.revalidate();
            gutter.repaint();
        }, EditorPrefs.CHANNEL);
        // Sticky header floats above the scroll pane, over gutter and text but not the scrollbar.
        javax.swing.JLayeredPane layers = new javax.swing.JLayeredPane() {
            @Override
            public void doLayout() {
                scroll.setBounds(0, 0, getWidth(), getHeight());
                positionSticky();
            }

            @Override
            public Dimension getPreferredSize() {
                return scroll.getPreferredSize();
            }
        };
        layers.add(scroll, javax.swing.JLayeredPane.DEFAULT_LAYER);
        layers.add(sticky, javax.swing.JLayeredPane.PALETTE_LAYER);
        add(layers, BorderLayout.CENTER);
        // Only reposition the header here: re-laying out the scroll pane would resize the viewport,
        // which fires this listener again.
        scroll.getViewport().addChangeListener(e -> {
            sticky.update(gutter.getWidth());
            positionSticky();
            minimap.repaint();
        });
        area.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                // Folding or zoom changed the text height.
                gutter.revalidate();
                gutter.repaint();
                overview.invalidateMarkers();
                minimap.repaint();
            }
        });
        area.getFoldManager().addPropertyChangeListener(e -> {
            gutter.repaint();
            overview.invalidateMarkers();
            sticky.update(gutter.getWidth());
        });
        area.addPropertyChangeListener(org.fife.ui.rsyntaxtextarea.RSyntaxTextArea.MARK_ALL_OCCURRENCES_CHANGED_PROPERTY,
                e -> overview.invalidateMarkers());
        area.addPropertyChangeListener(org.fife.ui.rsyntaxtextarea.RSyntaxTextArea.MARKED_OCCURRENCES_CHANGED_PROPERTY,
                e -> overview.invalidateMarkers());
        area.addCaretListener(e -> {
            gutter.repaint();
            overview.repaint();
            int line = caretSourceLine();
            caretListener.accept(line);
            if (!viewListeners.isEmpty()) {
                int[] c = caretInfo();
                viewListeners.forEach(l -> l.caretChanged(c[0], c[1], c[2], c[3]));
            }
        });
        area.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                maybeContextMenu(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                maybeContextMenu(e); // Windows reports the popup trigger on release
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                int off = area.viewToModel2D(e.getPoint());
                try {
                    int dl = area.getLineOfOffset(off);
                    Hint h = hintByDisplayLine.get(dl);
                    if (h != null && e.getButton() == MouseEvent.BUTTON1) {
                        hintClick.accept(h);
                    }
                } catch (BadLocationException ignored) {
                    // outside text
                }
            }
        });
        area.setLinkScanningMask(InputEvent.CTRL_DOWN_MASK);
        area.setHyperlinksEnabled(true);
        area.setLinkGenerator(new LinkGenerator() {
            @Override
            public LinkGeneratorResult isLinkAtOffset(org.fife.ui.rsyntaxtextarea.RSyntaxTextArea textArea, int offs) {
                if (links == null) {
                    return null;
                }
                int src = toSourceOffset(offs);
                if (src < 0) {
                    return null;
                }
                int[] r = links.linkAt(src);
                if (r == null) {
                    return null;
                }
                int dispStart = toDisplayOffset(r[0]);
                return new LinkGeneratorResult() {
                    @Override
                    public HyperlinkEvent execute() {
                        SwingUtilities.invokeLater(() -> links.open(src));
                        return null;
                    }

                    @Override
                    public int getSourceOffset() {
                        return dispStart;
                    }
                };
            }
        });
        Theme.bind(this, () -> {
            if (!tinted.isEmpty()) {
                tintLines(tinted); // diff tint follows the theme
            }
            gutter.revalidate();
            gutter.repaint();
            overview.invalidateMarkers();
            sticky.update(gutter.getWidth());
        });
        javax.swing.ToolTipManager.sharedInstance().registerComponent(gutter);
        gutter.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                gutter.clicked(e);
            }
        });
    }

    /** The sticky header spans gutter and code (not minimap or scrollbar), as tall as its pinned lines. */
    private void positionSticky() {
        int w = scroll.getViewport().getX() + scroll.getViewport().getWidth();
        int h = sticky.isVisible() ? sticky.headerHeight() + 6 : 0;
        java.awt.Rectangle want = new java.awt.Rectangle(0, 0, w, h);
        if (!want.equals(sticky.getBounds())) {
            sticky.setBounds(want);
        }
    }

    /** Panes that scroll in step with others (Compare) show no minimap. */
    public void disallowMinimap() {
        minimapAllowed = false;
        applyMinimapPref();
    }

    private void applyMinimapPref() {
        boolean show = minimapAllowed && EditorPrefs.get().showMinimap();
        if (minimap.isVisible() != show) {
            minimap.setVisible(show);
            scroll.revalidate();
        }
        minimap.repaint();
    }

    /** True for a hint line's text ("indent + hint mark + hint"). */
    static boolean isHintText(String line) {
        int i = 0;
        while (i < line.length() && (line.charAt(i) == ' ' || line.charAt(i) == '\t')) {
            i++;
        }
        return i < line.length() && line.charAt(i) == CodeArea.HINT_MARK;
    }

    /** Bookmarks shown in the gutter and on the scrollbar, and what a click in the bookmark column does. */
    /**
     * Original line numbers (the class file's, as stack traces show them) per source line, from
     * the decompiler's line map; drawn in the gutter by the line-number mode. Null clears them.
     */
    public void setOriginalLines(com.javalens.api.decompile.LineMap map) {
        if (map == null || map.isEmpty()) {
            originalLines = null;
            maxOriginal = 0;
        } else {
            int[] arr = map.toArray();
            int[] byLine = new int[arr.length + 1];
            int max = 0;
            for (int i = 0; i < arr.length; i++) {
                byLine[i + 1] = arr[i];
                max = Math.max(max, arr[i]);
            }
            originalLines = byLine;
            maxOriginal = max;
        }
        gutter.revalidate();
        gutter.repaint();
    }

    public boolean hasOriginalLines() {
        return originalLines != null;
    }

    /** Called with the new mode when the user clicks the line numbers to cycle them. */
    public void onLineModeChange(java.util.function.Consumer<String> c) {
        this.lineModeChanged = c;
    }

    public void setBookmarks(java.util.function.IntPredicate bookmarkedSourceLine, IntConsumer toggle) {
        this.bookmarked = bookmarkedSourceLine;
        this.bookmarkToggle = toggle;
        overview.setBookmarkSource(h -> {
            List<Integer> offs = new ArrayList<>();
            for (int l = 1; l <= sourceLineCount(); l++) {
                if (bookmarked.test(l)) {
                    offs.add(toDisplayOffset(sourceLineStart(l)));
                }
            }
            return offs;
        });
        gutter.repaint();
    }

    /** Refreshes bookmark markers after the bookmark set changed. */
    public void bookmarksChanged() {
        overview.invalidateMarkers();
        gutter.repaint();
    }

    /** Opens any collapsed fold hiding {@code displayOffset}, moves the caret there and scrolls to it. */
    public void revealDisplayOffset(int displayOffset, boolean center) {
        reveal(displayOffset);
        area.setCaretPosition(Math.max(0, Math.min(displayOffset, area.getDocument().getLength())));
        try {
            int dl = area.getLineOfOffset(area.getCaretPosition());
            int sl = sourceLineOfDisplayLine(dl);
            scrollToSourceLine(sl > 0 ? sl : caretSourceLine(), center);
        } catch (BadLocationException ignored) {
            // empty
        }
    }

    /** Scrolls display line {@code dl} to the top of the viewport; optionally moves the caret there. */
    void scrollDisplayLineToTop(int dl, boolean caret) {
        try {
            int off = area.getLineStartOffset(dl);
            reveal(off);
            if (caret) {
                area.setCaretPosition(off);
            }
            Rectangle r = area.modelToView2D(off).getBounds();
            scroll.getViewport().setViewPosition(new java.awt.Point(0, Math.max(0, Math.min(r.y,
                    area.getHeight() - scroll.getViewport().getHeight()))));
        } catch (BadLocationException | NullPointerException ignored) {
            // not laid out yet
        }
    }

    /** Opens collapsed folds that hide {@code displayOffset}. */
    private void reveal(int displayOffset) {
        if (area.isCodeFoldingEnabled()) {
            area.getFoldManager().ensureOffsetNotInClosedFold(displayOffset);
        }
    }

    /** Right edge of the line numbers in the gutter (the sticky header aligns its numbers to it). */
    int lineNumberRight() {
        return gutter.getWidth() - Gutter.FOLD_COLUMN - 6;
    }

    public CodeArea area() {
        return area;
    }

    public JScrollPane scrollPane() {
        return scroll;
    }

    /** Follows the link at the caret, as Ctrl+click does; false when there is none. */
    public boolean openLinkAtCaret() {
        int src = toSourceOffset(area.getCaretPosition());
        if (links == null || src < 0 || links.linkAt(src) == null) {
            return false;
        }
        links.open(src);
        return true;
    }

    public void setLinks(Links l) {
        this.links = l;
    }

    public void onCaretLine(IntConsumer l) {
        this.caretListener = l;
    }

    public void addViewListener(ViewListener l) {
        viewListeners.add(l);
    }

    public void removeViewListener(ViewListener l) {
        viewListeners.remove(l);
    }

    public void onHintClick(java.util.function.Consumer<Hint> c) {
        this.hintClick = c;
    }

    public void onContextMenu(ContextMenu m) {
        this.contextMenu = m;
    }

    private void maybeContextMenu(MouseEvent e) {
        if (!e.isPopupTrigger() || contextMenu == null) {
            return;
        }
        int off = area.viewToModel2D(e.getPoint());
        // Right-click outside the selection moves the caret there, like any editor.
        if (off < area.getSelectionStart() || off > area.getSelectionEnd() || area.getSelectionStart() == area.getSelectionEnd()) {
            area.setCaretPosition(off);
        }
        Hint hint = null;
        try {
            hint = hintByDisplayLine.get(area.getLineOfOffset(off));
        } catch (BadLocationException ignored) {
            // outside text
        }
        contextMenu.show(e, toSourceOffset(off), hint);
        e.consume();
    }

    public String source() {
        return source;
    }

    /** The Search results pattern kept marked across content updates (usage hints rewrite the text). */
    private java.util.regex.Pattern searchMarks;

    /** Forgets and clears the Search results marks (the find bar's own search replaces them). */
    public void clearSearchMarks() {
        searchMarks = null;
        area.clearMarkAllHighlights();
    }

    /** Marks every match of {@code p} in the source (replacing earlier marks); returns the count. */
    public int markAll(java.util.regex.Pattern p) {
        searchMarks = p;
        List<org.fife.ui.rsyntaxtextarea.DocumentRange> ranges = new ArrayList<>();
        java.util.regex.Matcher m = p.matcher(source);
        while (m.find() && ranges.size() < 5000) {
            if (m.end() > m.start()) {
                ranges.add(new org.fife.ui.rsyntaxtextarea.DocumentRange(toDisplayOffset(m.start()), toDisplayOffset(m.end())));
            }
        }
        area.clearMarkAllHighlights();
        area.markAll(ranges);
        return ranges.size();
    }

    /** Sets text and hints; keeps the caret on the same source line. */
    public void setContent(String text, List<Hint> hints) {
        List<Hint> sorted = new ArrayList<>(hints);
        sorted.sort((a, b) -> Integer.compare(a.line(), b.line()));
        if (text.equals(source) && sameHintLines(sorted)) {
            if (rewriteHints(sorted)) {
                remark();
                viewListeners.forEach(ViewListener::contentChanged);
            }
            return;
        }
        boolean firstContent = source.isEmpty();
        int keepLine = firstContent ? 1 : caretSourceLine();
        int keepTop = topSourceLine();
        java.util.Set<Integer> collapsed = collapsedSourceLines();
        this.source = text;
        String[] lines = text.split("\n", -1);
        srcLineStart = new int[lines.length + 1];
        for (int i = 0, off = 0; i < lines.length; i++) {
            srcLineStart[i + 1] = off;
            off += lines[i].length() + 1;
        }
        StringBuilder sb = new StringBuilder(text.length() + hints.size() * 40);
        int[] d2s = new int[lines.length + sorted.size()];
        int[] s2d = new int[lines.length + 1];
        hintByDisplayLine.clear();
        int hi = 0;
        int dl = 0;
        for (int i = 0; i < lines.length; i++) {
            int srcLine = i + 1;
            while (hi < sorted.size() && sorted.get(hi).line() == srcLine) {
                Hint h = sorted.get(hi++);
                sb.append(hintLine(lines[i], h)).append('\n');
                hintByDisplayLine.put(dl, h);
                d2s[dl++] = 0;
            }
            sb.append(lines[i]);
            if (i < lines.length - 1) {
                sb.append('\n');
            }
            s2d[srcLine] = dl;
            d2s[dl++] = srcLine;
        }
        displayToSource = Arrays.copyOf(d2s, dl);
        sourceToDisplay = s2d;
        area.setText(sb.toString());
        remark();
        restoreFolds(collapsed, firstContent && EditorPrefs.get().foldImports());
        gutter.revalidate();
        placeCaret(keepLine);
        int seq = ++navSeq;
        SwingUtilities.invokeLater(() -> {
            if (seq == navSeq) {
                scrollInternal(keepTop, false);
            }
        });
        viewListeners.forEach(ViewListener::contentChanged);
    }

    private void remark() {
        if (searchMarks != null) {
            markAll(searchMarks);
        }
    }

    /** A hint line: the declaration's indentation, the hint mark, then the hint text. */
    private static String hintLine(String sourceLine, Hint h) {
        return leadingWhitespace(sourceLine) + CodeArea.HINT_MARK + h.text();
    }

    // ------------------------------------------------------------------ folding

    /** Source lines on which a collapsed fold starts. */
    private java.util.Set<Integer> collapsedSourceLines() {
        java.util.Set<Integer> out = new java.util.HashSet<>();
        if (!area.isCodeFoldingEnabled()) {
            return out;
        }
        org.fife.ui.rsyntaxtextarea.folding.FoldManager fm = area.getFoldManager();
        for (int i = 0; i < fm.getFoldCount(); i++) {
            collectCollapsed(fm.getFold(i), out);
        }
        return out;
    }

    private void collectCollapsed(org.fife.ui.rsyntaxtextarea.folding.Fold f, java.util.Set<Integer> out) {
        if (f.isCollapsed()) {
            int sl = sourceLineOfDisplayLine(f.getStartLine());
            if (sl > 0) {
                out.add(sl);
            }
        }
        for (int i = 0; i < f.getChildCount(); i++) {
            collectCollapsed(f.getChild(i), out);
        }
    }

    /** Re-parses folds now and collapses those that were collapsed before (and the imports when asked). */
    private void restoreFolds(java.util.Set<Integer> collapsedSource, boolean foldImports) {
        if (!area.isCodeFoldingEnabled()) {
            return;
        }
        org.fife.ui.rsyntaxtextarea.folding.FoldManager fm = area.getFoldManager();
        fm.reparse();
        for (int i = 0; i < fm.getFoldCount(); i++) {
            restore(fm.getFold(i), collapsedSource, foldImports);
        }
    }

    private void restore(org.fife.ui.rsyntaxtextarea.folding.Fold f, java.util.Set<Integer> collapsedSource, boolean foldImports) {
        int sl = sourceLineOfDisplayLine(f.getStartLine());
        if (collapsedSource.contains(sl)
                || foldImports && f.getFoldType() == org.fife.ui.rsyntaxtextarea.folding.FoldType.IMPORTS) {
            f.setCollapsed(true);
        }
        for (int i = 0; i < f.getChildCount(); i++) {
            restore(f.getChild(i), collapsedSource, foldImports);
        }
    }

    /** Collapses ({@code true}) or expands every fold. */
    public void foldAll(boolean collapse) {
        if (!area.isCodeFoldingEnabled()) {
            return;
        }
        org.fife.ui.rsyntaxtextarea.folding.FoldManager fm = area.getFoldManager();
        for (int i = 0; i < fm.getFoldCount(); i++) {
            setFoldTree(fm.getFold(i), collapse, collapse ? 1 : Integer.MAX_VALUE);
        }
        area.revalidate();
        area.repaint();
    }

    /** Collapses child folds (members) rather than the outermost type, so a class stays readable. */
    private static void setFoldTree(org.fife.ui.rsyntaxtextarea.folding.Fold f, boolean collapse, int depthToCollapse) {
        for (int i = 0; i < f.getChildCount(); i++) {
            setFoldTree(f.getChild(i), collapse, depthToCollapse - 1);
        }
        if (!collapse) {
            f.setCollapsed(false);
        } else if (depthToCollapse <= 0 || f.getFoldType() != org.fife.ui.rsyntaxtextarea.folding.FoldType.CODE) {
            f.setCollapsed(true);
        }
    }

    /** True when {@code sorted} has hints on exactly the same source lines as the current text. */
    private boolean sameHintLines(List<Hint> sorted) {
        if (sorted.size() != hintByDisplayLine.size()) {
            return false;
        }
        int i = 0;
        for (Hint h : hintByDisplayLine.values()) {
            if (h.line() != sorted.get(i++).line()) {
                return false;
            }
        }
        return true;
    }

    /** Replaces changed hint texts in place; returns whether anything changed. */
    private boolean rewriteHints(List<Hint> sorted) {
        boolean changed = false;
        int i = 0;
        for (Integer dl : new ArrayList<>(hintByDisplayLine.keySet())) {
            Hint now = hintByDisplayLine.get(dl);
            Hint next = sorted.get(i++);
            hintByDisplayLine.put(dl, next);
            if (now.text().equals(next.text())) {
                continue;
            }
            try {
                int s = area.getLineStartOffset(dl);
                int e = area.getLineEndOffset(dl) - 1; // keep the line break
                String srcLine = next.line() < srcLineStart.length ? sourceLineText(next.line()) : "";
                area.getDocument().remove(s, e - s);
                area.getDocument().insertString(s, hintLine(srcLine, next), null);
                changed = true;
            } catch (BadLocationException ignored) {
                // out of range: the next full refresh rebuilds
            }
        }
        if (changed) {
            gutter.repaint();
        }
        return changed;
    }

    private String sourceLineText(int line) {
        int s = srcLineStart[line];
        int e = line + 1 < srcLineStart.length ? srcLineStart[line + 1] - 1 : source.length();
        return source.substring(s, Math.max(s, e));
    }

    private static String leadingWhitespace(String s) {
        int i = 0;
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) {
            i++;
        }
        return s.substring(0, i);
    }

    // ------------------------------------------------------------------ coordinates

    public int displayLineOf(int sourceLine) {
        if (sourceLine < 1) {
            return 0;
        }
        return sourceLine < sourceToDisplay.length ? sourceToDisplay[sourceLine] : Math.max(0, displayToSource.length - 1);
    }

    /** True when display line {@code dl} (0-based) is a hint line. */
    public boolean isHintLine(int dl) {
        return hintByDisplayLine.containsKey(dl);
    }

    /** Source line (1-based) shown on display line {@code dl}, or 0 for a hint line. */
    public int sourceLineOfDisplayLine(int dl) {
        return dl >= 0 && dl < displayToSource.length ? displayToSource[dl] : 0;
    }

    /** Source offset for a display offset, or -1 inside a hint line. */
    public int toSourceOffset(int displayOffset) {
        try {
            int dl = area.getLineOfOffset(displayOffset);
            int sl = dl < displayToSource.length ? displayToSource[dl] : 0;
            if (sl == 0) {
                return -1;
            }
            int col = displayOffset - area.getLineStartOffset(dl);
            return sourceLineStart(sl) + col;
        } catch (BadLocationException e) {
            return -1;
        }
    }

    public int toDisplayOffset(int sourceOffset) {
        int sl = sourceLineOfOffset(sourceOffset);
        int col = sourceOffset - sourceLineStart(sl);
        try {
            return area.getLineStartOffset(displayLineOf(sl)) + col;
        } catch (BadLocationException e) {
            return 0;
        }
    }

    /** Offset in {@link #source()} of the first character of source line {@code line} (1-based). */
    public int sourceLineStart(int line) {
        if (line < 1) {
            return 0;
        }
        return line < srcLineStart.length ? srcLineStart[line] : source.length();
    }

    /** Source line (1-based) containing source offset {@code off}. */
    public int sourceLineOfOffset(int off) {
        int i = Arrays.binarySearch(srcLineStart, 1, srcLineStart.length, Math.max(0, off));
        return i >= 0 ? i : Math.max(1, -i - 2);
    }

    /** [line, column, selectedChars, selectedLines] for the caret and selection, in source terms. */
    public int[] caretInfo() {
        int line = caretSourceLine();
        int column = 1;
        try {
            int dot = area.getCaretPosition();
            column = dot - area.getLineStartOffset(area.getLineOfOffset(dot)) + 1;
        } catch (BadLocationException ignored) {
            // empty
        }
        int chars = 0;
        int breaks = 0;
        int a = area.getSelectionStart();
        int b = area.getSelectionEnd();
        if (b > a) {
            int s = snapToSource(a, true);
            int e = snapToSource(b, false);
            if (e > s) {
                chars = e - s;
                for (int i = s; i < e && i < source.length(); i++) {
                    if (source.charAt(i) == '\n') {
                        breaks++;
                    }
                }
            }
        }
        return new int[]{line, column, chars, breaks};
    }

    /** Source offset for a display offset; inside a hint line, the start of the next source line. */
    private int snapToSource(int displayOffset, boolean start) {
        int s = toSourceOffset(displayOffset);
        if (s >= 0) {
            return s;
        }
        try {
            int dl = area.getLineOfOffset(displayOffset);
            for (int d = dl; d < displayToSource.length; d++) {
                if (displayToSource[d] > 0) {
                    return sourceLineStart(displayToSource[d]);
                }
            }
        } catch (BadLocationException ignored) {
            // empty
        }
        return start ? 0 : source.length();
    }

    public int caretSourceLine() {
        try {
            int dl = area.getLineOfOffset(area.getCaretPosition());
            for (int d = dl; d < displayToSource.length; d++) {
                if (displayToSource[d] > 0) {
                    return displayToSource[d];
                }
            }
        } catch (BadLocationException ignored) {
            // empty
        }
        return 1;
    }

    /** Caret position in source coordinates. */
    public int caretSourceOffset() {
        int s = toSourceOffset(area.getCaretPosition());
        return Math.max(0, s);
    }

    public int topSourceLine() {
        if (displayToSource.length == 0) {
            return 1;
        }
        int off = area.viewToModel2D(scroll.getViewport().getViewPosition());
        try {
            int dl = area.getLineOfOffset(off);
            for (int d = dl; d < displayToSource.length; d++) {
                if (displayToSource[d] > 0) {
                    return displayToSource[d];
                }
            }
        } catch (BadLocationException ignored) {
            // empty
        }
        return 1;
    }

    /** Places the caret on a source line and selects nothing. */
    public void setCaretSourceLine(int line, boolean center) {
        placeCaret(line);
        if (center) {
            scrollToSourceLine(line, true);
        }
    }

    /** Places the caret at a 1-based source line and column. */
    public void setCaret(int line, int column, boolean center) {
        int l = Math.max(1, Math.min(line, sourceLineCount()));
        int off = Math.min(sourceLineStart(l) + Math.max(0, column - 1), sourceLineStart(l) + sourceLineText(l).length());
        reveal(toDisplayOffset(off));
        area.setCaretPosition(toDisplayOffset(off));
        if (center) {
            scrollToSourceLine(l, true);
        }
    }

    private void placeCaret(int line) {
        try {
            int dl = displayLineOf(Math.max(1, line));
            int off = area.getLineStartOffset(dl) + leadingWhitespace(lineText(dl)).length();
            reveal(off);
            area.setCaretPosition(off);
        } catch (BadLocationException | IllegalArgumentException ignored) {
            // out of range
        }
    }

    /** Selects [start, end) in source coordinates and scrolls it to the middle. */
    public void select(int sourceStart, int sourceEnd) {
        int s = toDisplayOffset(sourceStart);
        int e = toDisplayOffset(sourceEnd);
        reveal(s);
        area.select(s, e);
        scrollToSourceLine(sourceLineOfOffset(sourceStart), true);
    }

    public void scrollToSourceLine(int line, boolean center) {
        int seq = ++navSeq;
        scrollInternal(line, center);
        // Layout may change once the text is shown; settle again on the next event.
        SwingUtilities.invokeLater(() -> {
            if (seq == navSeq) {
                scrollInternal(line, center);
            }
        });
    }

    private void scrollInternal(int line, boolean center) {
        try {
            int dl = displayLineOf(Math.max(1, line));
            reveal(area.getLineStartOffset(dl));
            Rectangle r = area.modelToView2D(area.getLineStartOffset(dl)).getBounds();
            int viewH = scroll.getViewport().getHeight();
            int y = center ? Math.max(0, r.y - viewH / 3) : r.y - (dl > 0 && hintByDisplayLine.containsKey(dl - 1) ? r.height : 0);
            scroll.getViewport().setViewPosition(new java.awt.Point(0, Math.max(0, Math.min(y,
                    area.getHeight() - viewH))));
        } catch (BadLocationException | NullPointerException ignored) {
            // not laid out yet
        }
    }

    /** Sets the top visible source line exactly (for synced scrolling). */
    public void setTopSourceLine(int line) {
        try {
            int dl = displayLineOf(Math.max(1, line));
            Rectangle r = area.modelToView2D(area.getLineStartOffset(dl)).getBounds();
            scroll.getViewport().setViewPosition(new java.awt.Point(scroll.getViewport().getViewPosition().x,
                    Math.max(0, Math.min(r.y, Math.max(0, area.getHeight() - scroll.getViewport().getHeight())))));
        } catch (BadLocationException | NullPointerException ignored) {
            // not laid out yet
        }
    }

    private String lineText(int displayLine) throws BadLocationException {
        int s = area.getLineStartOffset(displayLine);
        int e = area.getLineEndOffset(displayLine);
        return area.getText(s, e - s);
    }

    /** Source lines tinted as differences; re-tinted with the new theme's colour on a theme switch. */
    private final java.util.List<Integer> tinted = new java.util.ArrayList<>();

    /** Tints whole source lines as differences (compare view), in the theme's diff colour. */
    public void tintLines(java.util.Collection<Integer> sourceLines) {
        java.util.List<Integer> lines = new java.util.ArrayList<>(sourceLines);
        tinted.clear();
        tinted.addAll(lines);
        area.removeAllLineHighlights();
        overview.invalidateMarkers();
        java.awt.Color color = Theme.p().diffBg();
        for (int l : lines) {
            try {
                area.addLineHighlight(displayLineOf(l), color);
            } catch (BadLocationException ignored) {
                // out of range
            }
        }
    }

    /** Source lines currently tinted as differences. */
    public List<Integer> tintedLines() {
        return List.copyOf(tinted);
    }

    public int sourceLineCount() {
        return sourceToDisplay.length - 1;
    }

    /**
     * The gutter: bookmark column, source line numbers (hint rows stay blank) and fold arrows.
     * Lines inside collapsed folds are skipped.
     */
    private final class Gutter extends JComponent {
        static final int BOOKMARK_COLUMN = 16;
        static final int FOLD_COLUMN = 16;

        @Override
        public Dimension getPreferredSize() {
            FontMetrics fm = getFontMetrics(Theme.codeFont());
            int digits = Math.max(3, String.valueOf(Math.max(1, sourceToDisplay.length - 1)).length());
            int numbers = showDecompiledNumbers() ? fm.charWidth('0') * digits + 6 : 0;
            return new Dimension(BOOKMARK_COLUMN + numbers + originalWidth(fm) + FOLD_COLUMN + 4, area.getPreferredSize().height);
        }

        private com.javalens.ui.common.editor.EditorPrefs numbersMode() {
            return EditorPrefs.get();
        }

        /** Decompiled numbers show unless the mode is "original" and there are original lines to show instead. */
        private boolean showDecompiledNumbers() {
            return numbersMode().showDecompiled() || originalLines == null;
        }

        /** Width of the original-line column, 0 when hidden or when there is no line map. */
        private int originalWidth(FontMetrics fm) {
            if (originalLines == null || !numbersMode().showOriginal()) {
                return 0;
            }
            return fm.charWidth('0') * Math.max(3, String.valueOf(maxOriginal).length()) + 10;
        }

        /** Display line at gutter y, or -1. */
        private int lineAt(int y) {
            try {
                return area.getLineOfOffset(area.viewToModel2D(new java.awt.Point(0, y)));
            } catch (BadLocationException e) {
                return -1;
            }
        }

        void clicked(MouseEvent e) {
            int dl = lineAt(e.getY());
            if (dl < 0 || !SwingUtilities.isLeftMouseButton(e)) {
                return;
            }
            if (e.getX() >= getWidth() - FOLD_COLUMN - 4 && area.isCodeFoldingEnabled()) {
                org.fife.ui.rsyntaxtextarea.folding.Fold f = area.getFoldManager().getFoldForLine(dl);
                if (f != null) {
                    f.toggleCollapsedState();
                    area.revalidate();
                    area.repaint();
                    revalidate();
                    repaint();
                }
            } else if (e.getX() < BOOKMARK_COLUMN && bookmarkToggle != null) {
                int sl = sourceLineOfDisplayLine(dl);
                if (sl > 0) {
                    bookmarkToggle.accept(sl);
                }
            } else if (originalLines != null && lineModeChanged != null) {
                // Clicking the numbers cycles: both → decompiled → original.
                lineModeChanged.accept(com.javalens.ui.common.editor.EditorPrefs.nextLineNumberMode(EditorPrefs.get().lineNumbers()));
            }
        }

        @Override
        public String getToolTipText(MouseEvent e) {
            if (originalLines == null || e.getX() < BOOKMARK_COLUMN || e.getX() >= getWidth() - FOLD_COLUMN - 4) {
                return null;
            }
            int sl = sourceLineOfDisplayLine(lineAt(e.getY()));
            int orig = sl > 0 && sl < originalLines.length ? originalLines[sl] : 0;
            String mode = switch (EditorPrefs.get().lineNumbers()) {
                case "decompiled" -> "decompiled";
                case "original" -> "original";
                default -> "original (dim) and decompiled";
            };
            return "<html>Line " + sl + (orig > 0 ? " · original line " + orig : "") + "<br>Showing " + mode
                    + " line numbers · click to switch</html>";
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setColor(Theme.p().editorBg());
            Rectangle clip = g.getClipBounds();
            g2.fillRect(clip.x, clip.y, clip.width, clip.height);
            g2.setFont(Theme.codeFont());
            FontMetrics fm = g2.getFontMetrics();
            int caretDl = -1;
            try {
                caretDl = area.getLineOfOffset(area.getCaretPosition());
            } catch (BadLocationException ignored) {
                // empty
            }
            boolean folding = area.isCodeFoldingEnabled();
            org.fife.ui.rsyntaxtextarea.folding.FoldManager fm2 = area.getFoldManager();
            javax.swing.Icon open = com.javalens.ui.icons.Icons.get("chevron-down", 12, com.javalens.ui.icons.Icons.Tone.MUTED);
            javax.swing.Icon closed = com.javalens.ui.icons.Icons.get("chevron-right", 12, com.javalens.ui.icons.Icons.Tone.NORMAL);
            javax.swing.Icon mark = com.javalens.ui.icons.Icons.get("bookmark", 12, com.javalens.ui.icons.Icons.Tone.ACTIVE);
            int numberRight = getWidth() - FOLD_COLUMN - 6;
            boolean showDecompiled = showDecompiledNumbers();
            int origWidth = originalWidth(fm);
            int origRight = BOOKMARK_COLUMN + origWidth - 6;
            int first = lineAt(clip.y);
            int last = lineAt(clip.y + clip.height);
            try {
                for (int dl = Math.max(0, first); dl <= last && dl < displayToSource.length; dl++) {
                    if (folding && fm2.isLineHidden(dl)) {
                        continue;
                    }
                    Rectangle r = area.modelToView2D(area.getLineStartOffset(dl)).getBounds();
                    int sl = displayToSource[dl];
                    if (sl > 0) {
                        int baseline = r.y + fm.getAscent() + (r.height - fm.getHeight()) / 2;
                        if (showDecompiled) {
                            String s = String.valueOf(sl);
                            g2.setColor(dl == caretDl ? Theme.p().synLineNumberCurrent() : Theme.p().synLineNumber());
                            g2.drawString(s, numberRight - fm.stringWidth(s), baseline);
                        }
                        int orig = origWidth > 0 && sl < originalLines.length ? originalLines[sl] : 0;
                        if (orig > 0) {
                            // Original lines: dim, in their own column (or the only column).
                            String o = String.valueOf(orig);
                            g2.setColor(showDecompiled ? Theme.p().textFaint()
                                    : dl == caretDl ? Theme.p().synLineNumberCurrent() : Theme.p().link());
                            g2.drawString(o, origRight - fm.stringWidth(o), baseline);
                        }
                        if (bookmarked.test(sl)) {
                            mark.paintIcon(this, g2, 2, r.y + (r.height - 12) / 2);
                        }
                    }
                    if (folding && fm2.isFoldStartLine(dl)) {
                        org.fife.ui.rsyntaxtextarea.folding.Fold f = fm2.getFoldForLine(dl);
                        if (f != null && !f.isOnSingleLine()) {
                            (f.isCollapsed() ? closed : open).paintIcon(this, g2, getWidth() - FOLD_COLUMN, r.y + (r.height - 12) / 2);
                        }
                    }
                }
            } catch (BadLocationException ignored) {
                // empty
            }
            g2.dispose();
        }
    }
}
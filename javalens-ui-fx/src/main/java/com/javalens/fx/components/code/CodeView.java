package com.javalens.fx.components.code;

import com.javalens.fx.components.Menus;
import com.javalens.fx.components.Tips;
import com.javalens.ui.common.text.CodeDocument;
import com.javalens.ui.common.text.Fold;
import com.javalens.ui.common.text.LineIndex;
import com.javalens.ui.common.text.TextFinder;
import com.javalens.ui.common.text.TextTools;
import javafx.animation.PauseTransition;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.geometry.Orientation;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Cursor;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollBar;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Region;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

/**
 * Shows code, read-only. It paints only the rows on screen, so a class with 250,000 lines opens and
 * scrolls like a small one. RichTextFX was tried first: that class took 10 s to open and 340 MB.
 */
public final class CodeView extends Region {
    static final double PAD = 8;
    static final double MARK_COLUMN = 18;
    static final double FOLD_COLUMN = 16;
    private static final String FAMILY = "JetBrains Mono";
    private static final double BAR = MarkerBar.WIDTH;
    private static final int WHEEL_ROWS = 3;
    /** Moving through the text with the arrow keys shouldn't search it at every step. */
    private static final int MARKS_MS = 150;
    private static final int[] NONE = new int[0];
    private static final TextFinder.Matches NO_MATCHES = new TextFinder.Matches(NONE, NONE, false);
    /** Narrower than this, the text needs the room more than the minimap does. */
    private static final double LEAST_FOR_MINIMAP = 480;

    /**
     * A line JavaLens adds above a member.
     *
     * @param line line below it (0-based)
     * @param text what it says
     */
    public record Hint(int line, String text) {
    }

    /** A click on a line above a member. */
    public interface HintClick {
        /** @param index of the hint in the list given to {@link #setHints} */
        void clicked(int index, boolean ctrl);
    }

    /** What is at the top edge, to come back to the same picture: a line and how far it is scrolled out, in rows. */
    public record Scroll(int line, double within) {
    }

    final Canvas canvas = new Canvas();
    private final MarkerBar overview = new MarkerBar();
    private final ScrollBar vertical = overview.bar();
    private final ScrollBar horizontal = new ScrollBar();
    /** Lies over the painted gutter and gives it a pointer, a tooltip and clicks. */
    private final Region gutter = new Region();
    private final Minimap minimap = new Minimap(this::centerRow);
    private final CodePainter painter = new CodePainter(this);
    private final CodeInput input;
    private final PauseTransition marksDue = new PauseTransition(Duration.millis(MARKS_MS));

    final TextGrid grid = new TextGrid();
    CodeColors colors;
    CodeOptions options = CodeOptions.PLAIN;
    double scale = 1;
    double scrollY;
    double scrollX;
    int caret;
    int anchor;
    int linkStart = -1;
    int linkEnd = -1;
    TextFinder.Matches matches = NO_MATCHES;
    int currentMatch = -1;
    int[] occurrences = NONE;
    int occurrenceLength;
    int[] brackets;
    BitSet bookmarks = new BitSet();
    BitSet differences = new BitSet();
    int hoverRow = -1;
    int hoverPinned = -1;
    int hoverHint = -1;
    List<Integer> pinned = List.of();

    IntConsumer onBookmark;
    IntConsumer onLinkHover;
    IntConsumer onLink;
    IntConsumer onRest;
    HintClick onHint;
    Runnable onAway;
    Supplier<List<MenuItem>> menu;
    private Supplier<List<MenuItem>> gutterMenu;
    private Runnable onNumbers;
    private IntConsumer onZoom;
    private Runnable onCaret;
    private Runnable onScroll;
    private double fontSize = 13;
    /** Scrolling is only possible once the view has a size; until then the wish is kept here. */
    private Runnable wish;

    public CodeView(CodeColors colors) {
        this.colors = colors;
        getStyleClass().add("code-view");
        setAccessibleRole(AccessibleRole.TEXT_AREA);
        horizontal.setOrientation(Orientation.HORIZONTAL);
        getChildren().addAll(canvas, gutter, minimap, overview, horizontal);
        vertical.valueProperty().addListener((o, a, b) -> {
            scrollY = b.doubleValue();
            requestLayout();
            if (onScroll != null) {
                onScroll.run();
            }
        });
        horizontal.valueProperty().addListener((o, a, b) -> {
            scrollX = b.doubleValue();
            requestLayout();
        });
        addEventHandler(ScrollEvent.SCROLL, this::wheel);
        gutter.setOnMouseMoved(e -> hoverGutter(e.getX(), e.getY()));
        gutter.setOnMouseExited(e -> hoverGutter(-1, -1));
        gutter.setOnMousePressed(this::pressGutter);
        gutter.setOnContextMenuRequested(e -> {
            if (gutterMenu != null) {
                Menus.context(gutterMenu.get()).show(this, e.getScreenX(), e.getScreenY());
            }
            e.consume();
        });
        setFocusTraversable(true);
        canvas.setCursor(Cursor.TEXT);
        input = new CodeInput(this);
        marksDue.setOnFinished(e -> markAround());
        font();
    }

    // ------------------------------------------------------------------ content

    /** Replaces the text. Position, hints, matches and folds start fresh. */
    public void setDocument(CodeDocument d) {
        grid.show(d);
        bookmarks = new BitSet();
        differences = new BitSet();
        matches = NO_MATCHES;
        currentMatch = -1;
        caret = anchor = 0;
        linkStart = linkEnd = -1;
        scrollTo(0, 0);
        moved();
        markers();
    }

    /** The same text with more known about it (all colours, folds): keeps everything where it is. */
    public void refine(CodeDocument d) {
        if (d.text() != grid.doc.text()) {
            throw new IllegalArgumentException("Not the text being shown");
        }
        grid.doc = d;
        grid.closed = new BitSet();
        rebuildRows();
        markAround();
    }

    public CodeDocument document() {
        return grid.doc;
    }

    /** Lines above members ("3 usages"), ordered by line. The code under the top edge stays put. */
    public void setHints(List<Hint> list) {
        grid.hints = List.copyOf(list);
        hoverHint = -1;
        rebuildRows();
    }

    /** Bookmarked lines, 0-based. */
    public void setBookmarks(BitSet lines) {
        bookmarks = (BitSet) lines.clone();
        markers();
        requestLayout();
    }

    /** Lines that are not the same as in the text beside this one, 0-based. */
    public void setDifferences(BitSet lines) {
        differences = (BitSet) lines.clone();
        markers();
        requestLayout();
    }

    public void setColors(CodeColors c) {
        colors = c;
        overview.paint();
        requestLayout();
    }

    public void setOptions(CodeOptions o) {
        boolean open = options.folding() && !o.folding() && !grid.closed.isEmpty();
        options = o;
        if (open) {
            foldAll(false);
        }
        scrollTo(scrollY, scrollX); // the gutter may have another width
    }

    public CodeOptions options() {
        return options;
    }

    public void setFontSize(double size) {
        Scroll at = scroll();
        fontSize = size;
        grid.font = null;
        font();
        scrollTo(at);
    }

    public double fontSize() {
        return fontSize;
    }

    // ------------------------------------------------------------------ who listens

    /** Called with the line (0-based) whose bookmark was clicked in the gutter. Without it there is no bookmark column. */
    public void setOnBookmark(IntConsumer c) {
        onBookmark = c;
    }

    /** Called with the offset under the pointer while Ctrl is held, -1 when that ends. Answer with {@link #setLink}. */
    public void setOnLinkHover(IntConsumer c) {
        onLinkHover = c;
    }

    /** Ctrl+click at an offset. */
    public void setOnLink(IntConsumer c) {
        onLink = c;
    }

    /** Without it the lines above members are only text. */
    public void setOnHint(HintClick c) {
        onHint = c;
    }

    /** The pointer rests over a character for {@link CodeOptions#restMs}. */
    public void setOnRest(IntConsumer c) {
        onRest = c;
    }

    /** A key, click, scroll or the pointer leaving: what was shown for the resting pointer goes away. */
    public void setOnAway(Runnable r) {
        onAway = r;
    }

    /** The menu for the caret or selection. */
    public void setMenu(Supplier<List<MenuItem>> m) {
        menu = m;
    }

    public void setGutterMenu(Supplier<List<MenuItem>> m) {
        gutterMenu = m;
    }

    /** A click on the line numbers. */
    public void setOnNumbers(Runnable r) {
        onNumbers = r;
    }

    /** Ctrl+wheel: called with 1 or -1. */
    public void setOnZoomStep(IntConsumer c) {
        onZoom = c;
    }

    /** The caret or the selection changed. */
    public void setOnCaret(Runnable r) {
        onCaret = r;
    }

    // ------------------------------------------------------------------ caret and selection

    public int caret() {
        return caret;
    }

    /** 0-based. */
    public int caretLine() {
        return grid.doc.lines().lineOf(caret);
    }

    public boolean hasSelection() {
        return caret != anchor;
    }

    public int selectionStart() {
        return Math.min(caret, anchor);
    }

    public int selectionEnd() {
        return Math.max(caret, anchor);
    }

    public String selectedText() {
        return grid.doc.text().substring(selectionStart(), selectionEnd());
    }

    public void selectAll() {
        anchor = 0;
        caret = grid.doc.text().length();
        moved(); // the view stays where it is
    }

    /** Copies the selection, or the whole line when nothing is selected. */
    public void copy() {
        String text = hasSelection() ? selectedText() : grid.doc.lines().line(caretLine()) + "\n";
        ClipboardContent c = new ClipboardContent();
        c.putString(text);
        Clipboard.getSystemClipboard().setContent(c);
    }

    void setSelection(int from, int to) {
        anchor = limit(from);
        caret = limit(to);
        moved();
    }

    /** Puts the caret somewhere and shows it. */
    void caretTo(int offset, boolean keepAnchor) {
        caret = limit(offset);
        if (!keepAnchor) {
            anchor = caret;
        }
        moved();
        reveal(caret, false);
    }

    private int limit(int offset) {
        return Math.max(0, Math.min(grid.doc.text().length(), offset));
    }

    /** Selects a range and shows it; far away it lands in the upper third, where the eye looks. */
    public void select(int from, int to) {
        setSelection(from, to);
        reveal(selectionStart(), true);
    }

    /**
     * Goes to a place given by line and column, both 0-based.
     *
     * @param always bring it to the upper third even when it is on screen
     */
    public void goTo(int line, int column, boolean always) {
        LineIndex li = grid.doc.lines();
        int l = Math.max(0, Math.min(li.lines() - 1, line));
        caret = anchor = Math.min(li.end(l), li.start(l) + Math.max(0, column));
        moved();
        if (always) {
            show(l);
            settle(() -> {
                double right = grid.xOf(l, caret) + PAD + 4 * grid.font.charWidth;
                scrollTo(grid.rows.row(l) * font().rowHeight - viewHeight() / 3, Math.max(0, right - viewWidth()));
            });
        } else {
            reveal(caret, true);
        }
    }

    private void moved() {
        occurrences = NONE;
        brackets = null;
        marksDue.playFromStart();
        requestLayout();
        notifyAccessibleAttributeChanged(AccessibleAttribute.SELECTION_START);
        notifyAccessibleAttributeChanged(AccessibleAttribute.SELECTION_END);
        if (onCaret != null) {
            onCaret.run();
        }
    }

    /** Marks the bracket pair and the same name elsewhere. */
    private void markAround() {
        brackets = options.bracketPairs() ? TextTools.brackets(grid.doc, caret) : null;
        int[] word = TextTools.wordAt(grid.doc.text(), caret);
        boolean fits = !hasSelection() || word != null && selectionStart() >= word[0] && selectionEnd() <= word[1];
        occurrences = fits ? TextTools.occurrences(grid.doc, caret) : NONE;
        occurrenceLength = word == null ? 0 : word[1] - word[0];
        markers();
        requestLayout();
    }

    void toMatchingBracket(boolean select) {
        int[] pair = TextTools.brackets(grid.doc, caret);
        if (pair != null) {
            // Keeps to the same side of the bracket, so pressing it again returns.
            caretTo(pair[1] + (caret > pair[0] ? 1 : 0), select);
        }
    }

    /** Underlines a range as a link; an empty range clears it. */
    public void setLink(int start, int end) {
        if (start != linkStart || end != linkEnd) {
            linkStart = start;
            linkEnd = end;
            canvas.setCursor(end > start ? Cursor.HAND : Cursor.TEXT);
            requestLayout();
        }
    }

    // ------------------------------------------------------------------ matches

    /** Marks matches. {@code current} is framed; -1 for none. */
    public void setMatches(TextFinder.Matches m, int current) {
        matches = m;
        currentMatch = current;
        markers();
        requestLayout();
    }

    public void clearMatches() {
        setMatches(NO_MATCHES, -1);
    }

    // ------------------------------------------------------------------ folding

    /** Collapses everything inside the outermost type, or opens everything. */
    public void foldAll(boolean fold) {
        grid.closed = new BitSet();
        if (fold && options.folding()) {
            for (int i = 0; i < grid.doc.folds().size(); i++) {
                Fold f = grid.doc.folds().get(i);
                if (f.depth() > 0 || f.kind() != Fold.Kind.BLOCK) {
                    grid.closed.set(i); // the outermost type stays open
                }
            }
        }
        folded();
    }

    public void foldImports() {
        for (int i = 0; i < grid.doc.folds().size() && options.folding(); i++) {
            if (grid.doc.folds().get(i).kind() == Fold.Kind.IMPORTS) {
                grid.closed.set(i);
            }
        }
        folded();
    }

    public BitSet closedFolds() {
        return (BitSet) grid.closed.clone();
    }

    public void setClosedFolds(BitSet closed) {
        grid.closed = (BitSet) closed.clone();
        folded();
    }

    public void toggleFold(int line) {
        int i = options.folding() ? grid.foldAt(line) : -1;
        if (i >= 0) {
            grid.closed.flip(i);
            folded();
        }
    }

    void foldAtCaret(boolean close) {
        int i = options.folding() ? TextTools.foldAround(grid.doc, caretLine()) : -1;
        if (i >= 0 && grid.closed.get(i) != close) {
            grid.closed.set(i, close);
            folded();
        }
    }

    /** A caret that is hidden now moves to the line that stands for its block. */
    private void folded() {
        rebuildRows();
        int line = caretLine();
        if (!grid.rows.isVisible(line)) {
            caret = anchor = grid.doc.lines().end(grid.rows.line(grid.rows.row(line)));
            moved();
        }
    }

    private void rebuildRows() {
        Scroll at = scroll();
        grid.rebuild();
        if (scrollY > 0) {
            scrollTo(at);
        } else {
            scrollTo(0, scrollX);
        }
        markers();
    }

    // ------------------------------------------------------------------ position

    public int rowCount() {
        return grid.rows.rows();
    }

    public void scrollToRow(int row) {
        scrollTo(row * font().rowHeight, scrollX);
    }

    private void centerRow(double row) {
        scrollTo(row * grid.font.rowHeight - viewHeight() / 2, scrollX);
    }

    void scrollBy(double dy, double dx) {
        scrollTo(scrollY + dy, scrollX + dx);
    }

    public Scroll scroll() {
        int line = grid.rows.line(topRow());
        return new Scroll(line, scrollY / font().rowHeight - grid.rows.row(line));
    }

    public void scrollTo(Scroll s) {
        settle(() -> scrollTo((grid.rows.row(s.line()) + s.within()) * font().rowHeight, scrollX));
    }

    /** Called when the text has moved up or down, also when the program did it. */
    public void setOnScroll(Runnable r) {
        onScroll = r;
    }

    /** How far below the top edge a line starts; negative above it. */
    public double topOf(int line) {
        return grid.rows.row(line) * font().rowHeight - scrollY;
    }

    /** The line at a distance from the top edge. */
    public int lineAt(double y) {
        return grid.rows.line(Math.max(0, Math.min(grid.rows.rows() - 1, (int) ((scrollY + y) / font().rowHeight))));
    }

    /** Scrolls until a line starts that far below the top edge, or as close to it as the text allows. */
    public void scrollSoThat(int line, double top) {
        settle(() -> scrollTo(grid.rows.row(line) * font().rowHeight - top, scrollX));
    }

    private void settle(Runnable scroll) {
        wish = getHeight() > 0 ? null : scroll;
        scroll.run();
    }

    int topRow() {
        return (int) (scrollY / font().rowHeight + 1e-6);
    }

    int visibleRows() {
        return (int) (viewHeight() / font().rowHeight);
    }

    /** Opens the folds that hide a line. */
    private void show(int line) {
        if (TextTools.unfold(grid.doc, grid.closed, line)) {
            rebuildRows();
        }
    }

    /** Scrolls as little as needed to show an offset; when it is far away and {@code jump}, to the upper third. */
    private void reveal(int offset, boolean jump) {
        int line = grid.doc.lines().lineOf(offset);
        show(line);
        settle(() -> {
            double h = font().rowHeight;
            double top = grid.rows.row(line) * h;
            double bottom = scrollY + viewHeight() - (contentWidth() > viewWidth() ? BAR : 0);
            double y = scrollY;
            if (top < y || top + h > bottom) {
                boolean far = jump || top < y - viewHeight() || top > y + 2 * viewHeight();
                y = far ? top - viewHeight() / 3 : top < y ? top : y + top + h - bottom;
            }
            double x = grid.xOf(line, offset);
            double sx = scrollX;
            double margin = 4 * grid.font.charWidth;
            if (x < sx) {
                sx = x < viewWidth() / 2 ? 0 : x - margin;
            } else if (x + PAD + margin > sx + viewWidth()) {
                sx = x + PAD + margin - viewWidth();
            }
            scrollTo(y, sx);
            uncover(line);
        });
    }

    /** The pinned lines may lie over the place just shown; how many there are is known only now. */
    private void uncover(int line) {
        double h = grid.font.rowHeight;
        for (int i = 0; i < 3; i++) {
            pin();
            double over = scrollY + pinned.size() * h - grid.rows.row(line) * h;
            if (over <= 0 || scrollY == 0) {
                return;
            }
            scrollTo(scrollY - over, scrollX);
        }
    }

    private void pin() {
        pinned = options.stickyLines() > 0 && scrollY > 0
                ? TextTools.pinned(grid.doc, grid.rows, topRow(), Math.min(options.stickyLines(), Math.max(0, visibleRows() / 3))) : List.of();
    }

    private void scrollTo(double y, double x) {
        double below = contentWidth() > viewWidth() ? BAR : 0; // the last line must not end up behind the bar
        double maxY = Math.max(0, grid.rows.rows() * font().rowHeight + below - viewHeight());
        double maxX = Math.max(0, contentWidth() - viewWidth());
        scrollY = Math.max(0, Math.min(maxY, y));
        scrollX = Math.max(0, Math.min(maxX, x));
        vertical.setMax(maxY);
        vertical.setVisibleAmount(maxY * viewHeight() / Math.max(1, grid.rows.rows() * grid.font.rowHeight));
        vertical.setValue(scrollY);
        horizontal.setMax(maxX);
        horizontal.setVisibleAmount(maxX * viewWidth() / Math.max(1, contentWidth()));
        horizontal.setValue(scrollX);
        requestLayout();
    }

    private double viewHeight() {
        return Math.max(font().rowHeight, getHeight());
    }

    double viewWidth() {
        return Math.max(50, getWidth() - gutterWidth() - minimapWidth() - BAR);
    }

    private double minimapWidth() {
        return options.minimap() && getWidth() >= LEAST_FOR_MINIMAP ? Minimap.WIDTH : 0;
    }

    private double contentWidth() {
        return PAD + (grid.columns + 4) * font().charWidth;
    }

    /** Offset in the text under a point; the nearest one when the point is beside the text. */
    public int offsetAt(double x, double y) {
        int row = Math.max(0, Math.min(grid.rows.rows() - 1, (int) Math.floor((y + scrollY) / font().rowHeight)));
        return grid.offsetAt(grid.rows.line(row), x - gutterWidth() - PAD + scrollX);
    }

    /** Offset of the character under a point, or -1 when there is none. */
    int offsetUnder(double x, double y) {
        int row = (int) Math.floor((y + scrollY) / font().rowHeight);
        double at = x - gutterWidth() - PAD + scrollX;
        if (row < 0 || row >= grid.rows.rows() || grid.rows.isHint(row) || at < 0 || x > gutterWidth() + viewWidth()) {
            return -1;
        }
        int line = grid.rows.line(row);
        int near = grid.offsetAt(line, at);
        int found = near > grid.doc.lines().start(line) && grid.xOf(line, near) > at ? near - 1 : near;
        return found < grid.doc.lines().end(line) ? found : -1;
    }

    /** The hint whose text is under a point, or -1. */
    int hintAt(double x, double y) {
        int row = (int) Math.floor((y + scrollY) / font().rowHeight);
        if (onHint == null || row < 0 || row >= grid.rows.rows() || !grid.rows.isHint(row) || x > gutterWidth() + viewWidth()) {
            return -1;
        }
        CodeView.Hint h = grid.hints.get(grid.rows.hint(row));
        double at = x - gutterWidth() - PAD + scrollX - grid.indentWidth(h.line());
        return at >= 0 && at <= h.text().length() * font().charWidth ? grid.rows.hint(row) : -1;
    }

    void hoverHint(int index) {
        if (index != hoverHint) {
            hoverHint = index;
            requestLayout();
        }
    }

    /** Where a hint is on the screen, or null when it can't be seen. */
    public Bounds boundsOfHint(int index) {
        CodeView.Hint h = grid.hints.get(index);
        int row = grid.rows.row(h.line()) - 1;
        double y = row * font().rowHeight - scrollY;
        return getScene() == null || y + font().rowHeight <= 0 || y >= getHeight() ? null
                : localToScreen(new BoundingBox(gutterWidth() + PAD + grid.indentWidth(h.line()) - scrollX, y, h.text().length() * font().charWidth, font().rowHeight));
    }

    /** Where a character is on the screen, for a card or menu beside it; null when it isn't visible. */
    public Bounds boundsOf(int offset) {
        Bounds b = localBoundsOf(offset);
        return b == null || getScene() == null ? null : localToScreen(b);
    }

    Bounds localBoundsOf(int offset) {
        int line = grid.doc.lines().lineOf(offset);
        double y = grid.rows.row(line) * font().rowHeight - scrollY;
        double x = gutterWidth() + PAD + grid.xOf(line, offset) - scrollX;
        return y + grid.font.rowHeight <= 0 || y >= getHeight() ? null
                : new BoundingBox(Math.max(gutterWidth(), Math.min(x, getWidth())), y, grid.font.charWidth, grid.font.rowHeight);
    }

    // ------------------------------------------------------------------ gutter and markers

    private int digits() {
        return Math.max(3, String.valueOf(grid.doc.lines().lines()).length());
    }

    boolean showsOriginal() {
        return grid.doc.originalLines().length > 0 && options.numbers().original();
    }

    boolean showsDecompiled() {
        return options.numbers().decompiled() || grid.doc.originalLines().length == 0;
    }

    double gutterWidth() {
        return snap(MARK_COLUMN + numberColumn() * (showsOriginal() && showsDecompiled() ? 2 : 1) + FOLD_COLUMN + 4);
    }

    double numberColumn() {
        return digits() * font().charWidth + 12;
    }

    int originalOf(int line) {
        return line < grid.doc.originalLines().length ? grid.doc.originalLines()[line] : 0;
    }

    private int rowAt(double y) {
        int row = (int) ((y + scrollY) / font().rowHeight);
        return y < 0 || row >= grid.rows.rows() || grid.rows.isHint(row) ? -1 : row;
    }

    /** The line pinned at a height, or -1. */
    int pinnedAt(double y) {
        int i = (int) Math.floor(y / font().rowHeight);
        return i >= 0 && i < pinned.size() ? pinned.get(i) : -1;
    }

    void hoverPinned(int index) {
        if (index != hoverPinned) {
            hoverPinned = index;
            requestLayout();
        }
    }

    private void hoverGutter(double x, double y) {
        int over = x < 0 ? -1 : pinnedAt(y);
        int row = x < 0 || over >= 0 ? -1 : rowAt(y);
        String tip = null;
        boolean acts = over >= 0;
        if (row >= 0) {
            int line = grid.rows.line(row);
            if (x < MARK_COLUMN) {
                acts = onBookmark != null;
                tip = !acts ? null : bookmarks.get(line) ? "Remove bookmark" : "Add bookmark";
            } else if (x >= gutterWidth() - FOLD_COLUMN - 4) {
                int fold = options.folding() ? grid.foldAt(line) : -1;
                acts = fold >= 0;
                tip = !acts ? null : grid.closed.get(fold) ? "Expand" : "Collapse";
            } else {
                int original = originalOf(line);
                acts = onNumbers != null && grid.doc.originalLines().length > 0;
                tip = "Line " + (line + 1) + (original > 0 ? ", original line " + original : "") + (acts ? ". Click for other numbers" : "");
            }
        }
        gutter.setCursor(acts ? Cursor.HAND : Cursor.DEFAULT);
        if (tip == null || !tip.equals(Tips.text(gutter))) {
            Tips.set(gutter, tip);
        }
        hoverPinned(over < 0 ? -1 : (int) (y / grid.font.rowHeight));
        if (row != hoverRow) {
            hoverRow = row;
            requestLayout();
        }
    }

    private void pressGutter(MouseEvent e) {
        e.consume();
        if (e.getButton() != MouseButton.PRIMARY) {
            return;
        }
        requestFocus();
        int over = pinnedAt(e.getY());
        int row = over >= 0 ? -1 : rowAt(e.getY());
        if (over >= 0) {
            goTo(over, 0, false);
        } else if (row >= 0) {
            int line = grid.rows.line(row);
            if (e.getX() < MARK_COLUMN) {
                if (onBookmark != null) {
                    onBookmark.accept(line);
                }
            } else if (e.getX() >= gutterWidth() - FOLD_COLUMN - 4) {
                toggleFold(line);
            } else if (onNumbers != null && grid.doc.originalLines().length > 0) {
                onNumbers.run();
            }
        }
    }

    private void markers() {
        LineIndex li = grid.doc.lines();
        List<MarkerBar.Marker> list = new ArrayList<>();
        bookmarks.stream().filter(l -> l < li.lines()).forEach(l -> list.add(new MarkerBar.Marker(l, MarkerBar.Kind.BOOKMARK)));
        differences.stream().filter(l -> l < li.lines()).forEach(l -> list.add(new MarkerBar.Marker(l, MarkerBar.Kind.DIFFERENCE)));
        lines(li, occurrences, MarkerBar.Kind.OCCURRENCE, list);
        lines(li, matches.starts(), MarkerBar.Kind.MATCH, list);
        overview.setMarkers(list, line -> (double) grid.rows.row(Math.min(line, li.lines() - 1)) / Math.max(1, grid.rows.rows()),
                line -> goTo(line, 0, false));
    }

    private static void lines(LineIndex li, int[] offsets, MarkerBar.Kind kind, List<MarkerBar.Marker> to) {
        int before = -1;
        for (int o : offsets) {
            int line = li.lineOf(o);
            if (line != before) {
                to.add(new MarkerBar.Marker(line, kind));
                before = line;
            }
        }
    }

    private void wheel(ScrollEvent e) {
        input.away();
        double turned = e.getDeltaY() / Math.max(1, e.getMultiplierY());
        if (e.isControlDown()) {
            if (onZoom != null && turned != 0) {
                onZoom.accept(turned > 0 ? 1 : -1);
            }
        } else if (e.isShiftDown() || Math.abs(e.getDeltaX()) > Math.abs(e.getDeltaY())) {
            scrollBy(0, -(e.getDeltaX() != 0 ? e.getDeltaX() : e.getDeltaY()));
        } else {
            scrollBy(-turned * WHEEL_ROWS * font().rowHeight, 0);
        }
        e.consume();
    }

    void openMenu(double screenX, double screenY) {
        Menus.context(menu.get()).show(this, screenX, screenY);
    }

    // ------------------------------------------------------------------ for screen readers

    @Override
    public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
        LineIndex li = grid.doc.lines();
        return switch (attribute) {
            case EDITABLE -> false;
            case SELECTION_START -> selectionStart();
            case SELECTION_END -> selectionEnd();
            case CARET_OFFSET -> caret;
            case LINE_FOR_OFFSET -> li.lineOf((Integer) parameters[0]);
            case LINE_START -> li.start((Integer) parameters[0]);
            case LINE_END -> li.end((Integer) parameters[0]);
            default -> super.queryAccessibleAttribute(attribute, parameters);
        };
    }

    // ------------------------------------------------------------------ layout

    CodeFont font() {
        double s = getScene() != null && getScene().getWindow() != null ? getScene().getWindow().getOutputScaleX() : 1;
        if (grid.font == null || s != scale) {
            scale = s;
            grid.font = new CodeFont(FAMILY, fontSize, s);
        }
        return grid.font;
    }

    double snap(double v) {
        return Math.round(v * scale) / scale;
    }

    @Override
    protected void layoutChildren() {
        double w = getWidth();
        double h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        font();
        if (canvas.getWidth() != w || canvas.getHeight() != h) {
            canvas.setWidth(w);
            canvas.setHeight(h);
            Runnable first = wish;
            wish = null;
            if (first != null) {
                first.run();
            } else {
                scrollTo(scrollY, scrollX);
            }
        }
        double side = minimapWidth();
        overview.setVisible(vertical.getMax() > 0);
        horizontal.setVisible(contentWidth() > viewWidth());
        minimap.setVisible(side > 0);
        overview.resizeRelocate(w - BAR, 0, BAR, h);
        minimap.resizeRelocate(snap(w - BAR - side), 0, side, h);
        gutter.resizeRelocate(0, 0, gutterWidth(), h);
        horizontal.resizeRelocate(gutterWidth(), h - BAR, Math.max(0, w - gutterWidth() - side - BAR), BAR);
        pin();
        painter.paint(canvas.getGraphicsContext2D(), w, h);
        if (side > 0) {
            // Long lines end before the minimap and don't come out again behind it.
            canvas.getGraphicsContext2D().setFill(colors.background());
            canvas.getGraphicsContext2D().fillRect(snap(w - BAR - side), 0, w, h);
            minimap.show(grid, colors, bookmarks, matches, scrollY / grid.font.rowHeight, h / grid.font.rowHeight,
                    vertical.getMax() <= 0 ? 0 : scrollY / vertical.getMax(), scale);
        }
    }
}

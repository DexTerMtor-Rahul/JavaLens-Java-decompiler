package com.javalens.fx.components.code;

import com.javalens.fx.components.Menus;
import com.javalens.fx.components.Rows;
import com.javalens.fx.theme.AppTheme;
import com.javalens.ui.common.text.HexText;
import com.javalens.ui.common.text.TextFinder;
import com.javalens.ui.common.text.TokenKind;
import javafx.geometry.Orientation;
import javafx.scene.AccessibleRole;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollBar;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

/**
 * Bytes in rows of 16 with their text beside. Read-only like {@link CodeView}, and like it paints
 * only the rows on screen. One byte is always the current one, so it is also selected.
 */
public final class HexView extends Region {
    private static final String FAMILY = "JetBrains Mono";
    private static final int PER_ROW = HexText.PER_ROW;
    private static final int WHEEL_ROWS = 3;
    private static final double PAD = 12;
    /** Columns, in characters: 8 for the position, two spaces, 16 bytes with a wider gap in the middle, the text. */
    private static final int HEX = 10;
    private static final int TEXT = HEX + 3 * PER_ROW + 2;
    private static final int COLUMNS = TEXT + PER_ROW + 1;
    private static final TextFinder.Matches NO_MATCHES = new TextFinder.Matches(new int[0], new int[0], false);

    private final Canvas canvas = new Canvas();
    private final MarkerBar overview = new MarkerBar();
    private final ScrollBar vertical = overview.bar();
    private final ScrollBar horizontal = new ScrollBar();
    private byte[] data = new byte[0];
    private CodeColors colors;
    private CodeFont font;
    private double fontSize = 13;
    private double scale = 1;
    private int caret;
    private int anchor;
    /** The user is working in the text at the right: that is what Copy takes. */
    private boolean inText;
    private TextFinder.Matches matches = NO_MATCHES;
    private int currentMatch = -1;
    private Runnable onCaret = () -> { };
    private IntConsumer onZoom = s -> { };
    private Supplier<List<MenuItem>> menu;
    private Runnable wish;

    public HexView(CodeColors colors) {
        this.colors = colors;
        getStyleClass().add("code-view");
        setAccessibleRole(AccessibleRole.TEXT_AREA);
        setFocusTraversable(true);
        horizontal.setOrientation(Orientation.HORIZONTAL);
        getChildren().addAll(canvas, overview, horizontal);
        vertical.valueProperty().addListener(o -> requestLayout());
        horizontal.valueProperty().addListener(o -> requestLayout());
        focusedProperty().addListener(o -> requestLayout());
        addEventHandler(ScrollEvent.SCROLL, this::wheel);
        canvas.addEventHandler(MouseEvent.MOUSE_PRESSED, this::pressed);
        canvas.addEventHandler(MouseEvent.MOUSE_DRAGGED, e -> {
            if (e.getButton() == MouseButton.PRIMARY) {
                to(byteAt(e.getX(), e.getY()), true);
            }
        });
        addEventHandler(KeyEvent.KEY_PRESSED, this::key);
        addEventHandler(ContextMenuEvent.CONTEXT_MENU_REQUESTED, e -> {
            if (menu != null) {
                Menus.context(menu.get()).show(this, e.getScreenX(), e.getScreenY());
                e.consume();
            }
        });
    }

    // ------------------------------------------------------------------ content

    public void setData(byte[] bytes) {
        data = bytes;
        caret = anchor = 0;
        clearMatches();
        requestLayout();
    }

    public byte[] data() {
        return data;
    }

    public void setColors(CodeColors c) {
        colors = c;
        overview.paint();
        requestLayout();
    }

    public void setFontSize(double size) {
        int top = topRow();
        fontSize = size;
        font = null;
        setTopRow(top);
    }

    public void setOnCaret(Runnable r) {
        onCaret = r;
    }

    /** Ctrl+wheel: called with 1 or -1. */
    public void setOnZoomStep(IntConsumer c) {
        onZoom = c;
    }

    public void setMenu(Supplier<List<MenuItem>> m) {
        menu = m;
    }

    // ------------------------------------------------------------------ position

    /** The current byte, from 0. */
    public int caret() {
        return caret;
    }

    public int selectionStart() {
        return Math.min(caret, anchor);
    }

    /** After the last selected byte. */
    public int selectionEnd() {
        return data.length == 0 ? 0 : Math.max(caret, anchor) + 1;
    }

    /** Selects bytes and shows them. */
    public void select(int from, int to) {
        anchor = limit(from);
        to(Math.max(from, to - 1), true);
    }

    public void selectAll() {
        int top = topRow();
        select(0, data.length);
        setTopRow(top);
    }

    /** Copies the selected bytes, or their text when that side was used last. */
    public void copy() {
        if (data.length > 0) {
            Rows.copy(inText ? text() : HexText.copy(data, selectionStart(), selectionEnd()));
        }
    }

    private String text() {
        StringBuilder sb = new StringBuilder();
        for (int i = selectionStart(); i < selectionEnd(); i++) {
            sb.append(HexText.letter(data[i]));
        }
        return sb.toString();
    }

    public int topRow() {
        return font == null ? 0 : (int) Math.round(vertical.getValue() / font.rowHeight);
    }

    public void setTopRow(int row) {
        scroll(() -> {
            limits();
            vertical.setValue(Math.min(vertical.getMax(), row * font().rowHeight));
        });
    }

    /** Scrolls now or, before the view has a size, as soon as it has one. */
    private void scroll(Runnable how) {
        wish = getHeight() > 0 ? null : how;
        if (wish == null) {
            how.run();
        }
        requestLayout();
    }

    private int limit(int at) {
        return Math.max(0, Math.min(data.length - 1, at));
    }

    private void to(int at, boolean keepAnchor) {
        caret = limit(at);
        if (!keepAnchor) {
            anchor = caret;
        }
        scroll(() -> {
            limits();
            double h = font().rowHeight;
            double y = caret / PER_ROW * h;
            double room = room();
            if (y < vertical.getValue()) {
                vertical.setValue(y);
            } else if (y + h > vertical.getValue() + room) {
                // Far away it lands in the upper third, as in the code view.
                vertical.setValue(Math.min(vertical.getMax(), y > vertical.getValue() + 2 * room ? y - room / 3 : y + h - room));
            }
        });
        onCaret.run();
    }

    // ------------------------------------------------------------------ matches

    /** Marks matches; the current one is framed. */
    public void setMatches(TextFinder.Matches m, int current) {
        matches = m;
        currentMatch = current;
        List<MarkerBar.Marker> list = new ArrayList<>();
        int before = -1;
        for (int s : m.starts()) {
            if (s / PER_ROW != before) {
                before = s / PER_ROW;
                list.add(new MarkerBar.Marker(before, MarkerBar.Kind.MATCH));
            }
        }
        overview.setMarkers(list, row -> (double) row / HexText.rows(data.length), row -> to(row * PER_ROW, false));
        requestLayout();
    }

    public void clearMatches() {
        setMatches(NO_MATCHES, -1);
    }

    // ------------------------------------------------------------------ mouse and keyboard

    private void pressed(MouseEvent e) {
        requestFocus();
        int at = byteAt(e.getX(), e.getY());
        boolean right = e.getX() + horizontal.getValue() - PAD >= (TEXT - 1) * font().charWidth;
        if (e.getButton() == MouseButton.PRIMARY) {
            inText = right;
            to(at, e.isShiftDown());
        } else if (e.getButton() == MouseButton.SECONDARY && (at < selectionStart() || at >= selectionEnd())) {
            inText = right;
            to(at, false);
        }
    }

    private int byteAt(double x, double y) {
        double col = (x + horizontal.getValue() - PAD) / font().charWidth;
        int row = (int) Math.floor((y - font.rowHeight + vertical.getValue()) / font.rowHeight);
        int in = col >= TEXT - 1 ? (int) Math.floor(col - TEXT) : (int) Math.floor((col - HEX - (col >= HEX + 3 * PER_ROW / 2.0 ? 1 : 0)) / 3);
        return limit(Math.max(0, row) * PER_ROW + Math.max(0, Math.min(PER_ROW - 1, in)));
    }

    private void wheel(ScrollEvent e) {
        double turned = e.getDeltaY() / Math.max(1, e.getMultiplierY());
        if (e.isControlDown()) {
            if (turned != 0) {
                onZoom.accept(turned > 0 ? 1 : -1);
            }
        } else if (e.isShiftDown() || Math.abs(e.getDeltaX()) > Math.abs(e.getDeltaY())) {
            move(horizontal, -(e.getDeltaX() != 0 ? e.getDeltaX() : e.getDeltaY()));
        } else {
            move(vertical, -turned * WHEEL_ROWS * font().rowHeight);
        }
        e.consume();
    }

    private static void move(ScrollBar b, double by) {
        b.setValue(Math.max(0, Math.min(b.getMax(), b.getValue() + by)));
    }

    private void key(KeyEvent e) {
        if (e.isAltDown() || e.isMetaDown()) {
            return;
        }
        boolean shift = e.isShiftDown();
        boolean ctrl = e.isControlDown();
        int page = Math.max(1, (int) (room() / font().rowHeight) - 1) * PER_ROW;
        KeyCode k = e.getCode();
        if (ctrl && k == KeyCode.A) {
            selectAll();
        } else if (ctrl && (k == KeyCode.C || k == KeyCode.INSERT)) {
            copy();
        } else if (ctrl && k == KeyCode.HOME) {
            to(0, shift);
        } else if (ctrl && k == KeyCode.END) {
            to(data.length - 1, shift);
        } else if (ctrl && (k == KeyCode.UP || k == KeyCode.DOWN)) {
            move(vertical, k == KeyCode.UP ? -font.rowHeight : font.rowHeight);
        } else if (ctrl) {
            return;
        } else {
            int row = caret / PER_ROW * PER_ROW;
            int go = switch (k) {
                case LEFT -> caret - 1;
                case RIGHT -> caret + 1;
                case UP -> caret < PER_ROW ? caret : caret - PER_ROW;
                case DOWN -> caret + PER_ROW >= data.length ? caret : caret + PER_ROW;
                case PAGE_UP -> caret - page < 0 ? caret % PER_ROW : caret - page;
                case PAGE_DOWN -> caret + page;
                case HOME -> row;
                case END -> row + PER_ROW - 1;
                default -> Integer.MIN_VALUE;
            };
            if (go == Integer.MIN_VALUE) {
                return;
            }
            to(go, shift);
        }
        e.consume();
    }

    // ------------------------------------------------------------------ layout and painting

    private CodeFont font() {
        double s = getScene() != null && getScene().getWindow() != null ? getScene().getWindow().getOutputScaleX() : 1;
        if (font == null || s != scale) {
            scale = s;
            font = new CodeFont(FAMILY, fontSize, s);
        }
        return font;
    }

    /** Height for the bytes, below the line with the column numbers. */
    private double room() {
        return Math.max(font().rowHeight, getHeight() - font.rowHeight);
    }

    private double contentWidth() {
        return 2 * PAD + COLUMNS * font().charWidth;
    }

    private void limits() {
        double w = Math.max(50, getWidth() - MarkerBar.WIDTH);
        double maxX = Math.max(0, contentWidth() - w);
        double all = HexText.rows(data.length) * font().rowHeight + (maxX > 0 ? MarkerBar.WIDTH : 0);
        double maxY = Math.max(0, all - room());
        vertical.setMax(maxY);
        vertical.setVisibleAmount(maxY * room() / Math.max(1, all));
        horizontal.setMax(maxX);
        horizontal.setVisibleAmount(maxX * w / contentWidth());
        move(vertical, 0);
        move(horizontal, 0);
    }

    private double snap(double v) {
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
        canvas.setWidth(w);
        canvas.setHeight(h);
        limits();
        Runnable first = wish;
        wish = null;
        if (first != null) {
            first.run();
        }
        overview.setVisible(vertical.getMax() > 0);
        overview.resizeRelocate(w - MarkerBar.WIDTH, 0, MarkerBar.WIDTH, h);
        horizontal.setVisible(horizontal.getMax() > 0);
        horizontal.resizeRelocate(0, h - MarkerBar.WIDTH, w - MarkerBar.WIDTH, MarkerBar.WIDTH);
        paint(canvas.getGraphicsContext2D(), w, h);
    }

    private double x(int column) {
        return PAD - horizontal.getValue() + column * font.charWidth;
    }

    private static int hexColumn(int in) {
        return HEX + 3 * in + (in >= PER_ROW / 2 ? 1 : 0);
    }

    private void paint(GraphicsContext g, double w, double h) {
        g.setFontSmoothingType(AppTheme.smoothing()); // needs the opaque background painted first
        g.setFill(colors.background());
        g.fillRect(0, 0, w, h);
        g.setFont(font.regular);
        double row = font.rowHeight;
        int top = (int) (vertical.getValue() / row);
        for (int r = top; r < HexText.rows(data.length) && (r + 1) * row - vertical.getValue() < h; r++) {
            row(g, r, snap((r + 1) * row - vertical.getValue()));
        }
        g.setFill(colors.background());
        g.fillRect(0, 0, w, row);
        g.setFill(colors.lineNumber());
        for (int i = 0; i < PER_ROW; i++) {
            g.fillText(HexText.hex((byte) i), snap(x(hexColumn(i))), font.baseline);
        }
        g.fillText("Text", snap(x(TEXT)), font.baseline);
        g.setFill(colors.border());
        g.fillRect(0, snap(row) - 1 / scale, w, 1 / scale);
    }

    private void row(GraphicsContext g, int r, double y) {
        int start = r * PER_ROW;
        int end = Math.min(data.length, start + PER_ROW);
        marks(g, start, end, y);
        g.setFill(r == caret / PER_ROW ? colors.lineNumberCurrent() : colors.lineNumber());
        g.fillText(HexText.offset(start), snap(x(0)), y + font.baseline);
        Color letters = colors.tokens().get(TokenKind.STRING);
        for (int i = start; i < end; i++) {
            byte b = data[i];
            boolean letter = b >= 32 && b < 127;
            // Zero bytes are fill and step back, so that what matters stands out.
            g.setFill(b == 0 ? colors.lineNumber() : colors.text());
            g.fillText(HexText.hex(b), snap(x(hexColumn(i - start))), y + font.baseline);
            g.setFill(letter ? letters : colors.lineNumber());
            g.fillText(String.valueOf(HexText.letter(b)), snap(x(TEXT + i - start)), y + font.baseline);
        }
    }

    private void marks(GraphicsContext g, int start, int end, double y) {
        int i = java.util.Arrays.binarySearch(matches.starts(), Math.max(0, start - 4096));
        for (int m = i < 0 ? -i - 1 : i; m < matches.size() && matches.starts()[m] < end; m++) {
            both(g, colors.match(), m == currentMatch ? colors.matchBorder() : null, Math.max(start, matches.starts()[m]), Math.min(end, matches.ends()[m]), start, y);
        }
        both(g, colors.selection(), null, Math.max(start, selectionStart()), Math.min(end, selectionEnd()), start, y);
        if (isFocused() && caret >= start && caret < end) {
            both(g, null, colors.caret(), caret, caret + 1, start, y);
        }
    }

    /** Marks bytes among the numbers and among the letters. */
    private void both(GraphicsContext g, Color fill, Color frame, int from, int to, int start, double y) {
        if (from >= to) {
            return;
        }
        double half = font.charWidth / 2;
        double a = snap(x(hexColumn(from - start)) - half);
        double b = snap(x(hexColumn(to - 1 - start) + 2) + half);
        double c = snap(x(TEXT + from - start));
        double d = snap(x(TEXT + to - start));
        if (fill != null) {
            g.setFill(fill);
            g.fillRect(a, y, b - a, font.rowHeight);
            g.fillRect(c, y, d - c, font.rowHeight);
        }
        if (frame != null) {
            g.setStroke(frame);
            g.setLineWidth(1);
            g.strokeRect(a + 0.5, y + 0.5, b - a - 1, font.rowHeight - 1);
            g.strokeRect(c + 0.5, y + 0.5, d - c - 1, font.rowHeight - 1);
        }
    }
}

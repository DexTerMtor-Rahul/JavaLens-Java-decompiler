package com.javalens.fx.components.code;

import com.javalens.ui.common.text.CodeDocument;
import com.javalens.ui.common.text.TextFinder;
import com.javalens.ui.common.text.TokenKind;
import com.javalens.ui.common.text.Tokens;
import javafx.scene.Cursor;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;

import java.util.Arrays;
import java.util.BitSet;
import java.util.function.DoubleConsumer;

/**
 * The file seen from far away, beside the text: one point per character, with matches and bookmarks.
 * Written into a picture pixel by pixel, because thousands of small rectangles per frame would
 * slow scrolling down.
 */
final class Minimap extends Region {
    static final double WIDTH = 96;
    private static final double STRENGTH = 0.65;

    private final ImageView view = new ImageView();
    private final Region window = new Region();
    private WritableImage image;
    private int[] pixels = new int[0];
    /** What the picture shows now, to draw it again only when that changes. */
    private Object[] shown;
    private double rowHeight = 2;
    private double topRow;
    private double grabbed;

    /** @param scroll called with the row that should be in the middle of the text */
    Minimap(DoubleConsumer scroll) {
        window.getStyleClass().add("jl-minimap-window");
        window.setMouseTransparent(true);
        setCursor(Cursor.DEFAULT);
        getChildren().addAll(view, window);
        addEventHandler(MouseEvent.MOUSE_PRESSED, e -> {
            double from = window.getLayoutY();
            boolean onWindow = e.getY() >= from && e.getY() <= from + window.getHeight();
            // The window is dragged from where it was taken; elsewhere the text jumps to that place first.
            grabbed = onWindow ? e.getY() - from - window.getHeight() / 2 : 0;
            if (!onWindow) {
                scroll.accept(topRow + e.getY() / rowHeight);
            }
            e.consume();
        });
        addEventHandler(MouseEvent.MOUSE_DRAGGED, e -> {
            scroll.accept(topRow + (e.getY() - grabbed) / rowHeight);
            e.consume();
        });
    }

    /**
     * @param firstRow row at the top edge of the text
     * @param part     rows on screen
     * @param scrolled how far the text is scrolled, 0 to 1
     */
    void show(TextGrid grid, CodeColors colors, BitSet bookmarks, TextFinder.Matches matches,
              double firstRow, double part, double scrolled, double scale) {
        int w = (int) Math.round(getWidth() * scale);
        int h = (int) Math.round(getHeight() * scale);
        if (w <= 0 || h <= 0) {
            return;
        }
        int step = Math.max(2, (int) Math.round(2 * scale));
        rowHeight = step / scale;
        int fits = h / step;
        int all = grid.rows.rows();
        int top = all <= fits ? 0 : (int) Math.round(scrolled * (all - fits));
        topRow = top;
        Object[] now = {grid.doc, grid.rows, colors, bookmarks, matches, top, w, h};
        if (!same(now)) {
            shown = now;
            draw(grid, colors, bookmarks, matches, top, w, h, step);
            view.setFitWidth(w / scale);
            view.setFitHeight(h / scale);
        }
        window.resizeRelocate(0, (firstRow - top) * rowHeight, getWidth(), Math.max(8, part * rowHeight));
    }

    private boolean same(Object[] now) {
        if (shown == null) {
            return false;
        }
        for (int i = 0; i < 5; i++) {
            if (now[i] != shown[i]) {
                return false;
            }
        }
        return Arrays.equals(now, 5, 8, shown, 5, 8);
    }

    private void draw(TextGrid grid, CodeColors colors, BitSet bookmarks, TextFinder.Matches matches,
                      int top, int w, int h, int step) {
        if (image == null || image.getWidth() != w || image.getHeight() != h) {
            image = new WritableImage(w, h);
            pixels = new int[w * h];
            view.setImage(image);
        }
        Arrays.fill(pixels, rgb(colors.background()));
        int text = rgb(colors.background().interpolate(colors.text(), STRENGTH));
        int[] kinds = new int[TokenKind.values().length];
        for (TokenKind k : TokenKind.values()) {
            kinds[k.ordinal()] = rgb(colors.background().interpolate(colors.tokens().get(k), STRENGTH));
        }
        int match = rgb(colors.background().interpolate(colors.matchBorder(), STRENGTH));
        int mark = rgb(colors.bookmark());
        CodeDocument d = grid.doc;
        Tokens t = d.tokens();
        int left = Math.max(2, w / 32);
        for (int row = top, y = 0; row < grid.rows.rows() && y + step <= h; row++, y += step) {
            if (grid.rows.isHint(row)) {
                continue;
            }
            int line = grid.rows.line(row);
            int start = d.lines().start(line);
            int end = Math.min(d.lines().end(line), start + w - left);
            int hit = Arrays.binarySearch(matches.starts(), start);
            hit = hit < 0 ? -hit - 1 : hit;
            if (hit < matches.size() && matches.starts()[hit] <= d.lines().end(line)) {
                block(0, y, w, step, w, match);
            }
            int piece = t.firstEndingAfter(start);
            for (int i = start; i < end; i++) {
                while (piece < t.size() && t.end(piece) <= i) {
                    piece++;
                }
                if (d.text().charAt(i) > ' ') {
                    int color = piece < t.size() && t.start(piece) <= i ? kinds[t.kind(piece).ordinal()] : text;
                    block(left + i - start, y, 1, step - 1, w, color);
                }
            }
            if (bookmarks.get(line)) {
                block(0, y, left, step, w, mark);
            }
        }
        image.getPixelWriter().setPixels(0, 0, w, h, PixelFormat.getIntArgbInstance(), pixels, 0, w);
    }

    private void block(int x, int y, int bw, int bh, int w, int color) {
        for (int r = y; r < y + bh; r++) {
            Arrays.fill(pixels, r * w + x, r * w + Math.min(w, x + bw), color);
        }
    }

    private static int rgb(Color c) {
        return 0xff000000 | (int) Math.round(c.getRed() * 255) << 16 | (int) Math.round(c.getGreen() * 255) << 8 | (int) Math.round(c.getBlue() * 255);
    }
}

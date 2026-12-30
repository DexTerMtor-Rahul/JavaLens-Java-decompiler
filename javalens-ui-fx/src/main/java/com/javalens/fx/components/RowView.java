package com.javalens.fx.components;

import com.javalens.ui.common.theme.DesignTokens;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.List;

/**
 * Draws a {@link RowContent}. When there is no room, the detail gives way first, then the name; the
 * count always stays. Reused by the cells of a list, so {@link #show} only changes what differs.
 */
public final class RowView extends Region {
    private static final int GAP = DesignTokens.SPACE_2;
    /** Room for a number of two digits, so that the names below each other begin at the same place. */
    private static final int NUMBER = DesignTokens.SPACE_4;

    private final GlyphView glyph = new GlyphView();
    private final Label line = label("jl-row-line");
    private final Label name = label("jl-row-name");
    private final Label detail = label("jl-row-detail");
    private final Label count = label("jl-row-count");
    private final List<Label> pieces = new ArrayList<>();
    private RowContent shown;
    private boolean cut;

    public RowView() {
        getStyleClass().add("jl-row");
        setMinWidth(0);
        setPrefWidth(0); // a row never makes its list wider
        getChildren().addAll(glyph, line, name, detail, count);
    }

    private static Label label(String style) {
        Label l = new Label();
        l.getStyleClass().add(style);
        l.setMnemonicParsing(false);
        l.setMouseTransparent(true);
        return l;
    }

    public void show(RowContent c) {
        shown = c;
        glyph.setVisible(c.glyph() != null);
        glyph.show(c.glyph());
        set(line, c.line() > 0 ? String.valueOf(c.line()) : null);
        set(detail, c.detail());
        set(count, c.count());
        getStyleClass().removeAll("dim", "heading");
        if (c.heading()) {
            getStyleClass().add("heading");
        }
        if (c.dim()) {
            getStyleClass().add("dim");
        }
        boolean parts = isCode(c) || !c.matches().isEmpty();
        set(name, parts ? null : c.name());
        showPieces(parts ? c : null);
        requestLayout();
    }

    private static boolean isCode(RowContent c) {
        return c.line() > 0 && c.glyph() == null;
    }

    private static void set(Label l, String text) {
        l.setText(text == null ? "" : text);
        l.setVisible(text != null);
    }

    /** Plain and marked stretches of the text, one label each. */
    private void showPieces(RowContent c) {
        int used = 0;
        if (c != null) {
            String font = isCode(c) ? "jl-code" : "";
            int at = 0;
            for (RowContent.Range r : c.matches()) {
                if (r.start() > at) {
                    piece(used++, c.name().substring(at, r.start()), font, false);
                }
                piece(used++, c.name().substring(Math.max(at, r.start()), r.end()), font, true);
                at = r.end();
            }
            if (at < c.name().length()) {
                piece(used++, c.name().substring(at), font, false);
            }
        }
        for (int i = used; i < pieces.size(); i++) {
            pieces.get(i).setVisible(false);
        }
    }

    private void piece(int i, String text, String font, boolean match) {
        if (i == pieces.size()) {
            Label l = label("jl-row-piece");
            l.setTextOverrun(OverrunStyle.ELLIPSIS);
            pieces.add(l);
            getChildren().add(l);
        }
        Label l = pieces.get(i);
        l.setText(text);
        l.setVisible(true);
        l.getStyleClass().removeAll("jl-code", "jl-match");
        if (!font.isEmpty()) {
            l.getStyleClass().add(font);
        }
        if (match) {
            l.getStyleClass().add("jl-match");
        }
    }

    /** True when some text did not fit; its tooltip then shows all of it. */
    public boolean isCut() {
        return cut;
    }

    public RowContent content() {
        return shown;
    }

    @Override
    protected double computePrefHeight(double width) {
        return Math.max(DesignTokens.ICON, name.prefHeight(-1));
    }

    @Override
    protected void layoutChildren() {
        double w = getWidth();
        double h = getHeight();
        double x = 0;
        cut = false;
        if (glyph.isVisible() && line.isVisible()) {
            double nw = Math.max(NUMBER, line.prefWidth(-1));
            place(line, x, nw, h);
            x += nw + GAP;
        }
        if (glyph.isVisible()) {
            place(glyph, x, DesignTokens.ICON, h);
            x += DesignTokens.ICON + GAP;
        }
        if (line.isVisible() && !glyph.isVisible()) {
            double lw = Math.max(40, line.prefWidth(-1));
            place(line, x, lw, h);
            x += lw + GAP + GAP;
        }
        double right = w;
        if (count.isVisible()) {
            double cw = Math.ceil(count.prefWidth(-1));
            right = w - cw;
            place(count, right, cw, h);
            right -= GAP;
        }
        if (name.isVisible()) {
            x += fit(name, x, right, h);
        }
        for (Label l : pieces) {
            if (l.isVisible()) {
                x += fit(l, x, right, h);
            }
        }
        if (detail.isVisible()) {
            x += GAP;
            double dw = Math.ceil(detail.prefWidth(-1));
            double room = right - x;
            cut |= dw > room;
            // A sliver of text says nothing.
            place(detail, x, room < 24 ? 0 : Math.min(dw, room), h);
        }
    }

    private double fit(Label l, double x, double right, double h) {
        double want = Math.ceil(l.prefWidth(-1));
        double get = Math.max(0, Math.min(want, right - x));
        cut |= get < want;
        place(l, x, get, h);
        return get;
    }

    private void place(Node n, double x, double w, double h) {
        double nh = Math.min(h, n.prefHeight(-1));
        n.resizeRelocate(snapPositionX(x), snapPositionY((h - nh) / 2), w, nh);
    }
}

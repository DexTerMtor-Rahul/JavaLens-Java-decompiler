package com.javalens.fx.components;

import com.javalens.ui.common.icons.Glyph;
import com.javalens.ui.common.theme.DesignTokens;
import javafx.scene.control.Button;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Where the open file is: archive › package › class › member. Every part can be clicked. When
 * there is no room, parts from the middle move into a "…" menu, then the first one; the last one stays.
 */
public final class Crumbs extends Region {
    /** One step of the path. */
    public record Crumb(String text, Glyph glyph, Runnable action) {
    }

    private static final int ARROW = DesignTokens.ICON_SMALL;

    private final List<Crumb> crumbs = new ArrayList<>();
    private final List<Button> buttons = new ArrayList<>();
    private final List<Icon> arrows = new ArrayList<>();
    private final MenuButton hidden = Buttons.iconMenu("ellipsis", "Hidden parts of the path", List.of());

    public Crumbs() {
        getStyleClass().add("jl-crumbs");
        setMinWidth(80);
        setMinHeight(DesignTokens.ROW);
        setPrefHeight(DesignTokens.ROW);
    }

    public void show(List<Crumb> path) {
        crumbs.clear();
        crumbs.addAll(path);
        buttons.clear();
        arrows.clear();
        getChildren().clear();
        for (int i = 0; i < path.size(); i++) {
            Crumb c = path.get(i);
            Button b = Buttons.quiet(c.text(), null, c.action());
            if (c.glyph() != null) {
                b.setGraphic(new GlyphView(c.glyph()));
            }
            if (i == path.size() - 1) {
                b.getStyleClass().add("current");
            } else {
                Icon a = new Icon("chevron-right", ARROW, Glyph.Tone.MUTED);
                arrows.add(a);
                getChildren().add(a);
            }
            buttons.add(b);
            getChildren().add(b);
        }
        getChildren().add(hidden);
        Tips.set(this, path.stream().map(Crumb::text).collect(Collectors.joining(" › ")));
        requestLayout();
    }

    @Override
    protected double computePrefWidth(double height) {
        double w = 0;
        for (Button b : buttons) {
            w += b.prefWidth(-1) + ARROW;
        }
        return Math.max(0, w - ARROW);
    }

    @Override
    protected void layoutChildren() {
        int n = buttons.size();
        double room = getWidth();
        double need = computePrefWidth(-1);
        double menu = hidden.prefWidth(-1) + ARROW;
        // Parts from..to-1 are in the menu: first those in the middle, then also the outermost one.
        int from = Math.min(1, n);
        int to = from;
        while (need + (to > from ? menu : 0) > room && to < n - 1) {
            need -= buttons.get(to).prefWidth(-1) + ARROW;
            to++;
        }
        if (n > 1 && need + (to > from ? menu : 0) > room) {
            from = 0;
        }
        hidden.setVisible(to > from);
        if (to - from != hidden.getItems().size()) {
            List<MenuItem> items = new ArrayList<>();
            for (Crumb c : crumbs.subList(from, to)) {
                items.add(c.glyph() == null ? Menus.item((String) null, c.text(), null, c.action()) : Menus.item(c.glyph(), c.text(), c.action()));
            }
            hidden.getItems().setAll(items);
        }
        double x = 0;
        for (int i = 0; i < n; i++) {
            Button b = buttons.get(i);
            boolean show = i < from || i >= to;
            b.setVisible(show);
            if (show) {
                // Whoever comes last gets what is left, so a very long name ends in "…".
                x += place(b, x, Math.min(b.prefWidth(-1), Math.max(0, room - x)));
            } else if (i == from) {
                x += place(hidden, x, hidden.prefWidth(-1));
            }
            if (i < n - 1) {
                // The arrow after the last hidden part stands behind the menu.
                boolean arrow = show || i == to - 1;
                arrows.get(i).setVisible(arrow);
                if (arrow) {
                    x += place(arrows.get(i), x, ARROW);
                }
            }
        }
    }

    private double place(Region r, double x, double w) {
        double h = r.prefHeight(-1);
        r.resizeRelocate(snapPositionX(x), snapPositionY((getHeight() - h) / 2), w, h);
        return w;
    }
}

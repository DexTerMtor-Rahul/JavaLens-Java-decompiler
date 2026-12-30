package com.javalens.fx.components;

import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.layout.StackPane;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** A menu bar for a narrow place: the menus it has no room for are behind a "…" at its end. */
public final class MenuStrip extends StackPane {
    private final MenuBar bar = new MenuBar();
    private final List<Menu> menus;
    private final Menu more = new Menu("…");
    private double[] widths;
    private double moreWidth;

    /** @param fill gives the items of a menu each time it opens */
    public MenuStrip(List<String> titles, Function<String, List<MenuItem>> fill) {
        menus = titles.stream().map(t -> Menus.top(t, fill)).toList();
        // Not the same menus: one that is in the bar can't be in another menu as well.
        more.getItems().setAll(titles.stream().map(t -> Menus.top(t, fill)).toList());
        bar.getMenus().setAll(menus);
        getChildren().add(bar);
    }

    /** Shows as many menus as fit and gives the width they need. */
    public double fit(double room) {
        measure();
        int shown = menus.size();
        double width = sum(shown);
        while (width > room && shown > 0) {
            shown--;
            width = sum(shown) + moreWidth;
        }
        List<Menu> now = new ArrayList<>(menus.subList(0, shown));
        if (shown < menus.size()) {
            for (int i = 0; i < menus.size(); i++) {
                more.getItems().get(i).setVisible(i >= shown);
            }
            now.add(more);
        }
        if (!now.equals(bar.getMenus())) {
            show(now);
        }
        return width;
    }

    private double sum(int count) {
        double w = 0;
        for (int i = 0; i < count; i++) {
            w += widths[i];
        }
        return w;
    }

    /** What each title needs is known only once it has its style. */
    private void measure() {
        if (widths == null) {
            List<Menu> all = new ArrayList<>(menus);
            all.add(more);
            show(all);
            List<Node> buttons = buttons();
            widths = buttons.stream().mapToDouble(b -> Math.ceil(b.prefWidth(-1))).toArray();
            moreWidth = widths[widths.length - 1];
        }
    }

    private void show(List<Menu> now) {
        bar.getMenus().setAll(now);
        applyCss();
        if (now.contains(more)) {
            buttons().get(now.size() - 1).setAccessibleText("More menus");
        }
    }

    private List<Node> buttons() {
        return ((Parent) bar.lookup(".container")).getChildrenUnmodifiable();
    }
}

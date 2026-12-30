package com.javalens.fx.components;

import javafx.scene.Node;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.List;

/** Areas of the same width beside each other, with a line between them. */
public final class Columns extends Region {
    private List<Node> areas = List.of();
    private final List<Region> lines = new ArrayList<>();

    public Columns() {
        setMinSize(0, 0);
    }

    public void show(List<? extends Node> list) {
        areas = List.copyOf(list);
        lines.clear();
        for (int i = 1; i < areas.size(); i++) {
            Region line = new Region();
            line.getStyleClass().add("jl-line");
            lines.add(line);
        }
        getChildren().setAll(areas);
        getChildren().addAll(lines);
    }

    @Override
    protected void layoutChildren() {
        double x = 0;
        for (int i = 0; i < areas.size(); i++) {
            double end = snapPositionX(getWidth() * (i + 1) / areas.size());
            boolean last = i == areas.size() - 1;
            areas.get(i).resizeRelocate(x, 0, end - x - (last ? 0 : 1), getHeight());
            if (!last) {
                lines.get(i).resizeRelocate(end - 1, 0, 1, getHeight());
            }
            x = end;
        }
    }
}

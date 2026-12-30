package com.javalens.fx.components;

import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.geometry.Orientation;
import javafx.scene.AccessibleRole;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;

/**
 * Two areas and the line between them. One area keeps its size, the other takes the rest, so side
 * panels don't grow with the window. The line is 1 px but can be grabbed over 8 px, moved with the
 * arrow keys, and put back with a double-click. A hidden area gives all its space to the other.
 */
public final class SplitBox extends Region {
    private static final double GRAB = 8;
    private static final double STEP = 16;
    private static final double OTHER_LEAST = 120;

    private final Orientation direction;
    private final Node first;
    private final Node second;
    private final boolean firstKeepsSize;
    private final double least;
    private final DoubleProperty size = new SimpleDoubleProperty();
    private final Region line = new Region();
    private final Region grab = new Region();
    private double grabbedAt;
    private double sizeThen;

    /**
     * @param direction      HORIZONTAL puts the areas side by side
     * @param firstKeepsSize which area {@code normal} and {@code least} belong to
     * @param normal         size at the start and after a double-click
     * @param least          smallest size of that area
     */
    public SplitBox(String name, Orientation direction, Node first, Node second, boolean firstKeepsSize, double normal, double least) {
        this.direction = direction;
        this.first = first;
        this.second = second;
        this.firstKeepsSize = firstKeepsSize;
        this.least = least;
        size.set(normal);
        size.addListener(o -> requestLayout());
        line.getStyleClass().add("jl-line");
        grab.getStyleClass().add("jl-split-grab");
        if (!sideBySide()) {
            grab.getStyleClass().add("level");
        }
        grab.setCursor(sideBySide() ? Cursor.H_RESIZE : Cursor.V_RESIZE);
        grab.setFocusTraversable(true);
        grab.setAccessibleRole(AccessibleRole.THUMB);
        grab.setAccessibleText("Size of " + name);
        grab.setOnMousePressed(e -> {
            grabbedAt = at(e);
            sizeThen = limit(size.get());
        });
        grab.setOnMouseDragged(e -> size.set(limit(sizeThen + (firstKeepsSize ? 1 : -1) * (at(e) - grabbedAt))));
        grab.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2) {
                size.set(normal);
            }
        });
        grab.addEventHandler(KeyEvent.KEY_PRESSED, this::keys);
        getChildren().addAll(first, second, line, grab);
        first.visibleProperty().addListener(o -> requestLayout());
        second.visibleProperty().addListener(o -> requestLayout());
        setMinSize(0, 0);
    }

    /** Size of the area that keeps it, in pixels. Can be saved and set again. */
    public DoubleProperty sizeProperty() {
        return size;
    }

    private boolean sideBySide() {
        return direction == Orientation.HORIZONTAL;
    }

    private double at(MouseEvent e) {
        return sideBySide() ? e.getScreenX() : e.getScreenY();
    }

    private double length() {
        return sideBySide() ? getWidth() : getHeight();
    }

    /** What fits now; the wanted size comes back when the window grows again. */
    private double limit(double v) {
        double half = length() / 2;
        return Math.max(Math.min(least, half), Math.min(v, Math.max(half, length() - OTHER_LEAST)));
    }

    private void keys(KeyEvent e) {
        int way = switch (e.getCode()) {
            case LEFT -> sideBySide() ? -1 : 0;
            case RIGHT -> sideBySide() ? 1 : 0;
            case UP -> sideBySide() ? 0 : -1;
            case DOWN -> sideBySide() ? 0 : 1;
            default -> 0;
        };
        if (way != 0) {
            size.set(limit(limit(size.get()) + STEP * way * (firstKeepsSize ? 1 : -1)));
            e.consume();
        }
    }

    @Override
    protected void layoutChildren() {
        double all = length();
        boolean both = first.isVisible() && second.isVisible();
        line.setVisible(both);
        grab.setVisible(both);
        if (!both) {
            place(first.isVisible() ? first : second, 0, all);
            return;
        }
        double kept = Math.round(limit(size.get()));
        double cut = firstKeepsSize ? kept : all - kept - 1;
        place(first, 0, cut);
        place(line, cut, 1);
        place(second, cut + 1, all - cut - 1);
        place(grab, cut + 0.5 - GRAB / 2, GRAB);
    }

    private void place(Node n, double from, double length) {
        if (sideBySide()) {
            n.resizeRelocate(snapPositionX(from), 0, length, getHeight());
        } else {
            n.resizeRelocate(0, snapPositionY(from), getWidth(), length);
        }
    }

    @Override
    protected double computePrefWidth(double height) {
        double a = first.prefWidth(-1);
        double b = second.prefWidth(-1);
        return sideBySide() ? a + 1 + b : Math.max(a, b);
    }

    @Override
    protected double computePrefHeight(double width) {
        double a = first.prefHeight(-1);
        double b = second.prefHeight(-1);
        return sideBySide() ? Math.max(a, b) : a + 1 + b;
    }
}

package com.javalens.fx.components.code;

import com.javalens.fx.components.Tips;
import com.javalens.fx.theme.AppTheme;
import com.javalens.ui.common.theme.ColorToken;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.ScrollBar;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;

import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.IntToDoubleFunction;

/**
 * The code view's vertical scroll bar with an overview of the whole file. Each kind of marker has
 * its own colour and its own lane, so they can be told apart without colour. Clicking a marker
 * goes there; the thumb always drags, also where a marker lies on it.
 */
final class MarkerBar extends Region {
    /** What a marker points at, in the order the lanes are drawn. */
    enum Kind {
        DIFFERENCE("Difference", ColorToken.DIFF_MARKER, 0),
        BOOKMARK("Bookmark", ColorToken.ICON_ACTIVE, 0),
        OCCURRENCE("Same name", ColorToken.ICON_MUTED, 1),
        MATCH("Match", ColorToken.SYN_FIND_MATCH_BORDER, 2);

        private final String label;
        private final ColorToken color;
        private final int lane;

        Kind(String label, ColorToken color, int lane) {
            this.label = label;
            this.color = color;
            this.lane = lane;
        }
    }

    /** @param line 0-based */
    record Marker(int line, Kind kind) {
    }

    static final double WIDTH = 12;
    private static final double LANE = 4;
    private static final double NEAR = 3;

    private final ScrollBar bar = new ScrollBar();
    private final Canvas lanes = new Canvas();
    private List<Marker> markers = List.of();
    private IntToDoubleFunction place = line -> 0;
    private IntConsumer go = line -> { };

    MarkerBar() {
        bar.setOrientation(Orientation.VERTICAL);
        lanes.setMouseTransparent(true);
        getChildren().addAll(bar, lanes);
        addEventFilter(MouseEvent.MOUSE_PRESSED, e -> {
            Marker m = isThumb(e) ? null : near(e.getY());
            if (m != null) {
                go.accept(m.line());
                e.consume();
            }
        });
        addEventFilter(MouseEvent.MOUSE_MOVED, e -> {
            Marker m = near(e.getY());
            Tips.set(bar, m == null ? null : m.kind().label + ", line " + (m.line() + 1));
        });
    }

    ScrollBar bar() {
        return bar;
    }

    /**
     * @param where where a line lies in the whole file, 0 to 1
     * @param go    called with the line of a clicked marker
     */
    void setMarkers(List<Marker> list, IntToDoubleFunction where, IntConsumer go) {
        markers = List.copyOf(list);
        place = where;
        this.go = go;
        paint();
    }

    private static boolean isThumb(MouseEvent e) {
        return e.getTarget() instanceof Node n && n.getStyleClass().contains("thumb");
    }

    private double y(Marker m) {
        return Math.round(place.applyAsDouble(m.line()) * Math.max(0, getHeight() - 2));
    }

    private Marker near(double y) {
        Marker best = null;
        double distance = NEAR + 0.5;
        for (Marker m : markers) {
            double d = Math.abs(y(m) + 1 - y);
            if (d < distance) {
                distance = d;
                best = m;
            }
        }
        return best;
    }

    @Override
    protected void layoutChildren() {
        bar.resizeRelocate(0, 0, getWidth(), getHeight());
        if (lanes.getHeight() != getHeight() || lanes.getWidth() != getWidth()) {
            lanes.setWidth(getWidth());
            lanes.setHeight(getHeight());
        }
        paint();
    }

    void paint() {
        GraphicsContext g = lanes.getGraphicsContext2D();
        g.clearRect(0, 0, lanes.getWidth(), lanes.getHeight());
        for (Marker m : markers) {
            g.setFill(AppTheme.color(m.kind().color));
            g.fillRect(m.kind().lane * LANE, y(m), LANE - 1, 2);
        }
    }
}

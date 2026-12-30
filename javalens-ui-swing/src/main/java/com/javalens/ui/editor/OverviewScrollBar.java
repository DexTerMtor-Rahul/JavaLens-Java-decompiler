package com.javalens.ui.editor;

import com.formdev.flatlaf.ui.FlatScrollBarUI;
import com.javalens.ui.theme.Theme;
import org.fife.ui.rsyntaxtextarea.DocumentRange;

import javax.swing.JComponent;
import javax.swing.JScrollBar;
import javax.swing.text.BadLocationException;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntFunction;

/**
 * The editor's vertical scrollbar with an overview of the whole file: find matches, marked
 * occurrences, differences, bookmarks and the caret line, drawn over track and thumb. Positions
 * come from the text area's layout, so they respect folded code. Clicking near a marker jumps to
 * it; hovering tells what it is.
 */
final class OverviewScrollBar extends JScrollBar {

    /** A marker at a document offset. */
    record Marker(int offset, Kind kind) {
    }

    enum Kind {
        DIFF("Difference"), OCCURRENCE("Occurrence"), BOOKMARK("Bookmark"), FIND("Find match"), CARET("Caret");

        final String label;

        Kind(String label) {
            this.label = label;
        }
    }

    private static final int MAX_MARKERS = 5000;
    private final SourceView view;
    private List<Marker> markers;
    /** Marker y position (in the track) by index into {@link #markers}; rebuilt with the markers. */
    private int[] ys = new int[0];
    private int trackHeightForYs = -1;
    /** Extra markers supplied by the editor (bookmarks); display offsets. */
    private IntFunction<List<Integer>> bookmarks = h -> List.of();

    OverviewScrollBar(SourceView view) {
        super(VERTICAL);
        this.view = view;
        setToolTipText("");
    }

    void setBookmarkSource(IntFunction<List<Integer>> source) {
        this.bookmarks = source;
        invalidateMarkers();
    }

    @Override
    public void updateUI() {
        setUI(new UI());
    }

    /** Recomputes markers on the next paint (content, marks, folds or size changed). */
    void invalidateMarkers() {
        markers = null;
        repaint();
    }

    private List<Marker> markers() {
        if (markers == null) {
            List<Marker> m = new ArrayList<>();
            CodeArea a = view.area();
            for (int line : view.tintedLines()) {
                add(m, view.toDisplayOffset(view.sourceLineStart(line)), Kind.DIFF);
            }
            for (DocumentRange r : a.getMarkedOccurrences()) {
                add(m, r.getStartOffset(), Kind.OCCURRENCE);
            }
            for (int off : bookmarks.apply(0)) {
                add(m, off, Kind.BOOKMARK);
            }
            for (DocumentRange r : a.getMarkAllHighlightRanges()) {
                add(m, r.getStartOffset(), Kind.FIND);
            }
            markers = m;
            trackHeightForYs = -1;
        }
        return markers;
    }

    private static void add(List<Marker> m, int offset, Kind kind) {
        if (m.size() < MAX_MARKERS && offset >= 0) {
            m.add(new Marker(offset, kind));
        }
    }

    /** Track y of a document offset. */
    private int yOf(int offset, Rectangle track) {
        CodeArea a = view.area();
        int h = Math.max(1, a.getHeight());
        try {
            Rectangle r = a.modelToView2D(Math.min(offset, a.getDocument().getLength())).getBounds();
            return track.y + (int) ((long) r.y * track.height / h);
        } catch (BadLocationException | NullPointerException e) {
            return -1;
        }
    }

    private void layoutYs(Rectangle track) {
        List<Marker> m = markers();
        if (trackHeightForYs == track.height && ys.length == m.size()) {
            return;
        }
        ys = new int[m.size()];
        for (int i = 0; i < ys.length; i++) {
            ys[i] = yOf(m.get(i).offset(), track);
        }
        trackHeightForYs = track.height;
    }

    private Color colour(Kind k) {
        return switch (k) {
            case DIFF -> Theme.p().diffMarker();
            case OCCURRENCE -> Theme.p().iconMuted();
            case BOOKMARK -> Theme.p().accent();
            case FIND -> Theme.p().synFindMatchBorder();
            case CARET -> Theme.p().text();
        };
    }

    /** Index of the marker within 3 px of track y, or -1. */
    private int markerNear(int y) {
        for (int i = ys.length - 1; i >= 0; i--) {
            if (Math.abs(ys[i] + 1 - y) <= 3) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public String getToolTipText(MouseEvent e) {
        int i = markerNear(e.getY());
        if (i < 0) {
            return null;
        }
        Marker m = markers().get(i);
        int src = view.toSourceOffset(m.offset());
        return m.kind().label + (src >= 0 ? " · line " + view.sourceLineOfOffset(src) : "");
    }

    private final class UI extends FlatScrollBarUI {
        @Override
        public void paint(Graphics g, JComponent c) {
            super.paint(g, c);
            Rectangle track = getTrackBounds();
            if (track == null || track.height <= 0 || view == null) {
                return;
            }
            layoutYs(track);
            Graphics2D g2 = (Graphics2D) g.create();
            List<Marker> m = markers();
            int x = track.x + 2;
            int w = Math.max(2, track.width - 4);
            for (int i = 0; i < ys.length; i++) {
                if (ys[i] >= 0) {
                    g2.setColor(colour(m.get(i).kind()));
                    g2.fillRect(x, ys[i], w, 2);
                }
            }
            int caret = yOf(view.area().getCaretPosition(), track);
            if (caret >= 0) {
                g2.setColor(colour(Kind.CARET));
                g2.fillRect(track.x, caret, track.width, 1);
            }
            g2.dispose();
        }

        @Override
        protected TrackListener createTrackListener() {
            return new TrackListener() {
                @Override
                public void mousePressed(MouseEvent e) {
                    int i = markerNear(e.getY());
                    if (i >= 0 && javax.swing.SwingUtilities.isLeftMouseButton(e)) {
                        view.revealDisplayOffset(markers().get(i).offset(), true);
                        return;
                    }
                    super.mousePressed(e);
                }
            };
        }
    }
}

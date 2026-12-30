package com.javalens.fx.components.code;

import com.javalens.ui.common.text.LineIndex;
import com.javalens.ui.common.text.TextTools;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.scene.Cursor;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.util.Duration;

/** Mouse and keyboard over the text: the caret, the selection, links and the resting pointer. */
final class CodeInput {
    private static final int SCROLL_MS = 40;

    private final CodeView v;
    /** Text that a double or triple click took; dragging goes on in whole words or lines. */
    private int[] taken;
    private int clicks;
    private double x;
    private double y;
    private boolean inside;
    /** Column the caret wants to go back to when it moves through shorter lines. */
    private double column = -1;
    private final Timeline scroller = new Timeline(new KeyFrame(Duration.millis(SCROLL_MS), e -> dragScroll()));
    private final PauseTransition rest = new PauseTransition();

    CodeInput(CodeView v) {
        this.v = v;
        scroller.setCycleCount(Timeline.INDEFINITE);
        rest.setOnFinished(e -> {
            int at = inside ? v.offsetUnder(x, y) : -1;
            if (at < 0) {
                away();
            } else if (v.onRest != null) {
                v.onRest.accept(at);
            }
        });
        v.canvas.addEventHandler(MouseEvent.MOUSE_PRESSED, this::pressed);
        v.canvas.addEventHandler(MouseEvent.MOUSE_DRAGGED, this::dragged);
        v.canvas.addEventHandler(MouseEvent.MOUSE_RELEASED, e -> scroller.stop());
        v.canvas.addEventHandler(MouseEvent.MOUSE_CLICKED, this::clicked);
        v.canvas.addEventHandler(MouseEvent.MOUSE_MOVED, this::moved);
        v.canvas.addEventHandler(MouseEvent.MOUSE_EXITED, e -> {
            inside = false;
            v.hoverPinned(-1);
            v.hoverHint(-1);
            endLink();
            away();
        });
        v.addEventHandler(KeyEvent.KEY_PRESSED, this::key);
        v.addEventHandler(KeyEvent.KEY_RELEASED, e -> {
            if (e.getCode() == KeyCode.CONTROL) {
                endLink();
            }
        });
        v.addEventHandler(ContextMenuEvent.CONTEXT_MENU_REQUESTED, this::menu);
        v.focusedProperty().addListener(o -> {
            endLink();
            away();
            v.requestLayout();
        });
    }

    /** The pointer no longer rests: what was shown for it goes away. */
    void away() {
        rest.stop();
        if (v.onAway != null) {
            v.onAway.run();
        }
    }

    private void endLink() {
        if (v.onLinkHover != null) {
            v.onLinkHover.accept(-1);
        }
        v.setLink(-1, -1);
        v.canvas.setCursor(Cursor.TEXT);
    }

    // ------------------------------------------------------------------ mouse

    private void pressed(MouseEvent e) {
        v.requestFocus();
        away();
        int pinned = v.pinnedAt(e.getY());
        if (pinned >= 0) {
            if (e.getButton() == MouseButton.PRIMARY) {
                v.goTo(pinned, 0, false);
            }
            clicks = 0;
            return;
        }
        int hint = v.hintAt(e.getX(), e.getY());
        if (hint >= 0 && e.getButton() == MouseButton.PRIMARY) {
            clicks = 0;
            v.onHint.clicked(hint, e.isControlDown());
            return;
        }
        int at = v.offsetAt(e.getX(), e.getY());
        if (e.getButton() == MouseButton.SECONDARY) {
            if (at < v.selectionStart() || at > v.selectionEnd() || !v.hasSelection()) {
                v.caretTo(at, false);
            }
            return;
        }
        if (e.getButton() != MouseButton.PRIMARY) {
            return;
        }
        column = -1;
        clicks = e.getClickCount();
        taken = null;
        if (clicks == 2) {
            taken = TextTools.wordAt(v.document().text(), at);
        } else if (clicks >= 3) {
            taken = line(at);
        }
        if (taken != null) {
            v.setSelection(taken[0], taken[1]);
        } else {
            v.caretTo(at, e.isShiftDown());
        }
    }

    /** A line with its line break. */
    private int[] line(int at) {
        LineIndex li = v.document().lines();
        int l = li.lineOf(at);
        return new int[]{li.start(l), l + 1 < li.lines() ? li.start(l + 1) : li.end(l)};
    }

    private void dragged(MouseEvent e) {
        if (e.getButton() != MouseButton.PRIMARY || clicks == 0) {
            return;
        }
        x = e.getX();
        y = e.getY();
        select();
        if (y < 0 || y > v.getHeight() || x < v.gutterWidth() || x > v.gutterWidth() + v.viewWidth()) {
            scroller.play();
        } else {
            scroller.stop();
        }
    }

    private void select() {
        int at = v.offsetAt(x, y);
        if (taken == null) {
            v.caretTo(at, true);
            return;
        }
        int[] now = clicks == 2 ? TextTools.wordAt(v.document().text(), at) : line(at);
        now = now == null ? new int[]{at, at} : now;
        if (now[0] < taken[0]) {
            v.setSelection(taken[1], now[0]);
        } else {
            v.setSelection(taken[0], Math.max(taken[1], now[1]));
        }
    }

    private void dragScroll() {
        double row = v.grid.font.rowHeight;
        double dy = y < 0 ? y - row : y > v.getHeight() ? y - v.getHeight() + row : 0;
        double dx = x < v.gutterWidth() ? -2 * row : x > v.gutterWidth() + v.viewWidth() ? 2 * row : 0;
        v.scrollBy(Math.max(-8 * row, Math.min(8 * row, dy)), dx);
        select();
    }

    private void clicked(MouseEvent e) {
        if (e.getButton() == MouseButton.PRIMARY && e.isControlDown() && e.isStillSincePress() && v.onLink != null
                && v.pinnedAt(e.getY()) < 0) {
            int at = v.offsetUnder(e.getX(), e.getY());
            if (at >= 0) {
                endLink();
                v.onLink.accept(at);
            }
        }
    }

    private void moved(MouseEvent e) {
        x = e.getX();
        y = e.getY();
        inside = true;
        int pinned = v.pinnedAt(y);
        v.hoverPinned(pinned < 0 ? -1 : (int) (y / v.grid.font.rowHeight));
        if (pinned >= 0) {
            v.canvas.setCursor(Cursor.HAND);
            away();
            return;
        }
        int hint = v.hintAt(x, y);
        v.hoverHint(hint);
        if (hint >= 0) {
            v.canvas.setCursor(Cursor.HAND);
            away();
            return;
        }
        if (e.isControlDown()) {
            away();
            link();
            return;
        }
        if (v.linkStart >= 0) {
            endLink();
        }
        v.canvas.setCursor(Cursor.TEXT);
        if (v.options.restMs() > 0) {
            rest.setDuration(Duration.millis(v.options.restMs()));
            rest.playFromStart();
        }
    }

    private void link() {
        int at = v.offsetUnder(x, y);
        if (at >= v.linkStart && at < v.linkEnd && at >= 0) {
            return;
        }
        v.setLink(-1, -1);
        if (v.onLinkHover != null) {
            v.onLinkHover.accept(at);
        }
    }

    private void menu(ContextMenuEvent e) {
        away();
        if (v.menu == null) {
            return;
        }
        if (e.isKeyboardTrigger()) {
            javafx.geometry.Bounds b = v.boundsOf(v.caret);
            v.openMenu(b == null ? e.getScreenX() : b.getMinX(), b == null ? e.getScreenY() : b.getMaxY());
        } else {
            v.openMenu(e.getScreenX(), e.getScreenY());
        }
        e.consume();
    }

    // ------------------------------------------------------------------ keyboard

    private void key(KeyEvent e) {
        KeyCode k = e.getCode();
        if (k == KeyCode.CONTROL) {
            away();
            if (inside) {
                link();
            }
            return;
        }
        if (k.isModifierKey()) {
            return;
        }
        away();
        if (e.isAltDown() || e.isMetaDown()) {
            return;
        }
        boolean ctrl = e.isControlDown();
        boolean shift = e.isShiftDown();
        boolean done = ctrl ? withCtrl(k, shift) : plain(k, shift);
        if (done) {
            e.consume();
        }
    }

    private boolean plain(KeyCode k, boolean shift) {
        String s = v.document().text();
        LineIndex li = v.document().lines();
        int page = Math.max(1, v.visibleRows() - 1);
        switch (k) {
            case LEFT -> to(!shift && v.hasSelection() ? v.selectionStart() : before(s, v.caret), shift);
            case RIGHT -> to(!shift && v.hasSelection() ? v.selectionEnd() : after(s, v.caret), shift);
            case UP -> rows(-1, shift);
            case DOWN -> rows(1, shift);
            case PAGE_UP -> page(-page, shift);
            case PAGE_DOWN -> page(page, shift);
            case HOME -> {
                int l = li.lineOf(v.caret);
                int text = li.start(l);
                while (text < li.end(l) && s.charAt(text) <= ' ') {
                    text++;
                }
                to(v.caret == text ? li.start(l) : text, shift); // first to the text, then to the edge
            }
            case END -> to(li.end(li.lineOf(v.caret)), shift);
            case SUBTRACT -> v.foldAtCaret(true);
            case ADD -> v.foldAtCaret(false);
            case DIVIDE -> v.foldAll(true);
            case MULTIPLY -> v.foldAll(false);
            default -> {
                return false;
            }
        }
        return true;
    }

    private boolean withCtrl(KeyCode k, boolean shift) {
        String s = v.document().text();
        switch (k) {
            case LEFT -> to(TextTools.previousWord(s, v.caret), shift);
            case RIGHT -> to(TextTools.nextWord(s, v.caret), shift);
            case HOME -> to(0, shift);
            case END -> to(s.length(), shift);
            case UP -> v.scrollBy(-v.grid.font.rowHeight, 0);
            case DOWN -> v.scrollBy(v.grid.font.rowHeight, 0);
            case A -> v.selectAll();
            case C, INSERT -> v.copy();
            case OPEN_BRACKET -> v.toMatchingBracket(shift);
            default -> {
                return false;
            }
        }
        return true;
    }

    private static int before(String s, int at) {
        return at == 0 ? 0 : at > 1 && Character.isLowSurrogate(s.charAt(at - 1)) ? at - 2 : at - 1;
    }

    private static int after(String s, int at) {
        return at >= s.length() ? s.length() : at + (Character.isHighSurrogate(s.charAt(at)) && at + 1 < s.length() ? 2 : 1);
    }

    private void to(int offset, boolean keepAnchor) {
        column = -1;
        v.caretTo(offset, keepAnchor);
    }

    private void page(int n, boolean shift) {
        v.scrollBy(n * v.grid.font.rowHeight, 0);
        rows(n, shift);
    }

    private void rows(int n, boolean shift) {
        LineIndex li = v.document().lines();
        int line = li.lineOf(v.caret);
        if (column < 0) {
            column = v.grid.xOf(line, v.caret);
        }
        double wish = column;
        int row = v.grid.rows.row(line);
        int step = n < 0 ? -1 : 1;
        for (int left = Math.abs(n); left > 0; ) {
            int next = row + step;
            while (next >= 0 && next < v.grid.rows.rows() && v.grid.rows.isHint(next)) {
                next += step;
            }
            if (next < 0 || next >= v.grid.rows.rows()) {
                break;
            }
            row = next;
            left--;
        }
        v.caretTo(v.grid.offsetAt(v.grid.rows.line(row), wish), shift);
        column = wish;
    }
}

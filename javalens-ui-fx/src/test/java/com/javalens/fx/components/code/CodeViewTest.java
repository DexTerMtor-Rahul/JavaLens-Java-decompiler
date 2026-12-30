package com.javalens.fx.components.code;

import com.javalens.fx.Fx;
import com.javalens.fx.components.Menus;
import com.javalens.fx.theme.AppTheme;
import com.javalens.ui.common.text.CodeDocument;
import com.javalens.ui.common.text.TextFinder;
import com.javalens.ui.common.theme.ThemePalette;
import javafx.scene.Node;
import javafx.scene.control.ScrollBar;
import javafx.scene.input.Clipboard;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CodeViewTest {
    private static final String CLASS = "package demo;\n\nimport java.util.List;\nimport java.util.Map;\n\npublic class Shop {\n   private int count;\n\n"
            + "   int add(int n) {\n      if (n > 0) {\n         count = count + n;\n      }\n      return count;\n   }\n\n"
            + "   int many() {\n" + "      count++;\n".repeat(200) + "      return count;\n   }\n}\n";

    private CodeView v;

    private void make() {
        v = new CodeView(AppTheme.codeColors(ThemePalette.DARK));
    }

    private void show() {
        make();
        open();
    }

    private void open() {
        v.setOptions(new CodeOptions(LineNumbers.BOTH, true, true, true, 3, true, 0));
        v.setDocument(CodeDocument.java(CLASS, new int[0]));
        Fx.show(new StackPane(v), 800, 400);
        v.requestFocus();
    }

    private double x(int offset) {
        return v.localBoundsOf(offset).getMinX() + 1;
    }

    private double y(int offset) {
        return v.localBoundsOf(offset).getMinY() + 2;
    }

    private void click(int offset, int times, KeyCode... held) {
        Fx.clickAt(v.canvas, x(offset), y(offset), times, held);
    }

    private static int at(String part) {
        return CLASS.indexOf(part);
    }

    // ------------------------------------------------------------------ mouse

    @Test
    void clicksPlaceTheCaretAndSelectWordsAndLines() {
        Fx.run(() -> {
            show();
            click(at("add") + 1, 1);
            assertThat(v.caret()).isEqualTo(at("add") + 1);
            assertThat(v.hasSelection()).isFalse();
            click(at("add") + 1, 2);
            assertThat(v.selectedText()).isEqualTo("add");
            click(at("add") + 1, 3);
            assertThat(v.selectedText()).isEqualTo("   int add(int n) {\n");
            click(at("private"), 1);
            click(at("count;") + 5, 1, KeyCode.SHIFT);
            assertThat(v.selectedText()).isEqualTo("private int count");
        });
    }

    @Test
    void draggingSelectsAndGoesOnBeyondTheEdge() {
        Fx.run(() -> {
            show();
            int from = at("private");
            Fx.mouseAt(MouseEvent.MOUSE_PRESSED, v.canvas, x(from), y(from), MouseButton.PRIMARY, 1);
            Fx.mouseAt(MouseEvent.MOUSE_DRAGGED, v.canvas, x(at("add")), y(at("add")), MouseButton.PRIMARY, 1);
            assertThat(v.selectedText()).isEqualTo(CLASS.substring(from, at("add")));
            double beside = x(at("add"));
            Fx.mouseAt(MouseEvent.MOUSE_DRAGGED, v.canvas, beside, v.getHeight() + 40, MouseButton.PRIMARY, 1);
            Fx.await("it scrolls while the button is held", () -> v.scrollY > 100);
            Fx.mouseAt(MouseEvent.MOUSE_RELEASED, v.canvas, beside, v.getHeight() + 40, MouseButton.PRIMARY, 1);
            double stopped = v.scrollY;
            Fx.await("a moment", () -> true);
            assertThat(v.scrollY).isEqualTo(stopped);
            assertThat(v.selectionEnd()).isGreaterThan(at("return count"));
        });
    }

    @Test
    void draggingBackwardsFromADoubleClickKeepsTheWord() {
        Fx.run(() -> {
            show();
            int from = at("add") + 1;
            Fx.mouseAt(MouseEvent.MOUSE_PRESSED, v.canvas, x(from), y(from), MouseButton.PRIMARY, 2);
            int to = at("private") + 2;
            Fx.mouseAt(MouseEvent.MOUSE_DRAGGED, v.canvas, x(to), y(to), MouseButton.PRIMARY, 2);
            assertThat(v.selectedText()).startsWith("private").endsWith("add");
        });
    }

    @Test
    void ctrlShowsLinksAndAClickFollowsThem() {
        Fx.run(() -> {
            show();
            List<Integer> asked = new ArrayList<>();
            List<Integer> followed = new ArrayList<>();
            v.setOnLinkHover(o -> {
                asked.add(o);
                if (o >= 0) {
                    v.setLink(at("add"), at("add") + 3);
                }
            });
            v.setOnLink(followed::add);
            Fx.mouseAt(MouseEvent.MOUSE_MOVED, v.canvas, x(at("add")), y(at("add")), MouseButton.NONE, 0, KeyCode.CONTROL);
            assertThat(asked).containsExactly(at("add"));
            assertThat(v.canvas.getCursor()).isEqualTo(javafx.scene.Cursor.HAND);
            click(at("add"), 1, KeyCode.CONTROL);
            assertThat(followed).containsExactly(at("add"));
            assertThat(v.canvas.getCursor()).isEqualTo(javafx.scene.Cursor.TEXT);
            Fx.mouseAt(MouseEvent.MOUSE_MOVED, v.canvas, 700, 390, MouseButton.NONE, 0, KeyCode.CONTROL);
            assertThat(asked).as("beside the text").endsWith(-1);
        });
    }

    @Test
    void aRightClickOutsideTheSelectionMovesTheCaretFirst() {
        Fx.run(() -> {
            show();
            v.setMenu(() -> List.of(Menus.item(null, "Copy", null, () -> { })));
            click(at("add"), 2);
            Fx.mouseAt(MouseEvent.MOUSE_PRESSED, v.canvas, x(at("add")), y(at("add")), MouseButton.SECONDARY, 1);
            assertThat(v.selectedText()).as("inside: kept for Copy").isEqualTo("add");
            Fx.mouseAt(MouseEvent.MOUSE_PRESSED, v.canvas, x(at("private")), y(at("private")), MouseButton.SECONDARY, 1);
            assertThat(v.hasSelection()).isFalse();
            assertThat(v.caret()).isEqualTo(at("private"));
        });
    }

    // ------------------------------------------------------------------ keyboard

    @Test
    void keysMoveSelectAndCopy() {
        Fx.run(() -> {
            show();
            v.goTo(8, 7, false);
            Fx.press(v, KeyCode.RIGHT, KeyCode.CONTROL, KeyCode.SHIFT);
            assertThat(v.selectedText()).isEqualTo("add");
            Fx.press(v, KeyCode.C, KeyCode.CONTROL);
            assertThat(Clipboard.getSystemClipboard().getString()).isEqualTo("add");
            Fx.press(v, KeyCode.LEFT);
            assertThat(v.caret()).as("to the start of the selection").isEqualTo(at("add"));
            Fx.press(v, KeyCode.C, KeyCode.CONTROL);
            assertThat(Clipboard.getSystemClipboard().getString()).as("no selection: the line").isEqualTo("   int add(int n) {\n");
            Fx.press(v, KeyCode.HOME);
            assertThat(v.caret()).isEqualTo(at("int add"));
            Fx.press(v, KeyCode.HOME);
            assertThat(v.caret()).isEqualTo(at("int add") - 3);
            Fx.press(v, KeyCode.A, KeyCode.CONTROL);
            assertThat(v.selectedText()).isEqualTo(CLASS);
            assertThat(v.scrollY).as("the view stays").isZero();
        });
    }

    @Test
    void goingFarToTheRightShowsThePlace() {
        Fx.run(() -> {
            show();
            v.setDocument(CodeDocument.of(com.javalens.ui.common.text.Language.PLAIN, "short\n" + "x".repeat(400) + "match\nshort", new int[0]));
            Fx.layout(v);
            v.goTo(1, 405, true);
            assertThat(v.scrollX).isPositive();
            assertThat(v.grid.xOf(1, v.caret()) - v.scrollX).isBetween(0.0, v.getWidth());
            v.goTo(1, 3, true);
            assertThat(v.scrollX).as("no further than needed").isZero();
        });
    }

    @Test
    void upAndDownRememberTheColumnOverShortLines() {
        Fx.run(() -> {
            show();
            v.goTo(6, 14, false);
            Fx.press(v, KeyCode.DOWN);
            Fx.press(v, KeyCode.DOWN);
            assertThat(v.caretLine()).isEqualTo(8);
            assertThat(v.caret() - v.document().lines().start(8)).isEqualTo(14);
        });
    }

    @Test
    void ctrlUpAndDownScrollWithoutTheCaretAndCtrlBracketJumps() {
        Fx.run(() -> {
            show();
            v.goTo(8, CLASS.indexOf('{', at("add")) - v.document().lines().start(8), false);
            int open = v.caret();
            Fx.press(v, KeyCode.DOWN, KeyCode.CONTROL);
            assertThat(v.scrollY).isPositive();
            assertThat(v.caret()).isEqualTo(open);
            Fx.press(v, KeyCode.OPEN_BRACKET, KeyCode.CONTROL);
            assertThat(CLASS.charAt(v.caret())).isEqualTo('}');
            Fx.press(v, KeyCode.OPEN_BRACKET, KeyCode.CONTROL);
            assertThat(v.caret()).as("and back").isEqualTo(open);
        });
    }

    @Test
    void theNumberPadFolds() {
        Fx.run(() -> {
            show();
            int rows = v.rowCount();
            v.goTo(10, 0, false);
            Fx.press(v, KeyCode.SUBTRACT);
            assertThat(v.rowCount()).isLessThan(rows);
            assertThat(v.caretLine()).as("the caret is not lost in the fold").isEqualTo(9);
            Fx.press(v, KeyCode.ADD);
            assertThat(v.rowCount()).isEqualTo(rows);
            Fx.press(v, KeyCode.DIVIDE);
            assertThat(v.rowCount()).isLessThan(30);
            Fx.press(v, KeyCode.MULTIPLY);
            assertThat(v.rowCount()).isEqualTo(rows);
        });
    }

    // ------------------------------------------------------------------ places

    @Test
    void goingToAHiddenLineOpensItsFoldAndKeepsItBelowThePinnedLines() {
        Fx.run(() -> {
            show();
            v.foldAll(true);
            v.goTo(120, 6, false);
            v.layout();
            assertThat(v.grid.rows.isVisible(120)).isTrue();
            assertThat(v.pinned).as("class and method").hasSize(2);
            assertThat(v.localBoundsOf(v.caret()).getMinY()).isGreaterThanOrEqualTo(2 * v.grid.font.rowHeight - 0.5);
            CodeView.Scroll at = v.scroll();
            v.setFontSize(18);
            assertThat(v.scroll().line()).as("zoom keeps the place").isEqualTo(at.line());
        });
    }

    @Test
    void aPlaceAskedForBeforeTheFirstLayoutIsShownThen() {
        Fx.run(() -> {
            make();
            v.setDocument(CodeDocument.java(CLASS, new int[0]));
            v.goTo(150, 0, true);
            Fx.show(new StackPane(v), 800, 400);
            assertThat(v.boundsOf(v.caret())).isNotNull();
        });
    }

    @Test
    void aPinnedLineLeadsToItsPlace() {
        Fx.run(() -> {
            show();
            v.goTo(120, 0, true);
            v.layout();
            int method = v.pinnedAt(v.grid.font.rowHeight + 2);
            assertThat(v.document().lines().line(method)).contains("many()");
            Fx.clickAt(v.canvas, v.gutterWidth() + 60, v.grid.font.rowHeight + 2, 1);
            assertThat(v.caretLine()).isEqualTo(method);
        });
    }

    // ------------------------------------------------------------------ gutter, matches, scroll bar

    @Test
    void theGutterBookmarksFoldsAndSwitchesNumbers() {
        Fx.run(() -> {
            List<Integer> marked = new ArrayList<>();
            int[] numbers = {0};
            make();
            v.setOnBookmark(marked::add);
            v.setOnNumbers(() -> numbers[0]++);
            open();
            int[] original = new int[v.document().lines().lines()];
            original[8] = 42;
            v.setDocument(CodeDocument.java(CLASS, original));
            v.layout();
            Node gutter = v.lookupAll("*").stream().filter(n -> n != v.canvas && n.getOnMouseMoved() != null).findFirst().orElseThrow();
            double h = v.grid.font.rowHeight;
            Fx.clickAt(gutter, 5, 8 * h + 3, 1);
            assertThat(marked).containsExactly(8);
            Fx.clickAt(gutter, CodeView.MARK_COLUMN + 10, 8 * h + 3, 1);
            assertThat(numbers[0]).isEqualTo(1);
            int rows = v.rowCount();
            Fx.clickAt(gutter, v.gutterWidth() - 8, 8 * h + 3, 1);
            assertThat(v.rowCount()).isLessThan(rows);
            Fx.mouseAt(MouseEvent.MOUSE_MOVED, gutter, CodeView.MARK_COLUMN + 10, 8 * h + 3, MouseButton.NONE, 0);
            assertThat(com.javalens.fx.components.Tips.text(gutter)).contains("Line 9, original line 42");
        });
    }

    @Test
    void matchesAreMarkedAndTheThumbDragsAlsoWhereAMarkerIsBelowIt() {
        Fx.run(() -> {
            show();
            TextFinder.Matches m = TextFinder.find(CLASS, new TextFinder.Query("count", true, true, false), () -> false);
            v.setMatches(m, 0);
            v.layout();
            ScrollBar bar = (ScrollBar) v.lookup(".scroll-bar:vertical");
            Node thumb = bar.lookup(".thumb");
            double before = v.scrollY;
            int caret = v.caret();
            Fx.mouseAt(MouseEvent.MOUSE_PRESSED, thumb, 5, 10, MouseButton.PRIMARY, 1);
            assertThat(v.scrollY).as("pressing the thumb doesn't jump to the marker").isEqualTo(before);
            Fx.mouseAt(MouseEvent.MOUSE_DRAGGED, thumb, 5, 60, MouseButton.PRIMARY, 1);
            assertThat(v.scrollY).isGreaterThan(before);
            assertThat(v.caret()).isEqualTo(caret);
            v.setBookmarks(new BitSet());
            v.clearMatches();
        });
    }
}

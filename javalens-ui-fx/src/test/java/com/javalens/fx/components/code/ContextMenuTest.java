package com.javalens.fx.components.code;

import com.javalens.fx.Fx;
import com.javalens.fx.components.Menus;
import com.javalens.fx.components.RowActions;
import com.javalens.fx.components.RowContent;
import com.javalens.fx.components.Rows;
import com.javalens.fx.components.TabStrip;
import com.javalens.fx.theme.AppTheme;
import com.javalens.ui.common.text.CodeDocument;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** A menu closes on a click anywhere else, also on the control it was opened from. */
class ContextMenuTest {
    private static final String CODE = "class Shop {\n   int count;\n   int price;\n}\n";

    private final List<String> log = new ArrayList<>();

    private List<MenuItem> items() {
        return new ArrayList<>(List.of(
                Menus.item((String) null, "Copy", null, () -> log.add("copy")),
                Menus.sub(null, "More", List.of(Menus.item((String) null, "Copy Line", null, () -> log.add("line"))))));
    }

    private static List<ContextMenu> open() {
        return Window.getWindows().stream().filter(ContextMenu.class::isInstance).map(ContextMenu.class::cast).toList();
    }

    /** All that the right button sends, in the order Windows sends it. */
    private static void rightClick(Node n, double x, double y) {
        Fx.mouseAt(MouseEvent.MOUSE_PRESSED, n, x, y, MouseButton.SECONDARY, 1);
        Fx.mouseAt(MouseEvent.MOUSE_RELEASED, n, x, y, MouseButton.SECONDARY, 1);
        Fx.mouseAt(MouseEvent.MOUSE_CLICKED, n, x, y, MouseButton.SECONDARY, 1);
        askForMenu(n, x, y, false);
    }

    private static void askForMenu(Node n, double x, double y, boolean keyboard) {
        var at = n.localToScene(x, y);
        var screen = n.localToScreen(x, y);
        Event.fireEvent(n, new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, at.getX(), at.getY(), screen.getX(), screen.getY(),
                keyboard, new PickResult(n, at.getX(), at.getY())));
    }

    private CodeView code() {
        CodeView v = new CodeView(AppTheme.codeColors(AppTheme.palette()));
        v.setOptions(new CodeOptions(LineNumbers.BOTH, true, true, true, 3, true, 0));
        v.setDocument(CodeDocument.java(CODE, new int[0]));
        v.setMenu(this::items);
        v.setGutterMenu(this::items);
        Fx.show(new StackPane(v), 800, 400);
        v.requestFocus();
        return v;
    }

    private static void clickCode(CodeView v, int offset) {
        var b = v.localBoundsOf(offset);
        Fx.clickAt(v.canvas, b.getMinX() + 1, b.getMinY() + 2, 1);
    }

    private static Canvas page(Node view) {
        return (Canvas) view.lookupAll("Canvas").iterator().next();
    }

    @Test
    void aClickInTheCodeClosesTheMenuAndPlacesTheCaret() {
        Fx.run(() -> {
            CodeView v = code();
            rightClick(v.canvas, 300, 100);
            assertThat(open()).hasSize(1);
            clickCode(v, CODE.indexOf("price"));
            assertThat(open()).isEmpty();
            assertThat(v.caret()).isEqualTo(CODE.indexOf("price"));
            assertThat(log).isEmpty();
        });
    }

    @Test
    void anOpenSubMenuClosesToo() {
        Fx.run(() -> {
            CodeView v = code();
            rightClick(v.canvas, 300, 100);
            Node more = open().get(0).getItems().get(1).getStyleableNode();
            Fx.mouseAt(MouseEvent.MOUSE_ENTERED, more, 5, 5, MouseButton.NONE, 0);
            more.requestFocus();
            Fx.press(more, KeyCode.RIGHT);
            Fx.await("the sub menu is open", () -> open().size() == 2);
            clickCode(v, 0);
            assertThat(open()).isEmpty();
        });
    }

    @Test
    void aSecondRightClickMovesTheMenu() {
        Fx.run(() -> {
            CodeView v = code();
            rightClick(v.canvas, 300, 100);
            ContextMenu first = open().get(0);
            rightClick(v.canvas, 400, 200);
            assertThat(open()).hasSize(1).doesNotContain(first);
        });
    }

    @Test
    void askingAgainFromTheKeyboardLeavesOneMenu() {
        Fx.run(() -> {
            CodeView v = code();
            askForMenu(v, 100, 50, true);
            askForMenu(v, 100, 50, true);
            assertThat(open()).hasSize(1);
            ListView<String> list = list();
            askForMenu(list, 100, 50, true);
            askForMenu(list, 100, 50, true);
            assertThat(open()).filteredOn(m -> m.getOwnerNode() == list).hasSize(1);
        });
    }

    @Test
    void anItemStillRunsOnce() {
        Fx.run(() -> {
            CodeView v = code();
            rightClick(v.canvas, 300, 100);
            Fx.click(open().get(0).getItems().get(0).getStyleableNode());
            assertThat(log).containsExactly("copy");
            assertThat(open()).isEmpty();
        });
    }

    @Test
    void theMenuOfTheLineNumbersCloses() {
        Fx.run(() -> {
            CodeView v = code();
            Node gutter = v.getChildrenUnmodifiable().stream().filter(n -> n.getOnContextMenuRequested() != null).findFirst().orElseThrow();
            rightClick(gutter, 5, 10);
            assertThat(open()).hasSize(1);
            Fx.clickAt(gutter, 20, 30, 1);
            assertThat(open()).isEmpty();
            rightClick(gutter, 5, 10);
            clickCode(v, 0);
            assertThat(open()).isEmpty();
        });
    }

    @Test
    void theMenuOfTheHexViewCloses() {
        Fx.run(() -> {
            HexView v = new HexView(AppTheme.codeColors(AppTheme.palette()));
            v.setData(new byte[1000]);
            v.setMenu(this::items);
            Fx.show(new StackPane(v), 800, 400);
            rightClick(page(v), 200, 100);
            assertThat(open()).hasSize(1);
            Fx.clickAt(page(v), 200, 40, 1);
            assertThat(open()).isEmpty();
        });
    }

    private ListView<String> list() {
        ListView<String> v = Rows.list("Results", s -> RowContent.of(null, s), new RowActions<String>().menu(s -> items()));
        v.getItems().setAll("a", "b");
        Fx.show(new StackPane(v), 300, 200);
        v.getSelectionModel().select("a");
        return v;
    }

    @Test
    void theMenuOfAListClosesOnARowAndOnTheEmptyPart() {
        Fx.run(() -> {
            ListView<String> v = list();
            Node[] rows = v.lookupAll(".indexed-cell").toArray(new Node[0]);
            for (Node target : List.of(rows[1], rows[rows.length - 1])) {
                rightClick(rows[0], 20, 5);
                assertThat(open()).hasSize(1);
                Fx.clickAt(target, 20, 5, 1);
                assertThat(open()).isEmpty();
            }
        });
    }

    @Test
    void theMenuOfATabClosesOnTheSameTab() {
        Fx.run(() -> {
            TabStrip s = new TabStrip("Open files");
            s.tabs().add(new TabStrip.Tab("a", null, "a", null, null, false, false, true, null));
            s.setMenu(t -> items());
            Fx.show(new VBox(s), 600, 200);
            Node tab = s.lookup(".jl-tab");
            rightClick(tab, 10, 10);
            assertThat(open()).hasSize(1);
            Fx.clickAt(tab, 12, 12, 1);
            assertThat(open()).isEmpty();
        });
    }
}

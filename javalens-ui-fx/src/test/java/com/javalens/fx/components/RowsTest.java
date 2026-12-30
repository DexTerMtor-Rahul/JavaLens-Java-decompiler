package com.javalens.fx.components;

import com.javalens.fx.Fx;
import javafx.scene.Node;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.StackPane;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** The keys are the same in every list and tree of the application. */
class RowsTest {
    private final List<String> log = new ArrayList<>();

    private RowActions<String> actions() {
        return new RowActions<String>().onSelect(s -> log.add("select " + s))
                .onOpen(s -> log.add("open " + s)).onOpenBeside(s -> log.add("beside " + s))
                .menu(s -> List.of(Menus.item((String) null, "Copy " + s.get(0), null, () -> { })))
                .onDelete(s -> log.add("delete " + s)).onEscape(() -> log.add("escape")).onType(s -> log.add("type " + s));
    }

    private static ListView<String> list(RowActions<String> a, String... items) {
        ListView<String> v = Rows.list("Results", s -> RowContent.of(null, s).detail("detail"), a);
        v.getItems().setAll(items);
        Fx.show(new StackPane(v), 300, 200);
        return v;
    }

    private static Node cell(Node v, String name) {
        return v.lookupAll(".indexed-cell").stream().filter(c -> c instanceof IndexedCell<?> i && !i.isEmpty() && name.equals(i.getItem()))
                .findFirst().orElseThrow();
    }

    @Test
    void keysOfAList() {
        Fx.run(() -> {
            ListView<String> v = list(actions(), "a", "b");
            v.getSelectionModel().select("b");
            Fx.press(v, KeyCode.ENTER);
            Fx.press(v, KeyCode.ENTER, KeyCode.CONTROL);
            Fx.press(v, KeyCode.DELETE);
            Fx.press(v, KeyCode.ESCAPE);
            Fx.type(v, "x");
            Fx.type(v, " "); // selects in a list, is not the start of a filter
            assertThat(log).containsExactly("select b", "open b", "beside b", "delete [b]", "escape", "type x");
        });
    }

    @Test
    void copiesWhatTheRowShows() {
        Fx.run(() -> {
            ListView<String> v = list(actions().many(), "a", "b", "c");
            v.getSelectionModel().selectIndices(0, 2);
            Fx.press(v, KeyCode.C, KeyCode.CONTROL);
            assertThat(Clipboard.getSystemClipboard().getString()).isEqualTo("a  detail\nc  detail");
        });
        Fx.run(() -> {
            ListView<String> v = list(actions().copy(s -> "full." + s), "a");
            v.getSelectionModel().select(0);
            Fx.press(v, KeyCode.C, KeyCode.CONTROL);
            assertThat(Clipboard.getSystemClipboard().getString()).isEqualTo("full.a");
        });
    }

    @Test
    void theMenuOpensFromTheKeyboardUnderTheRow() {
        Fx.run(() -> {
            ListView<String> v = list(actions(), "a", "b");
            v.getSelectionModel().select("b");
            v.fireEvent(new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, 0, 0, 0, 0, true, null));
            assertThat(Window.getWindows()).hasSize(2);
            Node row = cell(v, "b");
            Window menu = Window.getWindows().get(1);
            assertThat(menu.getY() + 40).isGreaterThan(row.localToScreen(row.getBoundsInLocal()).getMaxY());
        });
    }

    /** In a very small window the rows would otherwise be painted over the panel below. */
    @Test
    void aListWithoutRoomShowsNoRows() {
        Fx.run(() -> {
            ListView<String> v = list(actions(), "a", "b");
            Node rows = v.lookup(".virtual-flow");
            assertThat(rows.isVisible()).isTrue();
            v.setMinHeight(0);
            v.setMaxHeight(0);
            Fx.layout(v);
            assertThat(rows.isVisible()).isFalse();
            v.setMaxHeight(200);
            Fx.layout(v);
            assertThat(rows.isVisible()).isTrue();
            assertThat(cell(v, "b").isVisible()).isTrue();
        });
    }

    @Test
    void aDoubleClickOpensOnce() {
        Fx.run(() -> {
            ListView<String> v = list(actions(), "a", "b");
            Fx.click(cell(v, "b"), 2, false);
            assertThat(log).containsExactly("select b", "open b");
        });
    }

    @Test
    void enterFoldsARowOfATreeThatOpensNothing() {
        Fx.run(() -> {
            TreeView<String> v = Rows.tree("Matches", s -> RowContent.of(null, s), actions().onOpen(s -> s.equals("line") && log.add("open")));
            TreeItem<String> file = new TreeItem<>("file");
            file.getChildren().add(new TreeItem<>("line"));
            v.getRoot().getChildren().add(file);
            Fx.show(new StackPane(v), 300, 200);
            v.getSelectionModel().select(file);
            Fx.press(v, KeyCode.ENTER);
            assertThat(file.isExpanded()).isTrue();
            v.getSelectionModel().select(1);
            Fx.press(v, KeyCode.ENTER);
            assertThat(log).contains("open");
            v.getSelectionModel().select(file);
            Fx.press(v, KeyCode.ENTER);
            assertThat(file.isExpanded()).isFalse();
        });
    }

    @Test
    void theRowTheUserIsOnStaysWhereItIsWhenOthersComeInAboveIt() {
        Fx.run(() -> {
            TreeView<String> v = Rows.tree("Matches", s -> RowContent.of(null, s), actions());
            IntStream.range(0, 30).forEach(i -> v.getRoot().getChildren().add(new TreeItem<>("row " + i)));
            Fx.show(new StackPane(v), 300, 200);
            v.getSelectionModel().select(2);
            Fx.layout(v);
            TreeItem<String> mine = v.getSelectionModel().getSelectedItem();
            VirtualFlow<?> flow = (VirtualFlow<?>) v.lookup(".virtual-flow");
            for (int n : new int[]{1, 40, 3}) {
                Rows.keepPlace(v, () -> addAbove(v, n));
                Fx.layout(v);
                assertThat(v.getSelectionModel().getSelectedItems()).containsExactly(mine);
                assertThat(v.getRow(mine) - flow.getFirstVisibleCell().getIndex()).as("as far down as before").isEqualTo(2);
            }
            for (int n : new int[]{5, 6}) { // two in a row, before anything is drawn
                Rows.keepPlace(v, () -> addAbove(v, n));
            }
            Fx.layout(v);
            assertThat(v.getRow(mine) - flow.getFirstVisibleCell().getIndex()).as("as far down as before").isEqualTo(2);

            v.scrollTo(70); // the user reads further down
            Fx.layout(v);
            Object top = flow.getFirstVisibleCell().getItem();
            Rows.keepPlace(v, () -> addAbove(v, 9));
            Fx.layout(v);
            assertThat(flow.getFirstVisibleCell().getItem()).isEqualTo(top);
            assertThat(v.getSelectionModel().getSelectedItems()).containsExactly(mine);

            Rows.keepPlace(v, () -> v.getRoot().getChildren().remove(mine));
            assertThat(v.getSelectionModel().isEmpty()).as("it is gone").isTrue();
        });
    }

    /** The first result is selected for the user; when better ones come in, those are what they see. */
    @Test
    void aListAtItsTopStaysThere() {
        Fx.run(() -> {
            TreeView<String> v = Rows.tree("Matches", s -> RowContent.of(null, s), actions());
            IntStream.range(0, 30).forEach(i -> v.getRoot().getChildren().add(new TreeItem<>("row " + i)));
            Fx.show(new StackPane(v), 300, 200);
            v.getSelectionModel().select(2);
            Fx.layout(v);
            TreeItem<String> mine = v.getSelectionModel().getSelectedItem();
            VirtualFlow<?> flow = (VirtualFlow<?>) v.lookup(".virtual-flow");
            for (int n : new int[]{1, 40, 3}) {
                Rows.keepTop(v, () -> addAbove(v, n));
                Rows.keepTop(v, () -> addAbove(v, n));
                Fx.layout(v);
                assertThat(flow.getFirstVisibleCell().getIndex()).isZero();
                assertThat(v.getSelectionModel().getSelectedItems()).containsExactly(mine);
            }
            v.scrollTo(20);
            Fx.layout(v);
            Object top = flow.getFirstVisibleCell().getItem();
            Rows.keepTop(v, () -> addAbove(v, 4));
            Fx.layout(v);
            assertThat(flow.getFirstVisibleCell().getItem()).as("the user has scrolled").isEqualTo(top);
        });
    }

    private static void addAbove(TreeView<String> v, int n) {
        v.getRoot().getChildren().addAll(0, IntStream.range(0, n).mapToObj(i -> new TreeItem<>("new " + v.getRoot().getChildren().size() + "." + i)).toList());
    }

    /** Fault of the Swing choosers: the selection moved out of view. */
    @Test
    void selectingKeepsTheRowInView() {
        Fx.run(() -> {
            ListView<String> v = list(new RowActions<>(), IntStream.range(0, 100).mapToObj(String::valueOf).toArray(String[]::new));
            VirtualFlow<?> flow = (VirtualFlow<?>) v.lookup(".virtual-flow");
            for (int i : new int[]{1, 5, 6, 7, 8, 9, 60, 59, 40, 39, 38, 37, 36, 35, 34, 99, 0}) {
                Rows.select(v, i);
                Fx.layout(v);
                assertThat(v.getSelectionModel().getSelectedIndex()).isEqualTo(i);
                Node row = cell(v, String.valueOf(i));
                double top = row.localToScene(0, 0).getY();
                double from = flow.localToScene(0, 0).getY();
                assertThat(top).as("row " + i).isBetween(from - 1, from + flow.getHeight() - row.getLayoutBounds().getHeight() + 1);
            }
            Rows.select(v, 500); // not there: nothing happens
            assertThat(v.getSelectionModel().getSelectedIndex()).isZero();
        });
    }
}

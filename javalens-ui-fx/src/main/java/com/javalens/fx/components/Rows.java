package com.javalens.fx.components;

import com.javalens.fx.theme.AppTheme;
import com.javalens.ui.common.theme.DesignTokens;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.Observable;
import javafx.geometry.Bounds;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Control;
import javafx.scene.control.FocusModel;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/** Lists and trees. Both show {@link RowContent} and behave as {@link RowActions} describes. */
public final class Rows {
    private Rows() {
    }

    public static <T> ListView<T> list(String name, Function<T, RowContent> content, RowActions<T> actions) {
        ListView<T> v = new ListView<>();
        v.getStyleClass().add("jl-rows");
        v.setAccessibleText(name);
        v.getSelectionModel().setSelectionMode(actions.many ? SelectionMode.MULTIPLE : SelectionMode.SINGLE);
        v.setCellFactory(x -> {
            RowView row = new RowView();
            ListCell<T> cell = new ListCell<>() {
                @Override
                protected void updateItem(T item, boolean empty) {
                    super.updateItem(item, empty);
                    fill(this, row, empty || item == null ? null : content.apply(item));
                }

                @Override
                protected double computePrefWidth(double height) {
                    return 0; // as wide as the list, never wider: long names end with "…" and show in full in the tooltip
                }
            };
            mouse(cell, row, cell::getItem, actions);
            return cell;
        });
        v.getSelectionModel().selectedItemProperty().addListener((o, was, now) -> {
            if (now != null) {
                actions.select.accept(now);
            }
        });
        startAtSelection(v, v.getSelectionModel()::getSelectedIndex, v.getFocusModel());
        hideWithoutRoom(v);
        keys(v, () -> List.copyOf(v.getSelectionModel().getSelectedItems()), content, actions, () -> { });
        return v;
    }

    /** The root item is not shown; its children are the first level. */
    public static <T> TreeView<T> tree(String name, Function<T, RowContent> content, RowActions<T> actions) {
        TreeView<T> v = new TreeView<>(new TreeItem<>());
        v.setShowRoot(false);
        v.getStyleClass().add("jl-rows");
        v.setAccessibleText(name);
        v.getSelectionModel().setSelectionMode(actions.many ? SelectionMode.MULTIPLE : SelectionMode.SINGLE);
        v.setCellFactory(x -> {
            RowView row = new RowView();
            TreeCell<T> cell = new TreeCell<>() {
                @Override
                protected void updateItem(T item, boolean empty) {
                    super.updateItem(item, empty);
                    fill(this, row, empty || item == null ? null : content.apply(item));
                }

                @Override
                protected double computePrefWidth(double height) {
                    return 0; // as wide as the list, never wider: long names end with "…" and show in full in the tooltip
                }
            };
            mouse(cell, row, cell::getItem, actions);
            return cell;
        });
        v.getSelectionModel().selectedItemProperty().addListener((o, was, now) -> {
            if (now != null && now.getValue() != null) {
                actions.select.accept(now.getValue());
            }
        });
        startAtSelection(v, v.getSelectionModel()::getSelectedIndex, v.getFocusModel());
        hideWithoutRoom(v);
        keys(v, () -> v.getSelectionModel().getSelectedItems().stream().filter(Objects::nonNull).map(TreeItem::getValue).toList(),
                content, actions, () -> {
                    TreeItem<T> at = v.getSelectionModel().getSelectedItem();
                    if (at != null && !at.isLeaf()) {
                        at.setExpanded(!at.isExpanded());
                    }
                });
        return v;
    }

    private static void fill(IndexedCell<?> cell, RowView row, RowContent c) {
        cell.setText(null);
        if (c == null) {
            cell.setGraphic(null);
            cell.setAccessibleText(null);
            return;
        }
        row.show(c);
        row.prefWidthProperty().unbind();
        cell.setGraphic(row);
        cell.setContentDisplay(javafx.scene.control.ContentDisplay.GRAPHIC_ONLY);
        cell.setAccessibleText(c.text());
    }

    private static <T> void mouse(IndexedCell<T> cell, RowView row, Supplier<T> item, RowActions<T> actions) {
        // The row fills its cell, so the count sits at the right edge.
        cell.widthProperty().addListener((o, a, w) -> stretch(cell, row));
        cell.graphicProperty().addListener((o, a, g) -> stretch(cell, row));
        cell.addEventFilter(MouseEvent.MOUSE_PRESSED, e -> {
            T t = item.get();
            if (t != null && e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2 && open(actions, t, e.isControlDown())) {
                e.consume();
            }
        });
        if (actions.oneClick) {
            cell.setCursor(Cursor.HAND);
        }
        cell.addEventHandler(MouseEvent.MOUSE_CLICKED, e -> {
            T t = item.get();
            if (t == null || e.getButton() != MouseButton.PRIMARY || e.getClickCount() != 1) {
                return;
            }
            if (actions.oneClick) {
                open(actions, t, e.isControlDown());
            } else {
                actions.click.accept(t);
            }
        });
        cell.setOnMouseEntered(e -> {
            RowContent c = row.content();
            Tips.set(cell, cell.isEmpty() || c == null ? null : c.tip() != null ? c.tip() : row.isCut() ? c.text() : null);
        });
    }

    private static void stretch(IndexedCell<?> cell, RowView row) {
        double before = 0;
        if (cell instanceof TreeCell<?> t && t.getTreeItem() != null) {
            // Same sum as the tree's own layout: an indent per level and the space of the arrow.
            int level = t.getTreeView().getTreeItemLevel(t.getTreeItem()) - (t.getTreeView().isShowRoot() ? 0 : 1);
            before = level * 16 + 20;
        }
        row.setPrefWidth(Math.max(0, cell.getWidth() - cell.snappedLeftInset() - cell.snappedRightInset() - before));
    }

    /**
     * JavaFX moves from the row with the focus and not from the selected one. It forgets that row
     * when the keyboard goes elsewhere, so back in the list the arrow keys would start at the top.
     */
    private static void startAtSelection(Control v, IntSupplier selected, FocusModel<?> focus) {
        v.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (focus.getFocusedIndex() < 0 && selected.getAsInt() >= 0) {
                focus.focus(selected.getAsInt());
            }
        });
    }

    /**
     * JavaFX doesn't lay out a list that has no height or width left, as in a very small window. The
     * rows it had before would stay on the screen, on top of what is next to the list.
     */
    private static void hideWithoutRoom(Control v) {
        v.layoutBoundsProperty().addListener((o, was, now) -> {
            Node rows = v.lookup(".virtual-flow");
            if (rows != null) {
                rows.setVisible(now.getHeight() > 2 * DesignTokens.SPACE_1 && now.getWidth() > 2 * DesignTokens.SPACE_1);
            }
        });
    }

    private static <T> boolean open(RowActions<T> a, T t, boolean beside) {
        return beside && a.openBeside != null ? a.openBeside.test(t) : a.open.test(t);
    }

    private static <T> void keys(Control v, Supplier<List<T>> selected, Function<T, RowContent> content, RowActions<T> a, Runnable fold) {
        v.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            List<T> now = selected.get();
            if (e.getCode() == KeyCode.ENTER && !now.isEmpty()) {
                if (!open(a, now.get(0), e.isControlDown())) {
                    fold.run();
                }
                e.consume();
            } else if (e.getCode() == KeyCode.C && e.isShortcutDown() && !e.isShiftDown() && !e.isAltDown() && !now.isEmpty()) {
                copy(now.stream().map(t -> a.copy != null ? a.copy.apply(t) : content.apply(t).text()).collect(Collectors.joining("\n")));
                e.consume();
            } else if (e.getCode() == KeyCode.DELETE && a.delete != null && !now.isEmpty()) {
                a.delete.accept(now);
                e.consume();
            } else if (e.getCode() == KeyCode.ESCAPE && a.escape != null) {
                a.escape.run();
                e.consume();
            }
        });
        v.addEventHandler(KeyEvent.KEY_TYPED, e -> {
            String s = e.getCharacter();
            if (a.type != null && !e.isControlDown() && !e.isAltDown() && !e.isMetaDown() && s.length() == 1 && s.charAt(0) > ' ' && s.charAt(0) != 127) {
                a.type.accept(s);
                e.consume();
            }
        });
        v.addEventHandler(ContextMenuEvent.CONTEXT_MENU_REQUESTED, e -> {
            List<MenuItem> items = selected.get().isEmpty() ? List.of() : a.menu.apply(selected.get());
            if (items.isEmpty()) {
                return;
            }
            ContextMenu m = Menus.context(items);
            Node row = e.isKeyboardTrigger() ? selectedCell(v) : null;
            if (row != null) {
                Bounds b = row.localToScreen(row.getBoundsInLocal());
                m.show(v, b.getMinX() + 24, b.getMaxY());
            } else {
                m.show(v, e.getScreenX(), e.getScreenY());
            }
            e.consume();
        });
    }

    private static Node selectedCell(Control v) {
        for (Node n : v.lookupAll(".indexed-cell")) {
            if (n instanceof IndexedCell<?> c && c.isSelected() && !c.isEmpty()) {
                return c;
            }
        }
        return null;
    }

    /** Puts a text on the clipboard. */
    public static void copy(String text) {
        ClipboardContent c = new ClipboardContent();
        c.putString(text);
        Clipboard.getSystemClipboard().setContent(c);
    }

    /** True when the last row can be seen, so a list that grows can follow. */
    public static boolean isAtEnd(ListView<?> v) {
        return !(v.lookup(".virtual-flow") instanceof VirtualFlow<?> flow) || flow.getLastVisibleCell() == null
                || flow.getLastVisibleCell().getIndex() >= v.getItems().size() - 1;
    }

    /** Makes a list exactly as high as its rows, for a short list on a page. */
    public static void fit(ListView<?> v) {
        fit(v, Integer.MAX_VALUE);
    }

    /** The same for at most so many rows; the others are reached by scrolling. */
    public static void fit(ListView<?> v, int most) {
        double row = AppTheme.compact() ? DesignTokens.ROW_COMPACT : DesignTokens.ROW;
        double height = Math.min(most, v.getItems().size()) * row + 2 * DesignTokens.SPACE_1;
        v.setMinHeight(height);
        v.setPrefHeight(height);
        v.setMaxHeight(height);
    }

    /** Selects a row of a tree and brings it to the middle, unless it can be seen already. */
    public static <T> void reveal(TreeView<T> v, TreeItem<T> item) {
        int row = v.getRow(item);
        if (row < 0) {
            return;
        }
        v.getSelectionModel().clearAndSelect(row);
        whenLaidOut(v, flow -> {
            int now = v.getSelectionModel().getSelectedIndex();
            if (now < 0 || flow.getFirstVisibleCell() == null) {
                return;
            }
            int first = flow.getFirstVisibleCell().getIndex();
            int last = flow.getLastVisibleCell().getIndex();
            if (now < first || now > last) {
                v.scrollTo(Math.max(0, now - (last - first) / 2));
            } else {
                flow.scrollTo(now); // the first and the last one can be cut off
            }
        });
    }

    /**
     * Changes the rows of a tree while the user is on one of them. It stays selected, and it stays where
     * it is on the screen, or the top row does when the user has scrolled away from it.
     */
    public static <T> void keepPlace(TreeView<T> v, Runnable change) {
        v.layout(); // the change before this one may not be on the screen yet
        int[] seen = {-1, -1};
        scrolled(v, flow -> {
            seen[0] = flow.getFirstVisibleCell().getIndex();
            seen[1] = flow.getLastVisibleCell().getIndex();
        });
        TreeItem<T> lead = v.getSelectionModel().getSelectedItem();
        int at = lead == null ? -1 : v.getRow(lead);
        int row = at >= 0 && at >= seen[0] && at <= seen[1] ? at : seen[0];
        TreeItem<T> stays = row > 0 || row == at ? v.getTreeItem(row) : null; // a list at its top just grows
        keepSelected(v, change);
        int to = stays == null ? -1 : v.getRow(stays);
        if (to >= 0 && to != row) {
            v.scrollTo(Math.max(0, to - row + seen[0]));
        }
    }

    /** Changes the rows of a tree that shows its first ones: what comes in above them is shown as well. */
    public static <T> void keepTop(TreeView<T> v, Runnable change) {
        v.layout();
        boolean[] scrolled = {false};
        scrolled(v, flow -> scrolled[0] = flow.getPosition() > 0);
        if (scrolled[0]) {
            keepPlace(v, change);
        } else {
            keepSelected(v, change);
            v.scrollTo(0);
        }
    }

    /** JavaFX keeps only the number of the selected row, which is another row when some come in above it. */
    private static <T> void keepSelected(TreeView<T> v, Runnable change) {
        var selection = v.getSelectionModel();
        List<TreeItem<T>> chosen = List.copyOf(selection.getSelectedItems());
        change.run();
        List<TreeItem<T>> now = chosen.stream().filter(i -> v.getRow(i) >= 0).toList();
        if (!chosen.isEmpty() && !selection.getSelectedItems().equals(now)) {
            selection.clearSelection();
            now.forEach(selection::select);
        }
    }

    /** Selects a row and scrolls only when it is out of view. */
    public static void select(ListView<?> v, int index) {
        if (index < 0 || index >= v.getItems().size()) {
            return;
        }
        v.getSelectionModel().clearAndSelect(index);
        whenLaidOut(v, flow -> {
            int now = v.getSelectionModel().getSelectedIndex();
            if (now >= 0) {
                flow.scrollTo(now);
            }
        });
    }

    /**
     * Scrolls now, or as soon as the rows have their places. A list that is scrolled before that
     * puts the row at the top and leaves an empty area under it, even when all rows would fit.
     */
    private static void whenLaidOut(Control v, Consumer<VirtualFlow<?>> scroll) {
        if (scrolled(v, scroll)) {
            return;
        }
        if (v.getHeight() > 0) {
            Platform.runLater(() -> scrolled(v, scroll));
        } else {
            v.heightProperty().addListener(new InvalidationListener() {
                @Override
                public void invalidated(Observable o) {
                    v.heightProperty().removeListener(this);
                    Platform.runLater(() -> scrolled(v, scroll));
                }
            });
        }
    }

    private static boolean scrolled(Control v, Consumer<VirtualFlow<?>> scroll) {
        boolean ready = v.lookup(".virtual-flow") instanceof VirtualFlow<?> flow && flow.getFirstVisibleCell() != null;
        if (ready) {
            scroll.accept((VirtualFlow<?>) v.lookup(".virtual-flow"));
        }
        return ready;
    }
}

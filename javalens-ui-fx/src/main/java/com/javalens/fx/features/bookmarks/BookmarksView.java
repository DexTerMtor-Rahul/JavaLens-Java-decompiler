package com.javalens.fx.features.bookmarks;

import com.javalens.core.BookmarkStore;
import com.javalens.core.BookmarkStore.Bookmark;
import com.javalens.fx.components.Menus;
import com.javalens.fx.components.RowActions;
import com.javalens.fx.components.RowContent;
import com.javalens.fx.components.Rows;
import com.javalens.fx.components.StateView;
import com.javalens.fx.components.Texts;
import com.javalens.fx.workbench.EditorArea.How;
import com.javalens.fx.workbench.ViewContent;
import com.javalens.fx.workbench.Workbench;
import com.javalens.ui.common.editor.Place;
import com.javalens.ui.common.icons.Glyph;
import com.javalens.ui.common.platform.Messages;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;

import java.util.List;

/** The Bookmarks panel. One click shows the line, Enter or a double-click goes there. */
final class BookmarksView implements ViewContent {
    private final Workbench workbench;
    private final BookmarkStore store;
    private final ListView<Bookmark> rows;
    private final StateView state;
    private final SimpleStringProperty count = new SimpleStringProperty();

    BookmarksView(Workbench w) {
        workbench = w;
        store = w.services().bookmarks();
        rows = Rows.list("Bookmarks", BookmarksView::row, new RowActions<Bookmark>().many()
                .onClick(b -> open(b, How.PREVIEW))
                .onOpen(b -> open(b, How.KEEP))
                .onOpenBeside(b -> open(b, How.BESIDE))
                .menu(this::menu)
                .copy(Bookmark::text)
                .onDelete(this::remove)
                .onEscape(w.editors()::focus));
        state = new StateView(rows);
        store.addListener(() -> w.services().ui().execute(this::fill));
        fill();
    }

    @Override
    public Node node() {
        return state;
    }

    @Override
    public List<MenuItem> more() {
        return List.of(removeAll());
    }

    @Override
    public ObservableValue<String> count() {
        return count;
    }

    @Override
    public void focus() {
        state.requestFocus();
        if (rows.getSelectionModel().isEmpty()) {
            Rows.select(rows, 0);
        }
    }

    private static RowContent row(Bookmark b) {
        return RowContent.of(Glyph.icon("bookmark"), b.title() + ":" + b.line()).detail(b.text().isBlank() ? null : b.text())
                .tip(b.text() + "\n" + b.key() + ", line " + b.line());
    }

    private void fill() {
        int at = rows.getSelectionModel().getSelectedIndex();
        rows.getItems().setAll(store.all());
        int n = rows.getItems().size();
        count.set(n == 0 ? null : Texts.count(n));
        if (n == 0) {
            String key = workbench.menus().key("bookmark");
            state.showEmpty("bookmark", "No bookmarks yet. " + (key == null ? "Click" : "Press " + key + " on a line of code, or click") + " left of its number.", null, null);
        } else {
            state.showContent();
            if (at >= 0) {
                Rows.select(rows, Math.min(at, n - 1)); // the next one, when the selected one was removed
            }
        }
    }

    private boolean open(Bookmark b, How how) {
        workbench.navigator().openKey(b.key(), new Place.Line(b.line()), how);
        return true;
    }

    private void remove(List<Bookmark> list) {
        list.forEach(store::remove);
    }

    private MenuItem removeAll() {
        return Menus.unavailable(Menus.item("trash", "Remove All", null, () -> {
            List<Bookmark> before = store.clear();
            workbench.services().messages().toast(Messages.Level.INFO, Texts.count(before.size(), "bookmark", "bookmarks") + " removed",
                    new Messages.Action("Undo", () -> store.addAll(before)));
        }), store.all().isEmpty() ? "There are no bookmarks" : null);
    }

    private List<MenuItem> menu(List<Bookmark> chosen) {
        Bookmark b = chosen.get(0);
        return List.of(
                Menus.item(null, "Go To", "Enter", () -> open(b, How.KEEP)),
                Menus.item("split", "Open Beside", "Ctrl+Enter", () -> open(b, How.BESIDE)),
                Menus.line(),
                Menus.item("copy", "Copy Line", "Ctrl+C", () -> copy(b.text())),
                Menus.item(null, "Copy Path", null, () -> copy(b.key())),
                Menus.line(),
                Menus.item(null, chosen.size() == 1 ? "Remove" : "Remove " + chosen.size() + " Bookmarks", "Delete", () -> remove(chosen)),
                removeAll());
    }

    private void copy(String text) {
        Rows.copy(text);
        workbench.services().messages().hint("Copied: " + text);
    }
}

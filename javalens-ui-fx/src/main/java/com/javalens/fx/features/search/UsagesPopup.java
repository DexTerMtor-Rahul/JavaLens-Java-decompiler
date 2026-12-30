package com.javalens.fx.features.search;

import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.GlyphView;
import com.javalens.fx.components.Popups;
import com.javalens.fx.components.RowActions;
import com.javalens.fx.components.Rows;
import com.javalens.fx.components.StateView;
import com.javalens.fx.components.Texts;
import com.javalens.fx.theme.AppTheme;
import com.javalens.fx.workbench.EditorArea.How;
import com.javalens.index.Sym;
import com.javalens.ui.common.editor.Symbols;
import com.javalens.ui.common.icons.Glyph;
import com.javalens.ui.common.platform.Shortcut;
import com.javalens.ui.common.search.Found;
import com.javalens.ui.common.search.Results;
import com.javalens.ui.common.theme.DesignTokens;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;

import java.util.List;
import java.util.function.Consumer;

/** The usages of something right under its line, to look at a few without leaving it. */
final class UsagesPopup extends VBox {
    private static final int WIDTH = 640;
    private static final int ROWS = 10;
    private static final int LEAST = 3;
    private static final int MOST = 200;

    private final Desk desk;
    private final Sym target;
    private final Consumer<Sym> all;
    private final Label count = Texts.caption("");
    private final ListView<Found> list;
    private final StateView state;
    private final SourceLines lines;
    private final Results results;
    private Popup popup;

    /** @param all shows them in the Search panel */
    UsagesPopup(Desk desk, Sym target, Consumer<Sym> all) {
        this.desk = desk;
        this.target = target;
        this.all = all;
        getStyleClass().addAll("jl-popup", "jl-chooser");
        setPrefWidth(WIDTH);
        results = desk.searches.usages(target, desk.settings.includeLibrariesInSearch);
        list = Rows.list("Usages", f -> ResultRows.of(f, results.marks(), true), new RowActions<Found>().openOnClick()
                .onOpen(f -> open(f, How.KEEP)).onOpenBeside(f -> open(f, How.BESIDE)).copy(ResultRows::copied));
        lines = new SourceLines(desk, list::refresh);
        state = new StateView(list);
        Label name = Texts.strong("Usages of " + Symbols.shortName(target));
        name.setMinWidth(80);
        count.setMinWidth(0);
        HBox.setHgrow(count, Priority.ALWAYS);
        count.setMaxWidth(Double.MAX_VALUE);
        Button more = Buttons.link("Open in Search", this::openAll);
        more.setMinWidth(USE_PREF_SIZE);
        HBox head = new HBox(new GlyphView(Glyph.of(target.kind(), target.flags())), name, count, more);
        head.getStyleClass().add("jl-popup-head");
        getChildren().addAll(head, state);
        height(LEAST);
        addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                hide();
                e.consume();
                return;
            }
            String id = desk.services.keys().command(new Shortcut(e.getCode().getCode(), e.isControlDown(), e.isAltDown(), e.isShiftDown()));
            if ("usages".equals(id) || "showUsages".equals(id)) { // once more: all of them
                openAll();
                e.consume();
            }
        });
        results.onChange(this::show);
        state.showLoading("Looking for usages…", null);
    }

    private void height(int rows) {
        state.setPrefHeight(Math.max(LEAST, Math.min(ROWS, rows)) * (AppTheme.compact() ? DesignTokens.ROW_COMPACT : DesignTokens.ROW) + 2 * DesignTokens.SPACE_1);
    }

    /** @param place where it is about, on the screen; null puts it in the middle of the editor */
    void open(Node owner, Bounds place) {
        Bounds at = place;
        if (at == null) {
            Bounds b = owner.localToScreen(owner.getBoundsInLocal());
            at = new BoundingBox(b.getMinX() + Math.max(0, (b.getWidth() - WIDTH) / 2), b.getMinY() + b.getHeight() * 0.2, 0, 0);
        }
        popup = Popups.beside(this, owner, at);
        popup.setOnHidden(e -> results.stop());
        list.requestFocus();
    }

    void hide() {
        if (popup != null) {
            popup.hide();
        }
    }

    boolean isShowing() {
        return popup != null && popup.isShowing();
    }

    private void show() {
        if (results.error() != null) {
            state.showError("Can't look for usages: " + results.error(), null);
            return;
        }
        count.setText(results.summary());
        if (results.isRunning()) {
            return;
        }
        List<Found> found = results.tree().root().found();
        if (found.isEmpty()) {
            state.showEmpty("usages", results.note() != null ? "Only libraries use it." : "Nothing uses it.", List.of());
            return;
        }
        list.getItems().setAll(found.stream().limit(MOST).toList());
        list.getItems().forEach(lines::want);
        height(list.getItems().size());
        state.showContent();
        Rows.select(list, 0);
        list.requestFocus();
        if (found.size() > MOST) {
            count.setText("First " + MOST + " of " + Texts.count(found.size()));
        }
    }

    /** What the rows say, for tests. */
    List<String> rows() {
        return list.getItems().stream().map(f -> ResultRows.of(f, results.marks(), true).text()).toList();
    }

    private boolean open(Found f, How how) {
        hide();
        return desk.open(f, results.marks(), how);
    }

    private void openAll() {
        hide();
        all.accept(target);
    }
}

package com.javalens.fx.features.search;

import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.Texts;
import com.javalens.fx.components.Tips;
import com.javalens.ui.common.icons.Glyph;
import com.javalens.ui.common.search.Overview;
import com.javalens.ui.common.search.Results;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.function.Consumer;

/** A tab of the search panel: something above, and the results of it below. */
abstract class Page extends BorderPane implements ResultPane.Host {
    final Desk desk;
    final StationView station;
    final VBox head = new VBox();
    /** "62 matches in 46 files · 1.2 s"; its tooltip has the numbers behind it. */
    final Label summary = Texts.muted("");
    final ResultPane pane;
    boolean pinned;

    Page(StationView station, String listName) {
        this.station = station;
        desk = station.desk;
        head.getStyleClass().add("jl-search-head");
        summary.getStyleClass().add("jl-search-summary");
        summary.setMinWidth(0);
        pane = new ResultPane(desk, listName, this);
        setTop(head);
        setCenter(pane);
        setMinSize(0, 0);
        addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ESCAPE) { // before the text field, which would only empty itself
                desk.workbench.editors().focus();
                e.consume();
            }
        });
    }

    static HBox row(String style) {
        HBox row = new HBox();
        row.getStyleClass().add(style);
        return row;
    }

    static Region space() {
        Region r = new Region();
        HBox.setHgrow(r, Priority.ALWAYS);
        return r;
    }

    final void summary(Results r) {
        summary(r == null ? "" : r.summary(), r == null || r.statistics().isEmpty() ? null : String.join("\n", r.statistics()));
    }

    final void summary(String text, String tip) {
        summary.setText(text);
        Tips.set(summary, tip != null ? tip : text.isEmpty() ? null : text);
    }

    /** The list below, or the bar that says what is missing. */
    final void cut(Results r, Runnable more) {
        String total = (r.isAtLeast() ? "more than " : "") + Texts.count(r.total());
        pane.cut(r.isCut() ? r.tree().size() : -1, total, more);
    }

    final Button stop(Runnable stop) {
        Button b = Buttons.normal("Stop", stop);
        b.setMinWidth(USE_PREF_SIZE);
        return b;
    }

    /** Name of its tab. */
    abstract String title();

    abstract Glyph glyph();

    /** The archives changed, so results can be gone. */
    abstract void archivesChanged();

    /** The index knows more than before. */
    void indexGrew() {
    }

    abstract void stop();

    void dispose() {
        stop();
    }

    /** Puts the keyboard where the user will want to start. */
    void focusStart() {
        pane.requestFocus();
    }

    // ------------------------------------------------------------------ for the results

    @Override
    public void act(Overview.Action a) {
    }

    @Override
    public Consumer<Boolean> onlyDeclarations() {
        return null;
    }

    @Override
    public void search(String text, com.javalens.ui.common.search.SearchKind kind) {
        station.search(text, kind);
    }

    /** Letters typed in the results start a new search. */
    @Override
    public void typed(String text) {
        station.type(text);
    }
}

package com.javalens.fx.features.search;

import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.Fields;
import com.javalens.fx.components.Icon;
import com.javalens.fx.components.InfoBar;
import com.javalens.fx.components.Texts;
import com.javalens.fx.components.Tone;
import com.javalens.ui.common.icons.Glyph;
import com.javalens.ui.common.search.Results;
import com.javalens.ui.common.search.SecurityRules;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;

import java.util.List;

/** Calls that deserve a look when code is reviewed, by rule. */
final class ScanPage extends Page {
    private final CheckBox libraries;
    private final Button go;
    private final StackPane note = new StackPane();
    private final Runnable filters = this::filtersChanged;
    private boolean withLibraries;
    private boolean waiting;
    private Results results;

    ScanPage(StationView station) {
        super(station, "Results of the security scan");
        Label what = Texts.strong("Calls worth a look in a review");
        what.setMinWidth(80);
        libraries = Fields.check("Include libraries", desk.settings.includeLibrariesInSearch, desk::setLibraries);
        go = Buttons.normal("Scan again", this::go);
        go.setMinWidth(USE_PREF_SIZE);
        HBox title = row("jl-search-row");
        title.getChildren().addAll(new Icon("shield-alert"), what, space(), summary, libraries, go);
        head.getChildren().addAll(title, note);
        desk.onFilters(filters);
        run();
    }

    private void go() {
        if (results.isRunning()) {
            results.stop();
        } else {
            run();
        }
    }

    private void run() {
        stop();
        withLibraries = desk.settings.includeLibrariesInSearch;
        Results r = desk.searches.scan(withLibraries);
        results = r;
        waiting = false;
        r.onChange(() -> {
            if (results == r) {
                show();
            }
        });
        show();
    }

    private void filtersChanged() {
        libraries.setSelected(desk.settings.includeLibrariesInSearch);
        if (withLibraries != desk.settings.includeLibrariesInSearch) {
            run();
        }
    }

    private void show() {
        Results r = results;
        go.setText(r.isRunning() ? "Stop" : "Scan again");
        summary(r);
        note.getChildren().clear();
        if (r.note() != null) {
            note.getChildren().add(new InfoBar(Tone.INFO, r.note(), List.of(), null));
        }
        if (r.error() != null) {
            pane.showError("The scan failed: " + r.error(), this::run);
        } else if (r.tree().size() > 0) {
            pane.show(r);
        } else if (r.isRunning()) {
            if (!waiting) {
                waiting = true;
                pane.showLoading("Looking through every class…", r::stop);
            }
        } else {
            pane.showEmpty("shield", r.state() == Results.State.STOPPED ? "The scan was stopped before it found anything."
                    : "None of the " + SecurityRules.ALL.size() + " rules found anything" + (withLibraries ? "." : " outside the libraries."),
                    withLibraries ? List.of() : List.of(Buttons.normal("Include libraries", () -> desk.setLibraries(true))));
        }
        station.changed(this);
    }

    @Override
    String title() {
        return "Security Scan";
    }

    @Override
    Glyph glyph() {
        return Glyph.icon("shield-alert");
    }

    /** A scan takes a while, so it isn't started again by itself. */
    @Override
    void archivesChanged() {
        pane.forget();
    }

    @Override
    void stop() {
        if (results != null) {
            results.stop();
        }
    }

    @Override
    void dispose() {
        super.dispose();
        desk.removeFilters(filters);
    }
}

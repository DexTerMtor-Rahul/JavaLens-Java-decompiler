package com.javalens.fx.features.search;

import com.javalens.core.nav.Target;
import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.ChoiceBar;
import com.javalens.fx.components.Fields;
import com.javalens.fx.components.GlyphView;
import com.javalens.fx.components.InfoBar;
import com.javalens.fx.components.Texts;
import com.javalens.fx.components.Tips;
import com.javalens.fx.components.Tone;
import com.javalens.index.Sym;
import com.javalens.ui.common.editor.Symbols;
import com.javalens.ui.common.icons.Glyph;
import com.javalens.ui.common.search.Found;
import com.javalens.ui.common.search.Results;
import com.javalens.ui.common.search.SearchKind;
import com.javalens.ui.common.search.UsageKind;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Everything that uses one class, method or field, all of it or one kind of use at a time. */
final class UsagesPage extends Page {
    private static final String ALL = "All";

    private final GlyphView glyph = new GlyphView();
    private final Label name = Texts.strong("");
    private final CheckBox libraries;
    private final Button again;
    private final HBox kinds = row("jl-search-row");
    private final StackPane note = new StackPane();
    private final Runnable filters = this::filtersChanged;
    private Sym target;
    private boolean withLibraries;
    private Results results;
    private Map<UsageKind, Integer> counts = Map.of();
    private boolean choose;

    UsagesPage(StationView station) {
        super(station, "Usages");
        libraries = Fields.check("Include libraries", desk.settings.includeLibrariesInSearch, desk::setLibraries);
        again = Buttons.icon("refresh", "Search again", this::run);
        name.setMinWidth(80);
        HBox title = row("jl-search-row");
        title.getChildren().addAll(glyph, name, space(), summary, libraries, again);
        head.getChildren().addAll(title, kinds, note);
        desk.onFilters(filters);
    }

    void show(Sym s) {
        target = s;
        glyph.show(Glyph.of(s.kind(), s.flags()));
        name.setText("Usages of " + Symbols.signature(s));
        Tips.set(name, Symbols.qualified(s));
        run();
    }

    private void run() {
        stop();
        withLibraries = desk.settings.includeLibrariesInSearch;
        choose = true;
        counts = Map.of();
        kinds(Map.of());
        Results r = desk.searches.usages(target, withLibraries);
        results = r;
        r.onChange(() -> {
            if (results == r) {
                show();
            }
        });
        pane.showLoading("Looking for usages…", r::stop);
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
        summary(r);
        note(r.note());
        if (r.error() != null) {
            pane.showError("Can't look for usages: " + r.error(), this::run);
        } else if (r.tree().size() > 0) {
            Map<UsageKind, Integer> now = new EnumMap<>(UsageKind.class);
            r.tree().all().forEach(f -> now.merge(f.usageKind(), 1, Integer::sum));
            kinds(now);
            pane.show(r);
            cut(r, null);
            if (choose) {
                choose = false;
                pane.chooseFirst();
            }
        } else if (!r.isRunning()) {
            kinds(Map.of());
            pane.showEmpty("usages", nothing(r), offers());
        }
        station.changed(this);
    }

    private String nothing(Results r) {
        String who = Symbols.shortName(target);
        return r.state() == Results.State.STOPPED ? "The search was stopped before it found anything."
                : desk.lens.workspace().isIndexing() ? "Nothing that is indexed so far uses " + who + "."
                : "Nothing uses " + who + (withLibraries ? "." : " outside the libraries.");
    }

    private List<Button> offers() {
        List<Button> out = new ArrayList<>();
        out.add(Buttons.normal("Search the code for this name", () -> station.search(Symbols.nameInText(Target.of(target)), SearchKind.CODE)));
        if (!withLibraries) {
            out.add(Buttons.normal("Include libraries", () -> desk.setLibraries(true)));
        }
        return out;
    }

    /** One chip for each way it is used; none when there is only one way. */
    private void kinds(Map<UsageKind, Integer> now) {
        if (now.equals(counts) && !now.isEmpty()) {
            return;
        }
        boolean same = now.keySet().equals(counts.keySet()) && !kinds.getChildren().isEmpty();
        counts = now;
        boolean several = now.size() > 1;
        kinds.setVisible(several);
        kinds.setManaged(several);
        if (!several) {
            kinds.getChildren().clear();
            return;
        }
        @SuppressWarnings("unchecked")
        ChoiceBar<Object> bar = same ? (ChoiceBar<Object>) kinds.getChildren().get(0) : ChoiceBar.kinds("Kind of usage");
        if (!same) {
            bar.add(ALL, ALL);
            now.keySet().forEach(k -> bar.add(k, k.title()));
            bar.valueProperty().addListener((o, was, k) -> results.setFilter((Found f) -> k == ALL || f.usageKind() == k));
            kinds.getChildren().setAll(bar);
        }
        bar.setCount(ALL, now.values().stream().mapToInt(Integer::intValue).sum());
        now.forEach(bar::setCount);
    }

    private void note(String text) {
        note.getChildren().clear();
        if (text != null) {
            note.getChildren().add(new InfoBar(Tone.INFO, text, List.of(Buttons.link("Include libraries", () -> desk.setLibraries(true))), null));
        }
    }

    @Override
    String title() {
        return target == null ? "Usages" : Symbols.shortName(target);
    }

    @Override
    Glyph glyph() {
        return Glyph.icon("usages");
    }

    @Override
    void archivesChanged() {
        pane.forget();
        if (desk.lens.workspace().roots().contains(target.archive().archive().outermost())) {
            run();
        } else {
            station.close(this);
        }
    }

    @Override
    void indexGrew() {
        if (!results.isRunning()) {
            run();
        }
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

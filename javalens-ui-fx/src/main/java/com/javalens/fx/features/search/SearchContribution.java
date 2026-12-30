package com.javalens.fx.features.search;

import com.javalens.fx.workbench.Contribution;
import com.javalens.fx.workbench.Subject;
import com.javalens.fx.workbench.Workbench;
import com.javalens.index.Sym;
import com.javalens.ui.common.platform.Command;
import com.javalens.ui.common.platform.Command.Menu;
import com.javalens.ui.common.platform.ContextKey;
import com.javalens.ui.common.platform.Dock;
import com.javalens.ui.common.platform.Keybindings;
import com.javalens.ui.common.platform.Layout;
import com.javalens.ui.common.search.SearchKind;
import com.javalens.ui.common.search.SearchRequest;

/** Searching: the Search panel, quick search in front of it, and Find Usages. */
public final class SearchContribution implements Contribution {
    static final String VIEW = "tw.search";

    private Workbench workbench;
    private Desk desk;
    private StationView station;
    private QuickBox quick;
    private UsagesPopup popup;

    @Override
    public void contribute(Workbench w) {
        workbench = w;
        desk = new Desk(w);
        w.addView(new Layout.View(VIEW, "Search", "search", Dock.BOTTOM, false), this::station);
        w.services().commands().add(
                Command.of(Keybindings.QUICK_SEARCH, "Quick Search…", () -> quick(SearchKind.ALL)).icon("search").in(Menu.SEARCH, 0, 1),
                needsArchive("gotoClass", "Go to Class…", () -> quick(SearchKind.TYPES)).in(Menu.NAVIGATE, 10, 1),
                needsArchive("gotoSymbol", "Go to Symbol…", () -> quick(SearchKind.MEMBERS)).in(Menu.NAVIGATE, 10, 2),
                needsArchive("gotoFile", "Go to File…", () -> quick(SearchKind.FILES)).in(Menu.NAVIGATE, 10, 3),
                needsArchive("findInFiles", "Search in Code…", () -> search(SearchKind.CODE)).icon("code").in(Menu.SEARCH, 10, 1),
                needsArchive("searchPool", "Search References…", () -> search(SearchKind.REFERENCES)).in(Menu.SEARCH, 10, 2),
                needsArchive("tw.strings", "Search Strings…", () -> search(SearchKind.STRINGS)).icon("strings").in(Menu.SEARCH, 10, 3),
                needsArchive("usages", "Find Usages", this::usages).icon("usages").in(Menu.SEARCH, 20, 1),
                needsArchive("showUsages", "Show Usages", this::showUsages).in(Menu.SEARCH, 20, 2),
                Command.of("searchHistory", "Search History…", this::history).icon("history").in(Menu.SEARCH, 20, 3)
                        .blockedWhen(() -> desk.history.all().isEmpty() ? "Nothing was searched for yet" : null),
                needsArchive("tw.security", "Security Scan", this::scan).icon("shield-alert").in(Menu.TOOLS, 20, 1));
    }

    private static Command needsArchive(String id, String label, Runnable run) {
        return Command.of(id, label, run).needs(ContextKey.ARCHIVE_OPEN);
    }

    StationView station() {
        if (station == null) {
            station = new StationView(desk);
        }
        return station;
    }

    QuickBox quickBox() {
        return quick;
    }

    UsagesPopup usagesPopup() {
        return popup;
    }

    // ------------------------------------------------------------------ quick search

    private void quick(SearchKind kind) {
        Subject about = workbench.subject();
        if (station == null || !station.isMine(about)) {
            desk.borrowScope(null);
        }
        String selected = about.text();
        if (quick != null) {
            quick.hide();
        }
        quick = new QuickBox(desk, this::open);
        String text = selected != null ? selected.lines().findFirst().orElse("").strip() : desk.lastQuick;
        quick.open(workbench.stage(), kind, text);
    }

    private void open(SearchRequest r, boolean now) {
        station().ask(r, now);
        workbench.showView(VIEW);
    }

    // ------------------------------------------------------------------ the panel

    /** Goes to one kind of results with what the user is on: selected words, the name at the caret, a folder. */
    private void search(SearchKind kind) {
        Subject about = workbench.subject(); // before the panel takes the keyboard
        StationView s = station();
        boolean here = s.isMine(about);
        if (!here) {
            desk.borrowScope(about.scope());
        }
        String text = here || about.wanted() == null || about.wanted().isBlank() ? null : about.wanted();
        // All strings are worth a look too, so only words that were selected narrow them down.
        s.go(kind, kind == SearchKind.STRINGS && !here ? about.text() == null ? "" : about.text() : text);
        workbench.showView(VIEW);
    }

    private void usages() {
        Subject about = workbench.subject();
        if (about.symbol() == null && about.text() != null) {
            station().search(about.text(), SearchKind.REFERENCES); // of a string
            workbench.showView(VIEW);
        } else {
            desk.symbol(about, this::usages);
        }
    }

    private void usages(Sym s) {
        station().usages(s);
        workbench.showView(VIEW);
    }

    private void showUsages() {
        Subject about = workbench.subject();
        desk.symbol(about, s -> {
            if (popup != null) {
                popup.hide();
            }
            popup = new UsagesPopup(desk, s, this::usages);
            popup.open(workbench.editors(), about.where() == null ? null : about.where().get());
        });
    }

    private void scan() {
        station().scan();
        workbench.showView(VIEW);
    }

    /** The menu of the last searches, where the button for it is. */
    private void history() {
        workbench.showView(VIEW);
        station().showHistory();
    }
}

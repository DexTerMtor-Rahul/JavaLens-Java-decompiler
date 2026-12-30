package com.javalens.fx.features.search;

import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.Availability;
import com.javalens.fx.components.InfoBar;
import com.javalens.fx.components.Tone;
import com.javalens.fx.workbench.EditorArea.How;
import com.javalens.ui.common.icons.Glyph;
import com.javalens.ui.common.search.Overview;
import com.javalens.ui.common.search.Prefixes;
import com.javalens.ui.common.search.Results;
import com.javalens.ui.common.search.SearchKind;
import com.javalens.ui.common.search.SearchRequest;
import com.javalens.ui.common.search.SearchScope;
import com.javalens.ui.common.search.SearchSession;
import javafx.scene.control.Button;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** The one place to search: a text, chips for the kinds of results, and the results as they come. */
final class SearchPage extends Page {
    private static final int PAUSE_MS = 150;
    private static final int NARROW = 620;
    /** Results of one kind under the All chip. */
    private static final int EACH = 8;
    private static final int PAGE = 8;
    private static final int OFFERS = 4;

    final SearchBar bar;
    private final SearchSession session;
    private final Button go;
    private final StackPane note = new StackPane();
    private String noteText;
    /** Enter was pressed: the first result is selected as soon as there is one. */
    private boolean choose;
    /** The rows are results of this question; before that the old ones stay for a moment. */
    private boolean listed;
    /** Enter was pressed while the names were still being looked up: what to do with the first one. */
    private How open;
    /** What the results are waiting for, so the wait isn't started again with every number. */
    private String waiting;

    SearchPage(StationView station) {
        super(station, "Results");
        session = new SearchSession(desk.searches, PAUSE_MS);
        bar = new SearchBar(desk, "Search", "Search", this::asked);
        go = Buttons.normal("Search", this::go);
        go.setMinWidth(USE_PREF_SIZE);
        go.getStyleClass().add("jl-search-go");
        HBox question = row("jl-search-row");
        question.getChildren().addAll(bar.field, bar.names, bar.scope, bar.libraries, go);
        HBox kinds = row("jl-search-row");
        kinds.getChildren().addAll(bar.kinds, summary);
        head.getChildren().addAll(question, kinds, note);
        bar.field.addEventFilter(KeyEvent.KEY_PRESSED, this::keys);
        widthProperty().addListener(o -> bar.setNarrow(getWidth() < NARROW));
        session.onChange(this::show);
        session.ask(bar.request());
        show();
    }

    // ------------------------------------------------------------------ asking

    private void asked() {
        choose = false;
        open = null;
        if (!bar.request().equals(session.request().withKind(bar.request().kind()))) {
            pane.deselect(); // with only another chip the user finds their place again
        }
        desk.remember(bar.request().kind());
        session.ask(bar.request());
    }

    /**
     * Asks something else.
     *
     * @param now also what waits for Enter otherwise, unless it takes minutes
     */
    void ask(SearchRequest r, boolean now) {
        bar.show(r);
        asked();
        if (now && !r.isBlank() && !(r.kind() == SearchKind.CODE && session.isSlow())) {
            search();
        }
    }

    /** The arrow keys go through the results while the user types; Enter searches, and then opens. */
    private void keys(KeyEvent e) {
        int step = switch (e.getCode()) {
            case DOWN -> 1;
            case UP -> -1;
            case PAGE_DOWN -> PAGE;
            case PAGE_UP -> -PAGE;
            default -> 0;
        };
        if (step != 0 && !e.isAltDown()) {
            pane.step(step);
            e.consume();
        } else if (e.getCode() == javafx.scene.input.KeyCode.ENTER) {
            if (!search()) {
                open(e.isControlDown() ? How.BESIDE : How.KEEP);
            }
            e.consume();
        }
    }

    private void go() {
        if (session.isRunning()) {
            session.stop();
        } else {
            search();
        }
    }

    /** Runs what waits for Enter; false when there is nothing like that. */
    private boolean search() {
        if (session.request().fault() != null || !session.enter()) {
            return false;
        }
        choose = true;
        desk.keep(session.request());
        show();
        return true;
    }

    private void open(How how) {
        if (session.isLooking()) {
            open = how; // these are still the results for the letters before
        } else if (pane.openSelected(how)) {
            desk.keep(session.request());
        }
    }

    /** Changes a filter and searches with it at once. */
    private void with(Runnable change) {
        change.run();
        search();
    }

    // ------------------------------------------------------------------ showing

    private void show() {
        SearchRequest q = session.request();
        for (SearchKind k : SearchKind.values()) {
            bar.kinds.setCount(k, session.count(k));
        }
        boolean running = session.isRunning();
        go.setText(running ? "Stop" : "Search");
        Availability.set(go, running || session.waitsForEnter() ? null : q.isBlank() ? "Type something to search for" : q.fault() != null ? q.fault()
                : q.kind().isTyped() ? "This is searched while you type" : "These are the results for this text");
        listed = false;
        String before = waiting;
        waiting = null;
        if (desk.lens.workspace().roots().isEmpty()) {
            summary("", null);
            pane.showEmpty("search", "Open an archive or a folder to search in it.",
                    List.of(Buttons.normal("Open file…", () -> desk.services.commands().run("open"))));
        } else if (q.fault() != null) {
            summary("", null);
            pane.showEmpty("regex", q.fault() + ".", List.of());
        } else if (q.kind() == SearchKind.ALL) {
            all(q);
        } else {
            one(q, q.kind());
        }
        if (waiting != null && !waiting.equals(before)) {
            pane.showLoading(waiting, running ? session::stop : null);
        }
        note(q);
        if (open != null && !session.isLooking()) {
            How how = open;
            open = null;
            open(how);
        } else if (choose && listed && !session.isLooking()) {
            choose = false;
            if (!pane.hasSelection()) {
                pane.chooseFirst();
            }
        }
        station.changed(this);
    }

    private void all(SearchRequest q) {
        List<Overview.Section> best = Overview.of(session, EACH);
        int found = session.count(SearchKind.ALL);
        summary(q.isBlank() ? "" : session.isRunning() ? "searching…" : session.waitsForEnter() ? "Enter also searches the code"
                : found < 0 ? "" : SearchKind.ALL.counted(found), null);
        if (!best.isEmpty()) {
            pane.show(session, best);
            listed = true;
        } else if (q.isBlank()) {
            pane.showEmpty("search", help(SearchKind.ALL), List.of());
        } else if (session.isLooking() || session.isRunning()) {
            waiting = "Searching…";
        } else if (session.waitsForEnter()) {
            pane.showEmpty("search", "No type, member, string or file has " + quoted(q) + " in its name. Press Enter to search the code and the references.",
                    List.of(Buttons.normal("Search", this::search)));
        } else {
            pane.showEmpty("search", "Nothing matches " + quoted(q) + where(q) + ".", offers(q, SearchKind.ALL, null));
        }
    }

    private void one(SearchRequest q, SearchKind k) {
        Results r = session.results(k);
        if (r == null) {
            summary("", null);
            if (q.isBlank() && k != SearchKind.STRINGS) {
                pane.showEmpty("search", help(k), List.of());
            } else if (k.isTyped()) {
                waiting = "Searching…";
            } else if (k == SearchKind.CODE && session.isSlow()) {
                pane.showEmpty("search", "No word of this text can be in a class file, so every class has to be decompiled. That can take minutes. "
                        + "A name or a text from the code makes it fast.", List.of(Buttons.normal("Search every class", this::search)));
            } else {
                pane.showEmpty("search", "Press Enter to search " + place(k) + " for " + quoted(q) + ".", List.of(Buttons.normal("Search", this::search)));
            }
            return;
        }
        summary(r);
        if (r.error() != null) {
            pane.showError("The search failed: " + r.error(), () -> session.run(k));
        } else if (r.tree().size() > 0) {
            pane.show(r);
            listed = true;
            cut(r, session.canHaveMore(r) ? () -> session.more(k) : null);
        } else if (r.isRunning() || k.isTyped() && session.isLooking()) {
            waiting = "Searching " + place(k) + "…";
        } else if (r.state() == Results.State.STOPPED) {
            pane.showEmpty("search", "The search was stopped before it found anything.", List.of(Buttons.normal("Search again", () -> session.run(k))));
        } else if (r.isEmptied()) {
            pane.showEmpty("search", "All results were removed.", List.of(Buttons.normal("Search again", () -> session.run(k))));
        } else {
            pane.showEmpty("search", nothing(r.request(), k) + where(r.request()) + ".", offers(q, k, r));
        }
    }

    // ------------------------------------------------------------------ words

    private static String quoted(SearchRequest q) {
        String t = Prefixes.of(q.text()).text().strip();
        return "“" + (t.length() > 60 ? t.substring(0, 59) + "…" : t) + "”";
    }

    private static String where(SearchRequest q) {
        return q.scope().isEverywhere() ? "" : " in " + q.scope().label();
    }

    private static String place(SearchKind k) {
        return switch (k) {
            case CODE -> "the code";
            case REFERENCES -> "the references";
            case BYTECODE -> "the bytecode";
            default -> k.label().toLowerCase(java.util.Locale.ROOT);
        };
    }

    private static String help(SearchKind k) {
        return switch (k) {
            case ALL -> "Type to find types, members, strings and files. Enter also searches the code and the references.";
            case TYPES -> "Type the name of a class, a part of it, or its capital letters: OS finds OrderService.";
            case MEMBERS -> "Type the name of a method or a field, a part of it, or its capital letters.";
            case FILES -> "Type the name of a file, or words from a text file such as web.xml.";
            case STRINGS -> "There are no strings.";
            case CODE -> "Type words from the code and press Enter. Classes are searched as the editor shows them.";
            case REFERENCES -> "Type a whole name and press Enter to see where it is declared and used. A * stands for any letters.";
            case BYTECODE -> "Type a part of an instruction and press Enter, for example java.sql.Connection.prepareStatement.";
        };
    }

    private static String nothing(SearchRequest q, SearchKind k) {
        String t = quoted(q);
        return switch (k) {
            case TYPES -> "No type is named like " + t;
            case MEMBERS -> "No method or field is named like " + t;
            case STRINGS -> q.isBlank() ? "There are no strings" : "No string contains " + t;
            case FILES -> "No file is named like " + t + " or contains it";
            case CODE -> t + " is not in the code";
            case REFERENCES -> "Nothing of the chosen kinds is named " + t;
            case BYTECODE -> "No instruction contains " + t;
            case ALL -> "Nothing matches " + t;
        };
    }

    /** Ways on after nothing was found: what does exist first, then looking in more places. */
    private List<Button> offers(SearchRequest q, SearchKind k, Results r) {
        List<Button> out = new ArrayList<>();
        if (r != null) {
            r.others().forEach((name, n) -> out.add(Buttons.normal("Show " + SearchBar.counted(name, n),
                    () -> ask(q.withNames(Set.of(name), true, true), true))));
        }
        for (SearchKind other : SearchKind.single()) {
            if (other != k && session.count(other) > 0) {
                out.add(Buttons.normal("Show " + other.counted(session.count(other)), () -> bar.kinds.setValue(other)));
            }
        }
        if (!q.libraries()) {
            out.add(Buttons.normal("Include libraries", () -> with(() -> desk.setLibraries(true))));
        }
        if (!q.scope().isEverywhere()) {
            out.add(Buttons.normal("Search everywhere", () -> with(() -> desk.setScope(SearchScope.EVERYWHERE))));
        }
        if (k.isTyped() && k != SearchKind.ALL && !q.isBlank()) {
            out.add(Buttons.normal("Search the code", () -> ask(q.withKind(SearchKind.CODE), true)));
        }
        return out.stream().limit(OFFERS).collect(Collectors.toList());
    }

    /** One line over the results about what they are not. */
    private void note(SearchRequest q) {
        Results r = q.kind() == SearchKind.ALL ? null : session.results(q.kind());
        if (r != null && !q.kind().isTyped() && session.isOld(r) && r.tree().size() > 0) {
            note("These are the results for " + quoted(r.request()) + where(r.request()) + ".",
                    session.waitsForEnter() ? List.of(Buttons.link("Search again", this::search)) : List.of());
        } else if (r != null && r.note() != null) {
            note(r.note(), List.of());
        } else if (q.kind().isTyped() && !q.isBlank() && desk.lens.workspace().isIndexing()) {
            note("Still indexing. More names are found when it is done.", List.of());
        } else {
            note(null, List.of());
        }
    }

    private void note(String text, List<Button> links) {
        if (text == null ? noteText != null : !text.equals(noteText)) {
            noteText = text;
            note.getChildren().clear();
            if (text != null) {
                note.getChildren().add(new InfoBar(Tone.INFO, text, links, null));
            }
        }
    }

    // ------------------------------------------------------------------ for the panel

    /** What was asked. */
    SearchRequest request() {
        return bar.request();
    }

    @Override
    String title() {
        return bar.request().isBlank() ? "Search" : quoted(bar.request());
    }

    @Override
    Glyph glyph() {
        return Glyph.icon("search");
    }

    @Override
    void archivesChanged() {
        pane.forget();
        session.askAgain();
        show();
    }

    @Override
    void indexGrew() {
        session.indexGrew();
        show();
    }

    @Override
    void stop() {
        session.stop();
    }

    @Override
    void dispose() {
        super.dispose();
        bar.dispose();
    }

    @Override
    void focusStart() {
        bar.field.requestFocus();
        bar.field.selectAll();
    }

    // ------------------------------------------------------------------ for the results

    @Override
    public void act(Overview.Action a) {
        switch (a.does()) {
            case SHOW_ALL, RUNNING -> bar.kinds.setValue(a.kind());
            case SEARCH, FAILED -> session.run(a.kind());
        }
    }

    @Override
    public Consumer<Boolean> onlyDeclarations() {
        Results r = session.results(SearchKind.REFERENCES);
        if (bar.request().kind() != SearchKind.REFERENCES || r == null) {
            return null;
        }
        SearchRequest q = r.request();
        return declared -> ask(q.withNames(q.names(), declared, !declared), true);
    }
}

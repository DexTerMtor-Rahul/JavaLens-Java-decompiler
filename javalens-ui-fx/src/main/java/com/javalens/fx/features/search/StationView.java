package com.javalens.fx.features.search;

import com.javalens.core.WorkspaceListener;
import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.Menus;
import com.javalens.fx.components.StateView;
import com.javalens.fx.components.TabStrip;
import com.javalens.fx.components.TabStrip.Tab;
import com.javalens.fx.workbench.Subject;
import com.javalens.fx.workbench.ViewContent;
import com.javalens.index.Sym;
import com.javalens.index.WorkspaceIndex;
import com.javalens.index.query.ConstantPoolSearch;
import com.javalens.ui.common.search.SearchHistory;
import com.javalens.ui.common.search.SearchKind;
import com.javalens.ui.common.search.SearchRequest;
import javafx.animation.PauseTransition;
import javafx.scene.Node;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.BorderPane;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The Search panel. The search itself, the usages of something and the security scan each have a
 * tab. The next search takes the place of the one before, unless that was pinned. While there is
 * only the search, no tabs are shown.
 */
final class StationView implements ViewContent {
    /** While archives are being indexed there is a new index every few milliseconds. */
    private static final int INDEX_MS = 500;

    final Desk desk;
    private final BorderPane root = new BorderPane();
    private final TabStrip tabs = new TabStrip("Searches");
    private final List<Page> pages = new ArrayList<>();
    private final PauseTransition grew = new PauseTransition(Duration.millis(INDEX_MS));
    private final MenuButton history;
    private final List<Node> actions;
    /** The last answer of {@link #subject}. */
    private Subject mine;

    StationView(Desk desk) {
        this.desk = desk;
        ToggleButton code = Buttons.toggle("code", "Show the code beside the results", null);
        code.setSelected(desk.settings.searchPreview);
        code.selectedProperty().addListener((o, was, now) -> {
            desk.services.preferences().change(s -> s.searchPreview = now);
            pages.forEach(p -> p.pane.fit());
        });
        history = Buttons.iconMenu("history", "Search history", this::history);
        actions = List.of(history, code);
        tabs.setOnClose(t -> close((Page) t.id()));
        tabs.setMenu(t -> menu((Page) t.id()));
        tabs.selectedProperty().addListener((o, was, now) -> root.setCenter(now == null ? null : (Page) now.id()));
        root.setMinSize(0, 0);
        add(new SearchPage(this));
        grew.setOnFinished(e -> List.copyOf(pages).forEach(Page::indexGrew));
        desk.lens.workspace().addListener(new WorkspaceListener() {
            @Override
            public void archivesChanged() {
                desk.services.ui().execute(() -> List.copyOf(pages).forEach(Page::archivesChanged));
            }

            @Override
            public void indexChanged(WorkspaceIndex index, boolean complete) {
                desk.services.ui().execute(() -> {
                    if (complete || grew.getStatus() != javafx.animation.Animation.Status.RUNNING) {
                        grew.playFromStart();
                    }
                });
            }
        });
    }

    // ------------------------------------------------------------------ the tabs

    private void add(Page p) {
        pages.add(p);
        tabs.tabs().add(tab(p));
        select(p);
    }

    private static Tab tab(Page p) {
        return new Tab(p, p.glyph(), p.title(), null, p.title(), p.pinned, false, true, null);
    }

    private void select(Page p) {
        tabs.select(p);
        showTabs();
    }

    private void showTabs() {
        boolean several = pages.size() > 1 || pages.stream().anyMatch(p -> p.pinned);
        root.setTop(several ? tabs : null);
    }

    Page page() {
        return tabs.selectedProperty().get() == null ? pages.get(0) : (Page) tabs.selectedProperty().get().id();
    }

    List<Page> pages() {
        return List.copyOf(pages);
    }

    /** Something about a page changed that its tab shows. */
    void changed(Page p) {
        tabs.tabs().stream().filter(t -> t.id() == p && !Objects.equals(t.name(), p.title())).findFirst().ifPresent(t -> tabs.update(tab(p)));
    }

    void pin(Page p, boolean on) {
        p.pinned = on;
        tabs.pin(p, on);
        showTabs();
    }

    void close(Page p) {
        if (!pages.remove(p)) {
            return;
        }
        boolean inIt = StateView.hasKeyboard(p);
        p.dispose();
        if (pages.isEmpty()) {
            add(new SearchPage(this)); // the panel is for searching, so there is always one
        }
        tabs.tabs().removeIf(t -> t.id() == p);
        showTabs();
        if (inIt) {
            page().focusStart();
        }
    }

    private List<MenuItem> menu(Page p) {
        List<Page> others = pages.stream().filter(o -> o != p && !o.pinned).toList();
        return List.of(pinItem(p), Menus.line(),
                Menus.item("close", "Close", null, () -> close(p)),
                Menus.unavailable(Menus.item(null, "Close Others", null, () -> others.forEach(this::close)), others.isEmpty() ? "No other tab can be closed" : null));
    }

    private MenuItem pinItem(Page p) {
        return Menus.item("pin", p.pinned ? "Unpin" : "Pin These Results", null, () -> pin(p, !p.pinned));
    }

    /** The page of this kind that the next search can use. */
    private <P extends Page> P free(Class<P> type) {
        return pages.stream().filter(p -> !p.pinned && type.isInstance(p)).map(type::cast).findFirst().orElse(null);
    }

    private SearchPage search() {
        SearchPage p = free(SearchPage.class);
        if (p == null) {
            p = new SearchPage(this);
            add(p);
        } else {
            select(p);
        }
        return p;
    }

    // ------------------------------------------------------------------ searching

    /** Asks something in the search tab; {@code now} also starts what waits for Enter. */
    void ask(SearchRequest r, boolean now) {
        search().ask(r, now);
    }

    /**
     * Goes to a kind of results.
     *
     * @param text what to look for, or null to go on with the text that is there
     */
    void go(SearchKind kind, String text) {
        SearchPage p = search();
        SearchRequest r = text == null ? p.request() : plain(text);
        ask(r.withKind(kind).withNames(SearchHistory.names(desk.settings), desk.settings.poolDeclarations, desk.settings.poolReferences), true);
    }

    /** Looks for exactly this text; as a reference it is a string. */
    void search(String text, SearchKind kind) {
        SearchRequest r = plain(text).withKind(kind);
        ask(kind == SearchKind.REFERENCES ? r.withNames(Set.of(ConstantPoolSearch.Kind.STRING), true, true) : r, true);
        page().focusStart();
    }

    private SearchRequest plain(String text) {
        return desk.start().withText(text.lines().findFirst().orElse("").strip());
    }

    /** Letters typed in a list. */
    void type(String text) {
        SearchPage p = page() instanceof SearchPage s ? s : search();
        p.bar.field.requestFocus();
        p.bar.field.setText(text);
        p.bar.field.end();
    }

    void usages(Sym s) {
        UsagesPage p = free(UsagesPage.class);
        if (p == null) {
            p = new UsagesPage(this);
            p.show(s);
            add(p);
        } else {
            p.show(s);
            select(p);
        }
    }

    void scan() {
        ScanPage p = free(ScanPage.class);
        if (p == null) {
            add(new ScanPage(this));
        } else {
            select(p);
        }
    }

    // ------------------------------------------------------------------ the last searches

    List<MenuItem> history() {
        List<MenuItem> m = new ArrayList<>();
        m.add(Menus.section("Last searches"));
        List<SearchRequest> all = desk.history.all();
        for (SearchRequest r : all) {
            MenuItem i = Menus.item("search", r.text().length() > 60 ? r.text().substring(0, 59) + "…" : r.text(), r.kind().label(), () -> {
                ask(r, true);
                page().focusStart();
            });
            i.setMnemonicParsing(false);
            m.add(i);
        }
        m.add(Menus.line());
        m.add(Menus.unavailable(Menus.item("trash", "Clear History", null, () -> desk.services.preferences().change(s -> desk.history.clear())), all.isEmpty() ? "Nothing was searched for yet" : null));
        return m;
    }

    void showHistory() {
        history.requestFocus();
        history.show();
    }

    // ------------------------------------------------------------------ for the workbench

    @Override
    public Node node() {
        return root;
    }

    @Override
    public List<Node> actions() {
        return actions;
    }

    @Override
    public List<MenuItem> more() {
        return List.of(pinItem(page()));
    }

    /** Never {@link Subject#NONE}: while the keyboard is here, commands aren't about the editor. */
    @Override
    public Subject subject() {
        Subject s = page().pane.subject();
        mine = s != Subject.NONE ? s : new Subject(null, null, null, null, null);
        return mine;
    }

    /** True for what is selected here and not somewhere else. */
    boolean isMine(Subject s) {
        return s == mine;
    }

    @Override
    public void focus() {
        page().focusStart();
    }
}

package com.javalens.fx.features.search;

import com.javalens.fx.components.Menus;
import com.javalens.fx.components.MoreBar;
import com.javalens.fx.components.RowActions;
import com.javalens.fx.components.RowContent;
import com.javalens.fx.components.Rows;
import com.javalens.fx.components.SplitBox;
import com.javalens.fx.components.StateView;
import com.javalens.fx.components.Texts;
import com.javalens.fx.workbench.CommandMenus;
import com.javalens.fx.workbench.EditorArea.How;
import com.javalens.fx.workbench.Subject;
import com.javalens.index.Sym;
import com.javalens.ui.common.editor.Symbols;
import com.javalens.ui.common.search.Found;
import com.javalens.ui.common.search.Overview;
import com.javalens.ui.common.search.ResultGroup;
import com.javalens.ui.common.search.ResultRow;
import com.javalens.ui.common.search.Results;
import com.javalens.ui.common.search.SearchKind;
import com.javalens.ui.common.search.SearchSession;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Results as a tree with the code of the selected one beside them. Every kind of result behaves the
 * same: one click shows it, Enter or a double-click opens it, and the menu is always the same one.
 */
final class ResultPane extends StackPane {
    /** Without this much room the code beside the results would be too narrow to read. */
    private static final int WIDE = 700;
    /** One width for all tabs of the panel. */
    private static final DoubleProperty CODE_WIDTH = new SimpleDoubleProperty(520);

    /** What the page around it can do for a result. */
    interface Host {
        /** Shows all results of a kind, or searches for them. */
        void act(Overview.Action a);

        /** Search again with only one of the two, or with both; null when these results don't know the difference. */
        Consumer<Boolean> onlyDeclarations();

        /** Looks for a text in one kind of place. */
        void search(String text, SearchKind kind);

        /** Letters typed in the list. */
        void typed(String text);
    }

    private final Desk desk;
    private final Host host;
    private final TreeView<ResultRow> rows;
    private final StateView state;
    private final BorderPane list = new BorderPane() {
        @Override
        public void requestFocus() {
            rows.requestFocus(); // the state view gives the keyboard to its content
        }
    };
    private final Preview preview;
    private final SourceLines lines;
    /** Rows of results that were shown before, so changing the chip and back keeps the place. */
    private final Map<Results, ResultItems> known = new WeakHashMap<>();
    private final ResultItems best = new ResultItems();
    private final Map<Found, Pattern> marksOf = new IdentityHashMap<>();
    private ResultItems items;
    private Results shown;
    private int cutAt = -1;
    /** There is something to show the code of. */
    private boolean any;
    /** Rows come and go, so what is selected says nothing now. */
    private boolean changing;
    /** The first result, selected for the user: until they go to a row themselves it stays the first one. */
    private TreeItem<ResultRow> first;

    ResultPane(Desk desk, String name, Host host) {
        this.desk = desk;
        this.host = host;
        rows = Rows.tree(name, this::row, new RowActions<ResultRow>().many()
                .onSelect(this::selected)
                .onClick(this::clicked)
                .onOpen(r -> open(r, How.KEEP))
                .onOpenBeside(r -> open(r, How.BESIDE))
                .menu(this::menu)
                .copy(ResultRows::copied)
                .onDelete(this::remove)
                .onType(host::typed)
                .onEscape(desk.workbench.editors()::focus));
        lines = new SourceLines(desk, rows::refresh);
        list.setCenter(rows);
        list.setMinSize(0, 0);
        state = new StateView(list);
        preview = new Preview(desk, () -> openSelected(How.KEEP));
        SplitBox split = new SplitBox("the code", Orientation.HORIZONTAL, state, preview, false, CODE_WIDTH.get(), 240);
        split.sizeProperty().bindBidirectional(CODE_WIDTH);
        getChildren().add(split);
        setMinSize(0, 0);
        widthProperty().addListener(o -> fit());
        fit();
    }

    /** The code is shown when the user wants it and there is room for it. */
    void fit() {
        boolean on = any && desk.settings.searchPreview && (getWidth() == 0 || getWidth() >= WIDE);
        if (on != preview.isVisible()) {
            preview.setVisible(on);
            Found f = found();
            if (on && f != null) {
                selected(f);
            }
        }
    }

    // ------------------------------------------------------------------ what is shown

    void showEmpty(String icon, String text, List<? extends Node> actions) {
        state.showEmpty(icon, text, actions);
        nothing();
    }

    void showLoading(String text, Runnable stop) {
        state.showLoading(text, stop);
    }

    void showError(String text, Runnable retry) {
        state.showError(text, retry);
        nothing();
    }

    private void nothing() {
        any = false;
        fit();
        preview.clear();
        lines.forget();
    }

    /** Shows the results of one search, also while more of them come in. */
    void show(Results r) {
        if (r != shown) {
            lines.forget();
            shown = r;
            use(known.computeIfAbsent(r, x -> new ResultItems()));
        }
        changed(() -> items.show(r));
        rows.refresh(); // the numbers of groups that got more
        some();
        state.showContent();
    }

    /** Shows the best results of every kind. */
    void show(SearchSession s, List<Overview.Section> sections) {
        shown = null;
        if (items != best) {
            lines.forget();
            use(best);
        }
        marksOf.clear();
        for (Overview.Section part : sections) {
            Results r = s.results(part.kind());
            part.children().forEach(c -> {
                if (r != null && c instanceof Found f && r.marks() != null) {
                    marksOf.put(f, r.marks());
                }
            });
        }
        changed(() -> best.show(sections));
        cut(-1, null, null);
        some();
        state.showContent();
    }

    private void changed(Runnable change) {
        TreeItem<ResultRow> at = rows.getSelectionModel().getSelectedItem();
        changing = true;
        if (at != null && at == first) {
            Rows.keepTop(rows, change);
        } else {
            Rows.keepPlace(rows, change);
        }
        changing = false;
        at = rows.getSelectionModel().getSelectedItem();
        if (at == null || at != first) {
            first = null;
        } else if (items.first() != first) {
            first = items.first();
            rows.getSelectionModel().clearAndSelect(rows.getRow(first)); // without scrolling: the user may be reading further down
        }
    }

    private void some() {
        any = true;
        fit();
    }

    private void use(ResultItems i) {
        if (items != null) {
            items.chosen = rows.getSelectionModel().getSelectedItem();
        }
        items = i;
        rows.getSelectionModel().clearSelection();
        rows.setRoot(i.root);
        i.root.setExpanded(true);
        preview.clear();
        if (i.chosen != null && rows.getRow(i.chosen) >= 0) {
            Rows.reveal(rows, i.chosen); // back to the chip where the user was before
        }
    }

    /** Only the first ones are listed; {@code n} under 0 when they are all there. */
    void cut(int n, String total, Runnable more) {
        if (n != cutAt) {
            cutAt = n;
            list.setBottom(n < 0 ? null : new MoreBar(n, total, more));
        }
    }

    private Pattern marks(ResultRow r) {
        return shown != null ? shown.marks() : r instanceof Found f ? marksOf.get(f) : null;
    }

    private RowContent row(ResultRow r) {
        if (r instanceof Found f) {
            lines.want(f);
        }
        return ResultRows.of(r, marks(r), items == best);
    }

    // ------------------------------------------------------------------ the selection

    /** The selected result, or null. */
    Found found() {
        TreeItem<ResultRow> i = rows.getSelectionModel().getSelectedItem();
        return i != null && i.getValue() instanceof Found f ? f : null;
    }

    boolean hasRows() {
        return !rows.getRoot().getChildren().isEmpty() && list.getParent() == state;
    }

    private void selected(ResultRow r) {
        if (changing || !preview.isVisible()) {
            return;
        }
        if (r instanceof Found f) {
            preview.show(f, marks(f), isOwnPattern());
        }
    }

    /** The pattern was typed by the user and can be of any kind. */
    private boolean isOwnPattern() {
        return shown == null || shown.request() != null && shown.request().regex();
    }

    /** One click shows the result: beside the list, or when there is no room in a preview tab. */
    private void clicked(ResultRow r) {
        first = null;
        if (!preview.isVisible() && r instanceof Found f) {
            desk.open(f, marks(f), How.PREVIEW);
        }
    }

    private boolean open(ResultRow r, How how) {
        if (r instanceof Found f) {
            return desk.open(f, marks(f), how);
        }
        if (r instanceof Overview.Action a) {
            host.act(a);
            return true;
        }
        return false;
    }

    /** Opens the selected result, or the first one. False when there is none. */
    boolean openSelected(How how) {
        if (rows.getSelectionModel().isEmpty() && !selectFirst()) {
            return false;
        }
        TreeItem<ResultRow> i = rows.getSelectionModel().getSelectedItem();
        return i != null && open(i.getValue(), how);
    }

    /** Selects the first result for the user, also when a better one comes later. */
    void chooseFirst() {
        if (selectFirst()) {
            first = rows.getSelectionModel().getSelectedItem();
        }
    }

    boolean selectFirst() {
        TreeItem<ResultRow> i = hasRows() ? items.first() : null;
        if (i == null) {
            return false;
        }
        Rows.reveal(rows, i);
        return true;
    }

    /** Another question is asked, so what was selected means nothing any more. */
    void deselect() {
        rows.getSelectionModel().clearSelection();
        best.chosen = null;
        known.values().forEach(i -> i.chosen = null);
        preview.clear();
    }

    boolean hasSelection() {
        return !rows.getSelectionModel().isEmpty();
    }

    /** The arrow keys of the search box: they move through the results while the user goes on typing. */
    void step(int by) {
        if (!hasRows()) {
            return;
        }
        if (rows.getSelectionModel().isEmpty()) {
            selectFirst();
            return;
        }
        first = null;
        int to = rows.getSelectionModel().getSelectedIndex() + by;
        TreeItem<ResultRow> i = rows.getTreeItem(Math.max(0, Math.min(rows.getExpandedItemCount() - 1, to)));
        Rows.reveal(rows, i);
    }

    /** The keyboard goes to the results. */
    @Override
    public void requestFocus() {
        state.requestFocus();
        if (hasRows() && rows.getSelectionModel().isEmpty()) {
            selectFirst();
        }
    }

    /** What Find Usages and the searches mean while the keyboard is here. */
    Subject subject() {
        Found f = found();
        return f == null ? Subject.NONE : f.isLiteral() || f.sym() == null ? Subject.text(f.isLiteral() ? f.sym().name() : null) : Subject.of(f.sym(), f.name());
    }

    // ------------------------------------------------------------------ the menu


    private List<MenuItem> menu(List<ResultRow> chosen) {
        ResultRow r = chosen.get(0);
        if (r instanceof Overview.Action a) {
            return List.of(Menus.item(null, a.text(), "Enter", () -> host.act(a)));
        }
        CommandMenus menus = desk.workbench.menus();
        Found f = r instanceof Found x ? x : r instanceof ResultGroup g && g.kind() == ResultGroup.Kind.FILE ? g.example() : null;
        boolean group = !(r instanceof Found);
        String noFile = f == null ? "Select a class, a file or a result first" : null;
        List<MenuItem> m = new ArrayList<>();
        m.add(Menus.unavailable(Menus.item("open", "Open", group ? null : "Enter", () -> open(f, group, How.KEEP)), noFile));
        m.add(Menus.unavailable(Menus.item("split", "Open Beside", group ? null : "Ctrl+Enter", () -> open(f, group, How.BESIDE)), noFile));
        m.add(Menus.line());

        boolean literal = f != null && !group && f.isLiteral();
        String name = f == null ? null : group ? ResultRows.fileName(f) : f.name();
        String noName = f == null ? noFile : name == null || !literal && f.sym() == null ? "The index doesn't know what this is in" : null;
        m.add(Menus.unavailable(Menus.item("usages", literal ? "Find Usages of This String" : "Find Usages", menus.key("usages"), () -> usages(f, group)),
                noName != null ? noName : !group && f.sym().kind().isResource() ? "Only classes, methods and fields have usages" : null));
        m.add(Menus.unavailable(Menus.item("route", "Show Call Trace", menus.key("callTrace"), () -> desk.workbench.run("callTrace", about(f, group))),
                noName != null ? noName : literal || !group && f.sym().kind().isResource() ? "Only a class, a method or a field has a call trace" : null));
        m.add(Menus.unavailable(Menus.item("search", literal ? "Search in Code for This String" : "Search in Code for This Name", null,
                () -> host.search(name, SearchKind.CODE)), noName));
        Consumer<Boolean> only = host.onlyDeclarations();
        String noDifference = "Only the results of References are declarations and references";
        m.add(Menus.unavailable(Menus.item(null, "References Only", null, () -> only.accept(false)), only == null ? noDifference : null));
        m.add(Menus.unavailable(Menus.item(null, "Declarations Only", null, () -> only.accept(true)), only == null ? noDifference : null));
        m.add(Menus.line());

        m.add(Menus.item("copy", chosen.size() > 1 ? "Copy Lines" : "Copy Line", "Ctrl+C",
                () -> desk.copy(chosen.stream().map(ResultRows::copied).collect(Collectors.joining("\n")))));
        m.add(Menus.unavailable(Menus.item(null, literal ? "Copy Value" : "Copy Name", null, () -> desk.copy(name)), noName));
        m.add(Menus.unavailable(Menus.item(null, "Copy Qualified Name", null, () -> desk.copy(qualified(f, group))), noFile));
        m.add(Menus.item(null, "Copy All Results", null, this::copyAll));
        m.add(Menus.line());

        String cannotRemove = shown == null ? "Show all results of one kind first" : null;
        m.add(Menus.unavailable(Menus.item(null, "Remove from Results", "Delete", () -> remove(chosen)), cannotRemove));
        m.add(Menus.line());
        m.add(Menus.item("expand", "Expand All", null, () -> ResultItems.unfold(rows.getRoot(), true)));
        m.add(Menus.item("collapse", "Collapse All", null, () -> ResultItems.unfold(rows.getRoot(), false)));
        return m;
    }

    private void open(Found f, boolean file, How how) {
        if (file) {
            f.entry().ifPresent(e -> desk.workbench.editors().open(e, null, how));
        } else {
            desk.open(f, marks(f), how);
        }
    }

    /** Of the class for a group, of the member for a result in it, and for a string the places that hold it. */
    private void usages(Found f, boolean ofClass) {
        if (!ofClass && f.isLiteral()) {
            host.search(f.sym().name(), SearchKind.REFERENCES);
        } else {
            desk.workbench.run("usages", about(f, ofClass));
        }
    }

    private static Subject about(Found f, boolean ofClass) {
        Sym s = ofClass && !f.sym().kind().isType() ? f.sym().enclosingType() : f.sym();
        return Subject.of(s, f.name());
    }

    private static String qualified(Found f, boolean file) {
        return f.outer() == null ? f.path() : file || f.sym() == null || f.isLiteral() ? f.outer().replace('/', '.') : Symbols.qualified(f.sym());
    }

    /** One result a line, with the file it is in. */
    private void copyAll() {
        List<Found> all = shown != null ? shown.tree().root().found() : best.root.getChildren().stream()
                .flatMap(s -> s.getChildren().stream()).map(TreeItem::getValue).filter(Found.class::isInstance).map(Found.class::cast).toList();
        Rows.copy(all.stream().map(f -> {
            String file = f.outer() == null ? f.path() : f.outer().replace('/', '.');
            int line = f.shownLine() > 0 ? f.shownLine() : f.line();
            return file + (line > 0 ? ":" + line : "") + "\t" + f.text();
        }).collect(Collectors.joining("\n")));
        desk.hint(Texts.count(all.size(), "result", "results") + " copied");
    }

    private void remove(List<ResultRow> chosen) {
        if (shown == null) {
            return;
        }
        int at = rows.getSelectionModel().getSelectedIndex();
        shown.remove(chosen);
        int last = rows.getExpandedItemCount() - 1;
        if (last >= 0) {
            Rows.reveal(rows, rows.getTreeItem(Math.min(at, last)));
        }
    }

    /** Files are read again: another engine is chosen, or archives were closed. */
    void forget() {
        preview.forget();
    }
}

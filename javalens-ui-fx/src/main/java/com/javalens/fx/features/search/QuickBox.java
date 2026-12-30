package com.javalens.fx.features.search;

import com.javalens.fx.components.Chips;
import com.javalens.fx.components.Menus;
import com.javalens.fx.components.Popups;
import com.javalens.fx.components.RowActions;
import com.javalens.fx.components.RowContent;
import com.javalens.fx.components.Rows;
import com.javalens.fx.components.StateView;
import com.javalens.fx.components.Texts;
import com.javalens.fx.theme.AppTheme;
import com.javalens.fx.workbench.EditorArea.How;
import com.javalens.fx.workbench.EditorArea.Recent;
import com.javalens.fx.workbench.Subject;
import com.javalens.ui.common.editor.Place;
import com.javalens.ui.common.editor.Symbols;
import com.javalens.ui.common.icons.Glyph;
import com.javalens.ui.common.platform.Command;
import com.javalens.ui.common.platform.Shortcut;
import com.javalens.ui.common.search.Found;
import com.javalens.ui.common.search.Overview;
import com.javalens.ui.common.search.Results;
import com.javalens.ui.common.search.SearchKind;
import com.javalens.ui.common.search.SearchRequest;
import com.javalens.ui.common.search.SearchSession;
import com.javalens.ui.common.theme.DesignTokens;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Quick search: the text, chips and scope of the Search panel in a small box, to go somewhere fast.
 * {@code >} lists the commands and {@code :} goes to a line. The last row opens the panel.
 */
final class QuickBox extends VBox {
    private static final int WIDTH = 880;
    private static final int EDGE = 24;
    private static final int ROWS = 13;
    private static final int PAUSE_MS = 100;
    private static final int TYPED_LIMIT = 100;
    private static final int EACH = 5;
    private static final int MOST = 200;
    private static final int COMMANDS = 3;
    private static final int RECENT = 8;
    private static final Pattern LINE = Pattern.compile(":\\s*(\\d{1,9})(?::(\\d{1,9}))?\\s*");
    /** Keys that go to a kind of results also when the box is open already. */
    private static final Map<String, SearchKind> CHIPS = Map.of("gotoClass", SearchKind.TYPES, "gotoSymbol", SearchKind.MEMBERS, "gotoFile", SearchKind.FILES);

    /** @param open what the row does, or null for a heading; {@code of} is the result it shows, or null */
    private record Row(RowContent content, Predicate<How> open, Object of) {
    }

    private final Desk desk;
    /** Opens the Search panel with a question. */
    private final BiConsumer<SearchRequest, Boolean> all;
    private final SearchBar bar;
    private final SearchSession session;
    private final SourceLines lines;
    private final ListView<Row> list;
    private final StateView state;
    private final Label summary = Texts.caption("");
    private Popup popup;
    /** The user went to a row, so it stays selected while more rows come. */
    private boolean moved;
    /** Enter was pressed before the names were there. */
    private How open;

    QuickBox(Desk desk, BiConsumer<SearchRequest, Boolean> all) {
        this.desk = desk;
        this.all = all;
        getStyleClass().addAll("jl-popup", "jl-chooser");
        session = new SearchSession(desk.searches, PAUSE_MS, TYPED_LIMIT);
        bar = new SearchBar(desk, "Quick search", "Search, > for commands, : for a line", this::asked);
        bar.setNarrow(true);
        list = Rows.list("Results", Row::content, new RowActions<Row>().openOnClick().onOpen(r -> go(r, How.KEEP)).onOpenBeside(r -> go(r, How.BESIDE))
                .menu(r -> menu(r.get(0))));
        list.setFocusTraversable(false);
        lines = new SourceLines(desk, list::refresh);
        state = new StateView(list);
        state.setPrefHeight(ROWS * (AppTheme.compact() ? DesignTokens.ROW_COMPACT : DesignTokens.ROW) + 2 * DesignTokens.SPACE_1);
        HBox kinds = new HBox(bar.kinds, bar.names, bar.scope);
        kinds.getStyleClass().add("jl-search-row");
        getChildren().addAll(bar.field, kinds, state, hints());
        addEventFilter(KeyEvent.KEY_PRESSED, this::keys);
        session.onChange(this::show);
    }

    private static Region space() {
        Region r = new Region();
        HBox.setHgrow(r, Priority.ALWAYS);
        return r;
    }

    private HBox hints() {
        HBox h = new HBox();
        h.getStyleClass().add("jl-chooser-hints");
        String usages = desk.workbench.menus().key("usages");
        String[] keys = {"Enter", "open", "Ctrl+Enter", "open beside", usages, "usages", ">", "commands", ":", "line"};
        for (int i = 0; i < keys.length; i += 2) {
            if (keys[i] != null) {
                Label does = Texts.caption(keys[i + 1]);
                does.setMinWidth(USE_PREF_SIZE);
                HBox pair = new HBox(Chips.keys(keys[i]), does);
                pair.getStyleClass().add("jl-key-hint");
                h.getChildren().add(pair);
            }
        }
        summary.setMinWidth(0);
        h.getChildren().addAll(space(), summary);
        return h;
    }

    /** @param text to start with, all of it selected, so typing replaces it */
    void open(Window owner, SearchKind kind, String text) {
        bar.show(SearchRequest.EMPTY.withNames(bar.request().names(), bar.request().declarations(), bar.request().references()).withKind(kind).withText(text));
        popup = Popups.box(this, owner, Math.min(WIDTH, owner.getWidth() - 2 * EDGE));
        popup.setOnHidden(e -> {
            session.stop();
            bar.dispose();
        });
        bar.field.requestFocus();
        bar.field.selectAll();
        asked();
        show();
    }

    void hide() {
        if (popup != null) {
            popup.hide();
        }
    }

    boolean isShowing() {
        return popup != null && popup.isShowing();
    }

    SearchBar bar() {
        return bar;
    }

    /** What the rows say, for tests. */
    List<String> rows() {
        return list.getItems().stream().map(r -> r.content().text()).toList();
    }

    // ------------------------------------------------------------------ asking

    private boolean isCommand() {
        return bar.field.getText().startsWith(">");
    }

    private boolean isLine() {
        return bar.field.getText().startsWith(":");
    }

    private void asked() {
        moved = false;
        open = null;
        SearchRequest r = bar.request();
        desk.lastQuick = isCommand() || isLine() ? "" : r.text(); // those are done, not looked for
        SearchRequest now = isCommand() || isLine() ? r.withText("").withKind(SearchKind.ALL) : r;
        if (now.equals(session.request())) {
            show();
        } else {
            session.ask(now);
        }
    }

    // ------------------------------------------------------------------ the rows

    private void show() {
        String text = bar.field.getText();
        SearchRequest q = session.request();
        for (SearchKind k : SearchKind.values()) {
            bar.kinds.setCount(k, session.count(k));
        }
        List<Row> rows = new ArrayList<>();
        String nothing;
        summary.setText("");
        if (isCommand()) {
            rows.addAll(commands(text.substring(1), Integer.MAX_VALUE));
            nothing = "No command is called that.";
        } else if (isLine()) {
            nothing = line(text, rows);
        } else if (q.fault() != null) {
            nothing = q.fault() + ".";
        } else if (q.isBlank() && q.kind() != SearchKind.STRINGS) {
            recent(rows);
            nothing = "Type to find types, members, strings and files.";
        } else if (desk.lens.workspace().roots().isEmpty()) {
            rows.addAll(commands(text, ROWS));
            nothing = "Open an archive or a folder to search in it.";
        } else {
            nothing = q.kind() == SearchKind.ALL ? best(q, rows) : one(q, rows);
        }
        fill(rows);
        if (rows.isEmpty()) {
            if (session.isLooking()) {
                state.showLoading("Searching…", null);
            } else {
                state.showEmpty("search", nothing, List.of());
            }
        } else {
            state.showContent();
        }
        if (open != null && !session.isLooking()) {
            How how = open;
            open = null;
            enter(how);
        }
    }

    private void fill(List<Row> rows) {
        Row was = list.getSelectionModel().getSelectedItem();
        list.getItems().setAll(rows);
        int at = -1;
        for (int i = 0; i < rows.size() && moved && was != null && at < 0; i++) {
            Row r = rows.get(i);
            at = r.of() != null && r.of().equals(was.of()) ? i : -1;
        }
        for (int i = 0; i < rows.size() && at < 0; i++) {
            at = rows.get(i).open() != null ? i : -1;
        }
        Rows.select(list, at);
    }

    private static Row heading(RowContent content) {
        return new Row(content, null, null);
    }

    private Row found(Found f, Results in) {
        lines.want(f);
        Pattern marks = in == null ? null : in.marks();
        return new Row(ResultRows.of(f, marks, true), how -> desk.open(f, marks, how), f);
    }

    private String best(SearchRequest q, List<Row> rows) {
        for (Overview.Section s : Overview.of(session, EACH)) {
            if (!s.kind().isTyped()) {
                continue; // these are for the panel
            }
            rows.add(heading(ResultRows.of(s, null, true)));
            Results in = session.results(s.kind());
            s.children().forEach(c -> {
                if (c instanceof Found f) {
                    rows.add(found(f, in));
                } else if (c instanceof Overview.Action a && a.does() == Overview.Does.SHOW_ALL) {
                    rows.add(new Row(ResultRows.of(a, null, true), how -> {
                        bar.kinds.setValue(a.kind());
                        return false; // the box stays
                    }, a));
                }
            });
        }
        List<Row> commands = commands(q.text(), COMMANDS);
        if (!commands.isEmpty()) {
            rows.add(heading(RowContent.heading("Commands")));
            rows.addAll(commands);
        }
        if (!session.isLooking()) {
            rows.add(new Row(RowContent.of(Glyph.icon("search"), "Search the code and the references for “" + shortened(q.text()) + "”").detail("in the Search panel"),
                    how -> all(q), "all"));
        }
        return "";
    }

    private String one(SearchRequest q, List<Row> rows) {
        Results r = session.results(q.kind());
        if (r == null) {
            return session.isSlow() && q.kind() == SearchKind.CODE ? "Every class has to be decompiled for this text. Press Enter to search anyway."
                    : session.waitsForEnter() ? "Press Enter to search." : "Type to search.";
        }
        summary.setText(r.summary());
        if (r.error() != null) {
            return "The search failed: " + r.error();
        }
        r.tree().root().found().stream().limit(MOST).forEach(f -> rows.add(found(f, r)));
        if (rows.isEmpty()) {
            return r.isRunning() ? "Searching…" : "Nothing matches “" + shortened(q.text()) + "”.";
        }
        rows.add(new Row(RowContent.of(Glyph.icon("list"), "Show all " + (r.isAtLeast() ? "of more than " : "") + q.kind().counted(r.total())).detail("in the Search panel"),
                how -> all(q), "all"));
        return "";
    }

    private static String shortened(String t) {
        return t.length() > 60 ? t.substring(0, 59) + "…" : t;
    }

    private boolean all(SearchRequest q) {
        hide();
        all.accept(q, true);
        return true;
    }

    private void recent(List<Row> rows) {
        List<Recent> files = desk.workbench.editors().recent();
        if (!files.isEmpty()) {
            rows.add(heading(RowContent.heading("Recent files")));
            files.stream().limit(RECENT).forEach(f -> rows.add(new Row(RowContent.of(f.glyph(), f.name()).detail(f.where()).tip(f.tip()),
                    how -> desk.workbench.editors().open(f.input(), null, how), f)));
        }
        List<SearchRequest> past = desk.history.all();
        if (!past.isEmpty()) {
            rows.add(heading(RowContent.heading("Last searches")));
            past.stream().limit(RECENT).forEach(p -> rows.add(new Row(RowContent.of(Glyph.icon("history"), p.text()).detail(p.kind().label()), how -> {
                bar.show(p);
                bar.field.end();
                asked();
                session.enter();
                return false;
            }, p)));
        }
    }

    /** Commands whose name has all these words. Those that can't run now say why. */
    private List<Row> commands(String text, int most) {
        String[] words = text.toLowerCase(Locale.ROOT).strip().split("\\s+");
        List<Row> rows = new ArrayList<>();
        for (Command.Menu m : Command.Menu.values()) {
            for (List<Command> section : desk.services.commands().menu(m)) {
                for (Command c : section) {
                    if (c.isMenu()) {
                        c.children().forEach(x -> command(x, c.label() + ": " + x.label(), m, words, rows));
                    } else {
                        command(c, c.label(), m, words, rows);
                    }
                }
            }
        }
        return rows.size() > most ? rows.subList(0, most) : rows;
    }

    private void command(Command c, String label, Command.Menu menu, String[] words, List<Row> rows) {
        String name = label.toLowerCase(Locale.ROOT);
        for (String w : words) {
            if (!name.contains(w)) {
                return;
            }
        }
        String why = desk.services.commands().unavailable(c);
        String key = desk.workbench.menus().key(c.id());
        RowContent row = (why == null ? RowContent.of(Glyph.icon(c.icon() == null ? "command" : c.icon()), label.replace("…", "")).detail(menu.plain())
                : RowContent.note(label.replace("…", "")).detail(why)).atRight(key);
        rows.add(new Row(row, how -> {
            hide();
            desk.services.commands().run(c); // says why when it can't
            return true;
        }, c));
    }

    /** @return what to say when there is no row */
    private String line(String text, List<Row> rows) {
        Matcher m = LINE.matcher(text);
        if (desk.workbench.editors().current() == null || !desk.workbench.editors().current().isFile()) {
            return "Open a file first to go to a line in it.";
        }
        if (!m.matches()) {
            return "Type the number of a line, or line:column.";
        }
        int line = Integer.parseInt(m.group(1));
        int column = m.group(2) == null ? 1 : Integer.parseInt(m.group(2));
        rows.add(new Row(RowContent.of(Glyph.icon("forward"), "Go to line " + Texts.count(line) + (m.group(2) == null ? "" : ", column " + column))
                .detail(desk.workbench.editors().current().name()), how -> {
            desk.workbench.editors().jump(() -> desk.workbench.editors().current().show(new Place.Line(line, column)));
            desk.workbench.editors().focus();
            return true;
        }, "line"));
        return "";
    }

    // ------------------------------------------------------------------ keys and mouse

    /** A row that opens something closes the box first, so the keyboard ends up where the row leads. */
    private boolean go(Row r, How how) {
        if (r.open() == null) {
            return false;
        }
        boolean stays = r.of() instanceof Overview.Action || r.of() instanceof SearchRequest;
        if (!stays) {
            if (r.of() instanceof Found) {
                desk.keep(session.request());
            }
            hide();
        }
        r.open().test(how);
        if (stays) {
            bar.field.requestFocus();
        }
        return true;
    }

    private void enter(How how) {
        if (session.isLooking()) {
            open = how; // these are still the results for the letters before
            return;
        }
        boolean waits = !bar.request().kind().isTyped() && session.waitsForEnter();
        Row r = list.getSelectionModel().getSelectedItem();
        if (waits || r == null) {
            session.enter();
        } else {
            go(r, how);
        }
    }

    private void keys(KeyEvent e) {
        int at = list.getSelectionModel().getSelectedIndex();
        int step = switch (e.getCode()) {
            case DOWN -> 1;
            case UP -> -1;
            case PAGE_DOWN -> ROWS - 1;
            case PAGE_UP -> 1 - ROWS;
            default -> 0;
        };
        if (step != 0 && !bar.kinds.isFocusWithin() && !e.isAltDown()) {
            step(at, step);
            e.consume();
        } else if (e.getCode() == KeyCode.ESCAPE) {
            hide(); // at once, also when there is text in the field
            e.consume();
        } else if (e.getCode() == KeyCode.ENTER && !bar.scope.isFocused() && !bar.names.isFocused()) {
            enter(e.isControlDown() ? How.BESIDE : How.KEEP);
            e.consume();
        } else {
            String id = desk.services.keys().command(new Shortcut(e.getCode().getCode(), e.isControlDown(), e.isAltDown(), e.isShiftDown()));
            if (id == null) {
                return;
            }
            Row r = list.getSelectionModel().getSelectedItem();
            if (CHIPS.containsKey(id)) {
                bar.kinds.setValue(CHIPS.get(id));
                e.consume();
            } else if (id.equals("findInFiles")) {
                all(session.request().withKind(SearchKind.CODE));
                e.consume();
            } else if (id.equals("usages") && r != null && r.of() instanceof Found f) {
                usages(f);
                e.consume();
            }
        }
    }

    /** Goes to the next row that does something; from the last one to the first and back. */
    private void step(int at, int by) {
        int n = list.getItems().size();
        if (n == 0) {
            return;
        }
        moved = true;
        int to = Math.abs(by) == 1 ? Math.floorMod(at + by, n) : Math.max(0, Math.min(n - 1, at + by));
        int way = by > 0 ? 1 : -1;
        for (int i = 0; i < n && list.getItems().get(to).open() == null; i++) {
            to = Math.floorMod(to + way, n);
        }
        Rows.select(list, to);
    }

    private void usages(Found f) {
        hide();
        if (f.isLiteral() || f.sym() == null) {
            all.accept(SearchRequest.EMPTY.withText(f.name() == null ? f.text() : f.name()).withKind(SearchKind.REFERENCES)
                    .withNames(java.util.Set.of(com.javalens.index.query.ConstantPoolSearch.Kind.STRING), true, true), true);
        } else {
            desk.workbench.run("usages", Subject.of(f.sym(), f.name()));
        }
    }

    private List<MenuItem> menu(Row r) {
        if (!(r.of() instanceof Found f)) {
            return List.of();
        }
        List<MenuItem> m = new ArrayList<>(List.of(Menus.item("open", "Open", "Enter", () -> go(r, How.KEEP)), Menus.item("split", "Open Beside", "Ctrl+Enter", () -> go(r, How.BESIDE)),
                Menus.line(), Menus.item("usages", f.isLiteral() ? "Find Usages of This String" : "Find Usages", desk.workbench.menus().key("usages"), () -> usages(f)),
                Menus.item("search", "Show in Search", null, () -> all(session.request())), Menus.line()));
        if (f.sym() != null && !f.isLiteral()) {
            m.add(4, Menus.item("hierarchy", "Type Hierarchy", desk.workbench.menus().key("typeHierarchy"), () -> {
                hide();
                desk.workbench.run("typeHierarchy", Subject.of(f.sym(), f.name()));
            }));
            if (f.sym().kind().isType() || f.sym().kind().isMember()) {
                m.add(5, Menus.item("route", "Show Call Trace", desk.workbench.menus().key("callTrace"), () -> {
                    hide();
                    desk.workbench.run("callTrace", Subject.of(f.sym(), f.name()));
                }));
            }
        }
        if (f.name() != null) {
            m.add(Menus.item("copy", f.isLiteral() ? "Copy Value" : "Copy Name", null, () -> desk.copy(f.name())));
        }
        m.add(Menus.item(null, "Copy Qualified Name", null, () -> desk.copy(f.outer() == null ? f.path() : f.sym() == null || f.isLiteral() ? f.outer().replace('/', '.')
                : Symbols.qualified(f.sym()))));
        return m;
    }
}

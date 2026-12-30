package com.javalens.fx.features.calltrace;

import com.javalens.core.TaskScheduler.Priority;
import com.javalens.core.WorkspaceListener;
import com.javalens.fx.components.Availability;
import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.Menus;
import com.javalens.fx.components.RowActions;
import com.javalens.fx.components.RowContent;
import com.javalens.fx.components.Rows;
import com.javalens.fx.components.SearchField;
import com.javalens.fx.components.SplitBox;
import com.javalens.fx.components.StateView;
import com.javalens.fx.components.Texts;
import com.javalens.fx.components.Tips;
import com.javalens.fx.features.calltrace.TraceItem.CallRow;
import com.javalens.fx.features.calltrace.TraceItem.NextRow;
import com.javalens.fx.features.calltrace.TraceItem.NoteRow;
import com.javalens.fx.features.calltrace.TraceItem.Row;
import com.javalens.fx.features.calltrace.TraceItem.StepRow;
import com.javalens.fx.features.calltrace.TraceItem.WayRow;
import com.javalens.fx.workbench.EditorArea.How;
import com.javalens.fx.workbench.Subject;
import com.javalens.fx.workbench.ViewContent;
import com.javalens.fx.workbench.Workbench;
import com.javalens.index.Signatures;
import com.javalens.index.Sym;
import com.javalens.index.SymbolKind;
import com.javalens.index.WorkspaceIndex;
import com.javalens.index.graph.CallSearch;
import com.javalens.index.graph.CallSearch.Start;
import com.javalens.index.graph.CallSearch.Step;
import com.javalens.index.graph.StartKind;
import com.javalens.ui.common.calltrace.CallTrace;
import com.javalens.ui.common.calltrace.CallTrace.Chain;
import com.javalens.ui.common.calltrace.CallTrace.Group;
import com.javalens.ui.common.calltrace.CallTrace.Next;
import com.javalens.ui.common.calltrace.CallTrace.Question;
import com.javalens.ui.common.editor.Symbols;
import com.javalens.ui.common.hierarchy.Hierarchy;
import com.javalens.ui.common.hierarchy.Hierarchy.Level;
import com.javalens.ui.common.hierarchy.Hierarchy.Node;
import com.javalens.ui.common.icons.Glyph;
import com.javalens.ui.common.platform.Messages;
import com.javalens.ui.common.platform.NavigationHistory;
import com.javalens.ui.common.platform.Tasks;
import com.javalens.ui.common.search.SearchTexts;
import javafx.collections.ObservableList;
import javafx.geometry.Orientation;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** At the left where the program can start, at the right the way from there to what was asked for, and what comes next. */
final class CallTraceView implements ViewContent {
    static final String ID = "tw.calltrace";
    /** Rows of one kind that are shown before the user asks for more. */
    static final int MOST = 500;
    private static final double STARTS_WIDTH = 340;
    private static final double LEAST_WIDTH = 160;
    /** Below this width the two lists stand on top of each other. */
    private static final double SIDE_BY_SIDE = 520;
    /** Most traces are complete before this, so their rows appear once and don't move any more. */
    private static final long FIRST_LOOK_NANOS = 250_000_000;
    private static final long NEXT_LOOK_NANOS = 200_000_000;

    /** @param variable the local variable or parameter that led to the class, or null */
    private record Asked(Question question, String variable) {
        String title() {
            Sym s = question.about();
            String name = s.kind().isType() ? s.name() : s.kind() == SymbolKind.FIELD ? Symbols.withClass(s)
                    : (s.kind() == SymbolKind.CONSTRUCTOR ? "" : Signatures.simpleTypeName(s.owner()) + ".") + Signatures.nameWithParams(s).replace("<init>", Signatures.simpleTypeName(s.owner()));
            return variable == null ? name : name + ", the class of " + variable;
        }
    }

    /**
     * A kind of starting point, one of them, or a row that brings more.
     *
     * @param total how many there are of the kind
     * @param start null for the kind itself and for more of it
     * @param shown for the row that brings more: how many are above it; otherwise 0
     */
    private record Begin(StartKind kind, int total, Start start, int shown) {
        boolean more() {
            return shown > 0;
        }
    }

    private final Workbench workbench;
    private final BorderPane node = new BorderPane();
    private final TreeView<Begin> starts;
    private final TreeView<Row> rows;
    private final StateView startsState;
    private final StateView state;
    private final BorderPane left = new BorderPane();
    private final BorderPane right = new BorderPane();
    /** What the trace is of, and "12 starting points · 148 methods on the way · 35 ms". */
    private final Label title = Texts.strong("");
    private final Label summary = Texts.muted("");
    private final SearchField field = SearchField.filter("Filter the starting points", "Filter starting points");
    private final ToggleButton libraries = Buttons.toggle("jar", "Include libraries", null);
    private final Button back;
    private final Button forward;
    private final Button stop;
    private final NavigationHistory<Asked> history = new NavigationHistory<>();
    private final Map<StartKind, TreeItem<Begin>> groups = new EnumMap<>(StartKind.class);
    private final Map<StartKind, Integer> most = new EnumMap<>(StartKind.class);
    private double startsWidth = STARTS_WIDTH;
    private Boolean sideBySide;

    private Asked shown;
    private CallTrace trace;
    /** What comes after the target; the same for every starting point. */
    private TraceItem next;
    private Start chosen;
    /** Goes up with every question, so an answer to an older one is dropped and its search ends. */
    private volatile int wanted;
    /** The same for the trace at the right. */
    private volatile int chain;
    private volatile boolean stopped;
    private boolean running;
    private boolean setting;

    CallTraceView(Workbench w) {
        workbench = w;
        starts = Rows.tree("Starting points", this::row, new RowActions<Begin>()
                .onSelect(this::choose)
                .onClick(b -> open(b, How.PREVIEW))
                .onOpen(b -> open(b, How.KEEP))
                .onOpenBeside(b -> open(b, How.BESIDE))
                .menu(b -> menu(b.get(0)))
                .copy(b -> b.start() == null ? b.kind().label() : Symbols.qualified(b.start().sym()))
                .onEscape(this::leave)
                .onType(this::startFilter));
        rows = Rows.tree("Call trace", this::row, new RowActions<Row>()
                .onClick(r -> open(r, How.PREVIEW))
                .onOpen(r -> open(r, How.KEEP))
                .onOpenBeside(r -> open(r, How.BESIDE))
                .menu(r -> menu(r.get(0)))
                .copy(this::text)
                .onEscape(this::leave));
        startsState = new StateView(starts);
        libraries.setSelected(w.services().preferences().get().includeLibrariesInSearch);
        libraries.selectedProperty().addListener((o, was, now) -> w.services().preferences().change(s -> s.includeLibrariesInSearch = now));
        w.services().preferences().follow(s -> s.includeLibrariesInSearch, on -> {
            libraries.setSelected(on);
            if (shown != null) {
                Asked a = new Asked(new Question(shown.question().about(), on), shown.variable());
                history.moved(a);
                show(a, null);
            }
        });
        back = Buttons.icon("back", "Back to the call trace before", () -> step(history.back()));
        forward = Buttons.icon("forward", "Forward to the call trace after", () -> step(history.forward()));
        stop = Buttons.icon("stop", "Stop the search", () -> stopped = true);
        history.onChange(this::historyChanged);
        historyChanged();
        running(false);

        HBox top = new HBox(field, libraries);
        HBox.setHgrow(field, javafx.scene.layout.Priority.ALWAYS);
        top.getStyleClass().addAll("jl-view-bar", "jl-view-row", "jl-trace-filter");
        left.setTop(top);
        left.setCenter(startsState);
        left.setMinSize(0, 0);
        title.setMinWidth(0);
        summary.setMinWidth(0);
        HBox head = new HBox(title, summary);
        head.getStyleClass().addAll("jl-view-bar", "jl-view-row", "jl-trace-head");
        right.setTop(head);
        right.setCenter(rows);
        right.setMinSize(0, 0);
        state = new StateView(node);
        node.setMinSize(0, 0);
        node.widthProperty().addListener((o, was, now) -> arrange(now.doubleValue() >= SIDE_BY_SIDE));
        arrange(true);
        field.textProperty().addListener(o -> showStarts());
        field.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.DOWN || e.getCode() == KeyCode.ENTER) {
                focusStarts();
                e.consume();
            } else if (e.getCode() == KeyCode.ESCAPE && field.getText().isEmpty()) {
                leave(); // the Esc before this one emptied the box
                e.consume();
            }
        });
        w.services().lens().workspace().addListener(new WorkspaceListener() {
            @Override
            public void archivesChanged() {
                w.services().ui().execute(CallTraceView.this::askAgain);
            }

            @Override
            public void indexChanged(WorkspaceIndex index, boolean complete) {
                if (complete) {
                    w.services().ui().execute(CallTraceView.this::askAgain);
                }
            }
        });
        showNothing();
    }

    // ------------------------------------------------------------------ the panel

    @Override
    public javafx.scene.Node node() {
        return state;
    }

    @Override
    public List<javafx.scene.Node> actions() {
        return List.of(stop, back, forward);
    }

    @Override
    public Subject subject() {
        Sym s;
        if (StateView.hasKeyboard(rows)) {
            TreeItem<Row> i = rows.getSelectionModel().getSelectedItem();
            s = i == null ? null : sym(i.getValue());
        } else {
            TreeItem<Begin> i = starts.getSelectionModel().getSelectedItem();
            s = i == null || i.getValue().start() == null ? null : i.getValue().start().sym();
        }
        return s == null ? Subject.NONE : Subject.of(s, s.name());
    }

    @Override
    public void focus() {
        state.requestFocus();
        if (trace != null) {
            focusStarts();
        }
    }

    private void focusStarts() {
        startsState.requestFocus();
        if (starts.getSelectionModel().isEmpty()) {
            selectFirst();
        }
    }

    /** Esc: first out of the filter, then back to the editor. */
    private void leave() {
        if (field.getText().isEmpty()) {
            workbench.editors().focus();
        } else {
            field.clear();
        }
    }

    private void startFilter(String firstLetter) {
        field.requestFocus();
        field.appendText(firstLetter);
        field.end();
    }

    /** Side by side, or on top of each other when the panel is at the side of the window. */
    private void arrange(boolean wide) {
        if (sideBySide != null && sideBySide == wide) {
            return;
        }
        sideBySide = wide;
        SplitBox split = wide ? new SplitBox("the starting points", Orientation.HORIZONTAL, left, right, true, startsWidth, LEAST_WIDTH)
                : new SplitBox("the trace", Orientation.VERTICAL, left, right, false, STARTS_WIDTH, LEAST_WIDTH);
        if (wide) {
            split.sizeProperty().addListener((o, was, now) -> startsWidth = now.doubleValue());
        }
        node.setCenter(split);
    }

    private void historyChanged() {
        Availability.set(back, history.canGoBack() ? null : "This is the first call trace");
        Availability.set(forward, history.canGoForward() ? null : "There is no call trace after this one");
    }

    private void running(boolean on) {
        running = on;
        Availability.set(stop, on ? null : "Nothing is searched right now");
    }

    // ------------------------------------------------------------------ asking

    /** @param variable the name of the variable whose class this is, or null */
    void ask(Question q, String variable) {
        Asked a = new Asked(q, variable);
        history.visit(a);
        show(a, null);
    }

    private void step(Asked a) {
        show(new Asked(new Question(a.question().about(), libraries.isSelected()), a.variable()), null);
    }

    /** Archives were opened, closed or indexed: other callers may be there now. */
    private void askAgain() {
        if (shown != null) {
            show(shown, chosen);
        }
    }

    private void showNothing() {
        String key = workbench.menus().key("callTrace");
        state.showEmpty("route", "Put the caret on a class, method or field" + (key == null ? "" : " and press " + key)
                + ". You see every way that leads there from the start of the program, and what it calls next.", null, null);
    }

    /** @param before the starting point to select again when it is still there, or null */
    private void show(Asked a, Start before) {
        shown = a;
        int me = ++wanted;
        chain++;
        stopped = false;
        running(true);
        state.showLoading("Looking for everything that leads to " + a.title() + "…", () -> stopped = true);
        WorkspaceIndex index = workbench.services().lens().workspace().index();
        BooleanSupplier halt = () -> stopped || wanted != me;
        Tasks.Task[] task = {null};
        workbench.services().later(Priority.SEARCH, () -> {
            Question now = CallTrace.renewed(index, a.question());
            if (now == null) {
                return null;
            }
            CallTrace t = new CallTrace(index, now);
            long[] due = {System.nanoTime() + FIRST_LOOK_NANOS};
            try {
                t.search(() -> {
                    if (System.nanoTime() >= due[0] && !halt.getAsBoolean()) {
                        due[0] = System.nanoTime() + NEXT_LOOK_NANOS;
                        if (task[0] == null) {
                            task[0] = workbench.services().tasks().start("Call trace of " + a.title(), () -> stopped = true);
                        }
                        workbench.services().ui().execute(() -> found(t, a, me, before));
                    }
                }, halt);
            } finally {
                if (task[0] != null) {
                    task[0].end();
                }
            }
            return t;
        }, t -> {
            if (wanted != me) {
                return;
            }
            running(false);
            if (t == null) {
                forget();
                state.showEmpty("route", a.title() + " is not in the open archives any more.", null, null);
                return;
            }
            shown = new Asked(t.question(), a.variable());
            history.moved(shown);
            found(t, shown, me, before);
        }, error -> {
            if (wanted == me) {
                running(false);
                forget();
                state.showError("The call trace can't be read: " + Messages.reason(error), () -> show(a, before));
            }
        });
    }

    /** The answer, or a part of it while the search goes on. */
    private void found(CallTrace t, Asked a, int me, Start before) {
        if (wanted != me) {
            return;
        }
        boolean first = trace != t;
        if (first) {
            forget();
            trace = t;
            next = new TraceItem(new NoteRow("Loading…", false));
            readNext(t, me, MOST);
        }
        if (chosen != null && !t.starts().contains(chosen)) {
            chosen = null; // for a class that nobody calls the search begins once more, with its constants
        }
        title.setText(a.title());
        summary.setText(summary(t));
        Tips.set(title, Symbols.qualified(a.question().about()));
        Tips.set(summary, summary.getText() + "\nThe ways that are possible in the code. Calls by reflection can't be seen.");
        showStarts();
        state.showContent();
        if (chosen == null) {
            Start again = before == null ? null : t.starts().stream().filter(s -> s.kind() == before.kind() && Symbols.qualified(s.sym()).equals(Symbols.qualified(before.sym()))).findFirst().orElse(null);
            if (again == null || !select(again)) {
                selectFirst();
            }
        } else if (!running) {
            showChain(chosen); // now the other ways are known too
        }
        if (chosen == null && (first || !running)) {
            rows.getRoot().getChildren().setAll(List.of(next)); // nobody calls it, but it calls others
        }
    }

    private void forget() {
        trace = null;
        next = null;
        chosen = null;
        chain++;
        groups.clear();
        most.clear();
        setting = true;
        starts.getRoot().getChildren().clear();
        rows.getRoot().getChildren().clear();
        field.clear();
        setting = false;
    }

    private String summary(CallTrace t) {
        String found = Texts.count(t.starts().size(), "starting point", "starting points") + " · " + Texts.count(t.methods(), "method", "methods") + " on the way";
        if (running) {
            return found + " so far";
        }
        return found + (t.isComplete() ? "" : ", stopped") + " · " + SearchTexts.time(Math.max(1, t.millis()));
    }

    // ------------------------------------------------------------------ the starting points

    private void showStarts() {
        if (trace == null || setting) {
            return;
        }
        String text = field.getText().strip().toLowerCase(Locale.ROOT);
        List<TreeItem<Begin>> now = new ArrayList<>();
        setting = true; // while rows come and go the tree selects others by itself
        for (Group g : trace.groups()) {
            List<Start> all = text.isEmpty() ? g.starts() : g.starts().stream().filter(s -> position(s, text) >= 0).toList();
            if (all.isEmpty()) {
                continue;
            }
            TreeItem<Begin> item = groups.computeIfAbsent(g.kind(), k -> {
                TreeItem<Begin> i = new TreeItem<>();
                i.setExpanded(true);
                return i;
            });
            item.setValue(new Begin(g.kind(), all.size(), null, 0));
            fill(item.getChildren(), g.kind(), all);
            now.add(item);
        }
        if (!starts.getRoot().getChildren().equals(now)) {
            starts.getRoot().getChildren().setAll(now);
        }
        starts.refresh(); // what the filter marks
        starts.getSelectionModel().clearSelection();
        if (chosen != null) {
            select(chosen);
        }
        setting = false;
        if (!now.isEmpty() || running) {
            startsState.showContent();
        } else if (!text.isEmpty()) {
            startsState.showEmpty("filter", "No starting point contains that text.", null, null);
        } else if (!trace.isComplete()) {
            startsState.showEmpty("route", "The search was stopped before it found a starting point.", "Search again", this::askAgain);
        } else {
            startsState.showEmpty("route", "Nothing " + (shown.question().libraries() ? "in the open archives" : "outside of libraries") + " leads to it.", null, null);
        }
    }

    private void fill(ObservableList<TreeItem<Begin>> rows, StartKind kind, List<Start> all) {
        int show = Math.min(all.size(), most.getOrDefault(kind, MOST));
        List<Begin> want = new ArrayList<>(show + 1);
        all.subList(0, show).forEach(s -> want.add(new Begin(kind, 0, s, 0)));
        if (show < all.size()) {
            want.add(new Begin(kind, all.size(), null, show));
        }
        int same = 0;
        while (same < rows.size() && same < want.size() && rows.get(same).getValue().equals(want.get(same))) {
            same++;
        }
        if (same < rows.size()) {
            rows.remove(same, rows.size());
        }
        rows.addAll(want.subList(same, want.size()).stream().map(TreeItem::new).toList());
    }

    private void selectFirst() {
        for (TreeItem<Begin> g : starts.getRoot().getChildren()) {
            if (!g.getChildren().isEmpty()) {
                g.setExpanded(true);
                starts.getSelectionModel().select(g.getChildren().get(0));
                return;
            }
        }
    }

    private boolean select(Start s) {
        TreeItem<Begin> g = groups.get(s.kind());
        TreeItem<Begin> i = g == null || !g.isExpanded() ? null : g.getChildren().stream().filter(x -> s.equals(x.getValue().start())).findFirst().orElse(null);
        if (i == null || starts.getRow(i) < 0) {
            return false;
        }
        starts.getSelectionModel().select(i);
        return true;
    }

    private void choose(Begin b) {
        if (!setting && b.start() != null && !b.start().equals(chosen)) {
            chosen = b.start();
            showChain(chosen);
        }
    }

    private static int position(Start s, String text) {
        return Symbols.withClass(s.sym()).toLowerCase(Locale.ROOT).indexOf(text);
    }

    private RowContent row(Begin b) {
        Start s = b.start();
        if (s == null) {
            return b.more() ? showMore(b.shown(), b.total()) : RowContent.heading(b.kind().label()).count(b.total()).tip(explain(b.kind()));
        }
        List<String> detail = new ArrayList<>();
        if (s.why() != null) {
            detail.add(s.why());
        }
        String where = Signatures.packageName(s.sym().owner());
        if (!where.isEmpty()) {
            detail.add(where);
        }
        String name = Symbols.withClass(s.sym());
        RowContent c = RowContent.of(Glyph.of(s.sym().kind(), s.sym().flags()), name).detail(detail.isEmpty() ? null : String.join(" · ", detail))
                .atRight(s.steps() == 0 ? null : Texts.count(s.steps(), "step", "steps")).tip(Symbols.qualified(s.sym()) + "\n" + s.sym().archive().name() + "\n" + explain(s.kind()));
        String text = field.getText().strip().toLowerCase(Locale.ROOT);
        int at = text.isEmpty() ? -1 : position(s, text);
        return at < 0 ? c : c.marked(List.of(new RowContent.Range(at, at + text.length())));
    }

    private static RowContent showMore(int shown, int total) {
        return RowContent.note(String.format(Locale.ENGLISH, "First %,d of %,d shown. Show more", shown, total));
    }

    private static String explain(StartKind k) {
        return switch (k) {
            case WEB -> "Called for a request";
            case MAIN -> "The program can be started here";
            case CONTAINER -> "Called by the application server or a framework";
            case CONFIG -> "Nothing calls it, but a configuration file names its class";
            case OUTSIDE -> "Nothing in the open archives calls it, but it overrides a method that Java or a library calls";
            case LOADING -> "Runs when Java loads the class";
            case NONE -> "Nothing in the open archives calls it: it is not used, or it is called by reflection";
            case CIRCLE -> "Only called by methods that it leads to itself";
        };
    }

    // ------------------------------------------------------------------ the trace

    private void showChain(Start s) {
        int me = ++chain;
        CallTrace t = trace;
        Chain c = t.chain(s);
        List<TraceItem> steps = steps(c, 0);
        List<TreeItem<Row>> all = new ArrayList<>(steps);
        all.add(next);
        rows.getSelectionModel().clearSelection();
        rows.getRoot().getChildren().setAll(all);
        rows.scrollTo(0);
        findOthers(t, c, 0, steps, me);
    }

    private static List<TraceItem> steps(Chain c, int from) {
        List<TraceItem> all = new ArrayList<>();
        for (int i = from; i < c.steps().size(); i++) {
            all.add(new TraceItem(new StepRow(c, i, 0)));
        }
        return all;
    }

    /** Puts the other ways under the steps that have some. */
    private void findOthers(CallTrace t, Chain c, int from, List<TraceItem> steps, int me) {
        if (!t.isComplete() || steps.size() < 2) {
            return;
        }
        workbench.services().later(Priority.NAVIGATE, () -> t.others(c, () -> chain != me), all -> {
            if (chain != me) {
                return;
            }
            for (int i = 0; i < steps.size(); i++) {
                List<Chain> others = all.get(from + i);
                if (!others.isEmpty()) {
                    steps.get(i).setValue(new StepRow(c, from + i, others.size()));
                    steps.get(i).getChildren().setAll(others.stream().map(o -> new TraceItem(new WayRow(o), 0, item -> {
                        List<TraceItem> own = steps(o, o.own());
                        item.getChildren().setAll(own);
                        findOthers(t, o, o.own(), own, me);
                    })).toList());
                }
            }
        }, error -> workbench.services().messages().error("The other ways can't be read: " + Messages.reason(error), error));
    }

    private void readNext(CallTrace t, int me, int limit) {
        TraceItem title = next;
        workbench.services().later(Priority.NAVIGATE, () -> t.next(limit, () -> wanted != me), n -> {
            if (wanted == me) {
                title.setValue(new NextRow(n));
                fill(title, n.below(), n.level(), n.none(), () -> readNext(t, me, limit * 10));
                title.setExpanded(true);
            }
        }, error -> {
            if (wanted == me) {
                title.setValue(new NoteRow("What it calls can't be read: " + Messages.reason(error), false));
            }
        });
    }

    private void fill(TraceItem to, Hierarchy h, Level l, String none, Runnable more) {
        List<TraceItem> below = new ArrayList<>();
        for (Node n : l.nodes()) {
            CallRow r = new CallRow(h, n);
            below.add(n.isLeaf() ? new TraceItem(r) : new TraceItem(r, MOST, this::read));
        }
        if (below.isEmpty()) {
            below.add(new TraceItem(new NoteRow(none, false)));
        } else if (l.total() > l.nodes().size()) {
            TraceItem rest = new TraceItem(new NoteRow(showMore(l.nodes().size(), l.total()).name(), true));
            below.add(rest);
            to.mores(more);
        }
        to.getChildren().setAll(below);
    }

    private void read(TraceItem i) {
        CallRow r = (CallRow) i.getValue();
        int me = wanted;
        workbench.services().later(Priority.SEARCH, () -> r.from().below(r.node(), i.most, () -> wanted != me), l -> {
            if (wanted == me) {
                fill(i, r.from(), l, "Calls nothing" + (libraries.isSelected() ? "" : " outside of libraries"), () -> {
                    i.most *= 10;
                    i.again();
                });
            }
        }, error -> {
            if (wanted == me) {
                i.getChildren().setAll(List.of(new TraceItem(new NoteRow("Can't be read: " + Messages.reason(error), false))));
            }
        });
    }

    private RowContent row(Row r) {
        return switch (r) {
            case StepRow s -> row(s);
            case WayRow w -> {
                Step here = w.chain().steps().get(w.chain().own() - 1);
                Sym through = w.chain().steps().get(w.chain().own()).sym();
                int left = w.chain().steps().size() - w.chain().own();
                yield RowContent.of(Glyph.icon("route"), "or " + Symbols.withClass(through)).detail(detail(CallTrace.lead(here), Texts.count(left, "step", "steps")))
                        .tip("Another way from here: through " + Symbols.qualified(through));
            }
            case NextRow n -> RowContent.heading(n.next().title()).count(n.next().level().total());
            case CallRow c -> {
                Node n = c.node();
                Glyph g = n.sym() != null ? Glyph.of(n.sym().kind(), n.sym().flags()) : Glyph.of(SymbolKind.METHOD);
                yield RowContent.of(g, n.name()).detail(detail(n.detail(), n.lines().isEmpty() ? null : "line " + n.lines().get(0))).atRight(n.isRecursive() ? "recursive" : null)
                        .tip(n.qualified() + "\n" + (n.sym() == null ? "Not in the open archives" : n.sym().archive().name()));
            }
            case NoteRow n -> RowContent.note(n.text());
        };
    }

    private static RowContent row(StepRow r) {
        Step s = r.chain().steps().get(r.at());
        boolean target = r.at() == r.chain().steps().size() - 1;
        boolean loads = !target && s.sym().kind().isType();
        String where = s.sym().archive().name() + (s.copies() > 1 ? " and " + Texts.count(s.copies() - 1, "other archive", "other archives") : "");
        String more = s.how() == CallSearch.How.CREATES ? "\nJava or a framework calls the next method later, for example in another thread"
                : r.others() > 0 ? "\n" + Texts.count(r.others(), "other way leads", "other ways lead") + " on from here. Unfold the row to see " + (r.others() == 1 ? "it" : "them") : "";
        return RowContent.of(Glyph.of(s.sym().kind(), s.sym().flags()), Symbols.withClass(s.sym())).number(r.at() + 1)
                .detail(detail(target ? "the target" : loads ? "when it loads" : null, CallTrace.lead(s), Signatures.packageName(s.sym().owner()), s.copies() > 1 ? "in " + s.copies() + " archives" : null))
                .atRight(r.others() == 0 ? null : "+" + Texts.count(r.others(), "way", "ways")).tip(Symbols.qualified(s.sym()) + "\n" + where + more);
    }

    private static String detail(String... parts) {
        List<String> some = java.util.Arrays.stream(parts).filter(p -> p != null && !p.isEmpty()).toList();
        return some.isEmpty() ? null : String.join(" · ", some);
    }

    private static Sym sym(Row r) {
        return switch (r) {
            case StepRow s -> s.chain().steps().get(s.at()).sym();
            case WayRow w -> w.chain().steps().get(w.chain().own()).sym();
            case CallRow c -> c.node().sym();
            case NextRow n -> null;
            case NoteRow n -> null;
        };
    }

    private String text(Row r) {
        Sym s = sym(r);
        return r instanceof CallRow c ? c.node().qualified() : s != null ? Symbols.qualified(s) : row(r).name();
    }

    // ------------------------------------------------------------------ going there

    private boolean open(Begin b, How how) {
        if (b.start() != null) {
            open(trace.chain(b.start()), 0, how);
            return true;
        }
        if (b.more() && how != How.PREVIEW) {
            most.put(b.kind(), b.shown() * 10);
            showStarts();
            starts.getSelectionModel().select(groups.get(b.kind()).getChildren().get(b.shown())); // the first of those that came
        }
        return b.more(); // Enter folds a title
    }

    private boolean open(Row r, How how) {
        switch (r) {
            case StepRow s -> open(s.chain(), s.at(), how);
            case WayRow w -> {
                if (how != How.PREVIEW) {
                    return false; // Enter unfolds it
                }
                open(w.chain(), w.chain().own() - 1, how);
            }
            case CallRow c -> {
                if (c.node().sym() == null) {
                    if (how != How.PREVIEW) {
                        workbench.services().messages().hint(c.node().qualified() + " is not in the open archives");
                    }
                    return true;
                }
                workbench.navigator().open(c.node().sym(), how);
            }
            case NoteRow n -> {
                if (n.more() && how != How.PREVIEW) {
                    ((TraceItem) rows.getSelectionModel().getSelectedItem().getParent()).more();
                }
                return n.more();
            }
            case NextRow n -> {
                return false;
            }
        }
        return true;
    }

    /** The line of a step that leads to the next one, or the declaration of the target. */
    private void open(Chain c, int at, How how) {
        Step s = c.steps().get(at);
        workbench.navigator().open(s.sym(), s.line(), CallTrace.nameOnLine(c, at), how);
    }

    private List<MenuItem> menu(Begin b) {
        return b.start() == null ? List.of() : menu(trace.chain(b.start()), 0);
    }

    private List<MenuItem> menu(Row r) {
        return switch (r) {
            case StepRow s -> menu(s.chain(), s.at());
            case WayRow w -> List.of(Menus.item("open", "Open", null, () -> open(w.chain(), w.chain().own() - 1, How.KEEP)), Menus.line(), copyTrace(w.chain()));
            case CallRow c -> menu(c.node());
            case NextRow n -> List.of();
            case NoteRow n -> List.of();
        };
    }

    private List<MenuItem> menu(Chain c, int at) {
        Sym s = c.steps().get(at).sym();
        List<MenuItem> m = new ArrayList<>();
        m.add(Menus.item("open", "Open", "Enter", () -> open(c, at, How.KEEP)));
        m.add(Menus.item("split", "Open Beside", "Ctrl+Enter", () -> open(c, at, How.BESIDE)));
        if (c.steps().get(at).line() > 0) {
            m.add(Menus.item(null, "Go to Its Declaration", null, () -> workbench.navigator().open(s, How.KEEP)));
        }
        m.add(Menus.line());
        m.addAll(workbench.menus().items("callTrace", "callHierarchy", "callees", "usages"));
        m.add(Menus.line());
        m.add(copyTrace(c));
        names(m, s.name(), Symbols.qualified(s));
        return m;
    }

    private List<MenuItem> menu(Node n) {
        List<MenuItem> m = new ArrayList<>();
        String missing = n.sym() == null ? "It is not in the open archives" : null;
        m.add(Menus.unavailable(Menus.item("open", "Open", "Enter", () -> workbench.navigator().open(n.sym(), How.KEEP)), missing));
        m.add(Menus.unavailable(Menus.item("split", "Open Beside", "Ctrl+Enter", () -> workbench.navigator().open(n.sym(), How.BESIDE)), missing));
        m.add(Menus.line());
        if (n.sym() != null) {
            m.addAll(workbench.menus().items("callTrace", "callHierarchy", "callees", "usages"));
            m.add(Menus.line());
        }
        names(m, n.name().replaceFirst("\\(.*", ""), n.qualified());
        return m;
    }

    private void names(List<MenuItem> m, String name, String qualified) {
        m.add(Menus.item("copy", "Copy Name", null, () -> copy(name, name)));
        m.add(Menus.item(null, "Copy Qualified Name", "Ctrl+C", () -> copy(qualified, qualified)));
    }

    private MenuItem copyTrace(Chain c) {
        return Menus.item("paste", "Copy as Stack Trace", null, () -> copy(c.stackTrace(), "the way with " + Texts.count(c.steps().size(), "step", "steps")));
    }

    private void copy(String text, String said) {
        Rows.copy(text);
        workbench.services().messages().hint("Copied: " + said);
    }
}

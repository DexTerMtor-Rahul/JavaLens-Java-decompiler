package com.javalens.fx.features.hierarchy;

import com.javalens.core.TaskScheduler.Priority;
import com.javalens.core.WorkspaceListener;
import com.javalens.fx.components.Availability;
import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.ChoiceBar;
import com.javalens.fx.components.Menus;
import com.javalens.fx.components.RowActions;
import com.javalens.fx.components.RowContent;
import com.javalens.fx.components.Rows;
import com.javalens.fx.components.SearchField;
import com.javalens.fx.components.StateView;
import com.javalens.fx.features.hierarchy.HierarchyItem.Row;
import com.javalens.fx.workbench.EditorArea.How;
import com.javalens.fx.workbench.Subject;
import com.javalens.fx.workbench.ViewContent;
import com.javalens.fx.workbench.Workbench;
import com.javalens.index.SymbolKind;
import com.javalens.index.WorkspaceIndex;
import com.javalens.ui.common.editor.Symbols;
import com.javalens.ui.common.hierarchy.Hierarchy;
import com.javalens.ui.common.hierarchy.Hierarchy.Kind;
import com.javalens.ui.common.hierarchy.Hierarchy.Level;
import com.javalens.ui.common.hierarchy.Hierarchy.Node;
import com.javalens.ui.common.hierarchy.Hierarchy.Part;
import com.javalens.ui.common.hierarchy.Hierarchy.Question;
import com.javalens.ui.common.hierarchy.Hierarchy.Role;
import com.javalens.ui.common.icons.Glyph;
import com.javalens.ui.common.platform.Messages;
import com.javalens.ui.common.platform.NavigationHistory;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.value.ObservableValue;
import javafx.scene.control.Button;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** One question at a time, with the ones before it behind Back. */
final class HierarchyView implements ViewContent {
    static final String ID = "tw.hierarchy";
    private static final int MOST = 1_000;

    private final Workbench workbench;
    private final TreeView<Row> rows;
    private final StateView state;
    private final BorderPane node = new BorderPane();
    private final SearchField field = SearchField.filter("Filter the hierarchy", "Filter loaded rows");
    private final ChoiceBar<Kind> kinds = ChoiceBar.segments("What to show");
    private final MenuButton part;
    private final ToggleButton libraries = Buttons.toggle("jar", "Include libraries", null);
    private final Button back;
    private final Button forward;
    private final SimpleStringProperty count = new SimpleStringProperty();
    private final NavigationHistory<Question> history = new NavigationHistory<>();
    private Question shown;
    /** Goes up with every question, so an answer to an older one is dropped and its search ends. */
    private volatile int wanted;
    private boolean setting;

    HierarchyView(Workbench w) {
        workbench = w;
        rows = Rows.tree("Hierarchy", this::row, new RowActions<Row>()
                .onClick(r -> open(r, How.PREVIEW))
                .onOpen(r -> open(r, How.KEEP))
                .onOpenBeside(r -> open(r, How.BESIDE))
                .menu(r -> menu(r.get(0)))
                .copy(r -> r.node() == null ? r.note() : r.node().qualified())
                .onEscape(this::leave)
                .onType(this::startFilter));
        state = new StateView(rows);
        for (Kind k : Kind.values()) {
            kinds.add(k, k.label());
        }
        kinds.valueProperty().addListener((o, was, now) -> {
            if (!setting && shown != null) {
                ask(shown.with(now));
            } else if (!setting) {
                showNothing();
            }
        });
        part = Buttons.dropDown(Part.FULL.label(), null, "How much of the type hierarchy", this::parts);
        part.getStyleClass().add("flat");
        libraries.setSelected(w.services().preferences().get().includeLibrariesInSearch);
        libraries.selectedProperty().addListener((o, was, now) -> w.services().preferences().change(s -> s.includeLibrariesInSearch = now));
        w.services().preferences().follow(s -> s.includeLibrariesInSearch, on -> {
            libraries.setSelected(on);
            if (shown != null) {
                history.moved(shown.withLibraries(on));
                show(shown.withLibraries(on));
            }
        });
        back = Buttons.icon("back", "Back to the hierarchy before", () -> step(history.back()));
        forward = Buttons.icon("forward", "Forward to the hierarchy after", () -> step(history.forward()));
        history.onChange(this::historyChanged);
        historyChanged();

        HBox filter = new HBox(field, libraries);
        HBox.setHgrow(field, javafx.scene.layout.Priority.ALWAYS);
        HBox choice = new HBox(kinds, part);
        VBox top = new VBox(choice, filter);
        top.getStyleClass().add("jl-view-bar");
        choice.getStyleClass().add("jl-view-row");
        filter.getStyleClass().add("jl-view-row");
        node.setTop(top);
        node.setCenter(state);
        node.setMinSize(0, 0);
        field.textProperty().addListener(o -> filter());
        field.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.DOWN || e.getCode() == KeyCode.ENTER) {
                focusRows();
                e.consume();
            } else if (e.getCode() == KeyCode.ESCAPE && field.getText().isEmpty()) {
                leave(); // the Esc before this one emptied the box
                e.consume();
            }
        });
        w.services().lens().workspace().addListener(new WorkspaceListener() {
            @Override
            public void archivesChanged() {
                w.services().ui().execute(HierarchyView.this::askAgain);
            }

            @Override
            public void indexChanged(WorkspaceIndex index, boolean complete) {
                if (complete) {
                    w.services().ui().execute(HierarchyView.this::askAgain);
                }
            }
        });
        showNothing();
    }

    // ------------------------------------------------------------------ the panel

    @Override
    public javafx.scene.Node node() {
        return node;
    }

    @Override
    public List<javafx.scene.Node> actions() {
        return List.of(back, forward);
    }

    @Override
    public ObservableValue<String> count() {
        return count;
    }

    @Override
    public Subject subject() {
        Node n = selected();
        return n == null || n.sym() == null ? Subject.NONE : Subject.of(n.sym(), n.sym().name());
    }

    @Override
    public void focus() {
        if (rows.getRoot() == null || shown == null) {
            kinds.button(kinds.getValue()).requestFocus();
        } else {
            focusRows();
        }
    }

    private void focusRows() {
        state.requestFocus();
        if (rows.getSelectionModel().isEmpty()) {
            rows.getSelectionModel().select(0);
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

    private Node selected() {
        TreeItem<Row> i = rows.getSelectionModel().getSelectedItem();
        return i == null || i.getValue() == null ? null : i.getValue().node();
    }

    private List<MenuItem> parts() {
        List<MenuItem> m = new ArrayList<>();
        for (Part p : Part.values()) {
            m.add(Menus.choice(p.label(), shown != null && shown.part() == p, () -> {
                if (shown != null) {
                    ask(shown.with(p));
                }
            }));
        }
        return m;
    }

    private void historyChanged() {
        Availability.set(back, history.canGoBack() ? null : "This is the first hierarchy");
        Availability.set(forward, history.canGoForward() ? null : "There is no hierarchy after this one");
    }

    // ------------------------------------------------------------------ asking

    void ask(Question q) {
        field.clear();
        history.visit(q);
        show(q);
    }

    private void step(Question q) {
        field.clear();
        show(q.withLibraries(libraries.isSelected()));
    }

    /** Archives were opened, closed or indexed: other types and callers may be there now. */
    private void askAgain() {
        if (shown != null) {
            show(shown);
        }
    }

    private void showNothing() {
        part.setVisible(false);
        part.setManaged(false);
        Kind k = kinds.getValue();
        String key = workbench.menus().key(k == Kind.TYPE ? "typeHierarchy" : k == Kind.CALLERS ? "callHierarchy" : "callees");
        state.showEmpty("hierarchy", "Put the caret on " + (k == Kind.TYPE ? "a class" : "a method") + (key == null ? "" : " and press " + key) + ".", null, null);
    }

    private record Answer(Question question, Hierarchy hierarchy, Node top) {
    }

    private void show(Question q) {
        shown = q;
        int me = ++wanted;
        setting = true;
        kinds.setValue(q.kind());
        setting = false;
        part.setText(q.part().label());
        part.setVisible(q.kind() == Kind.TYPE);
        part.setManaged(q.kind() == Kind.TYPE);
        count.set(null);
        if (q.impossible() != null) {
            rows.getRoot().getChildren().clear();
            boolean type = q.kind() == Kind.CALLERS && q.about() != null;
            state.showEmpty("hierarchy", q.impossible(), type ? "Show Call Trace" : null, type ? () -> workbench.run("callTrace", Subject.of(q.about(), null)) : null);
            return;
        }
        state.showLoading("Looking in the index…", null);
        WorkspaceIndex index = workbench.services().lens().workspace().index();
        workbench.services().later(Priority.SEARCH, () -> {
            Question now = new Hierarchy(index, q).renewed();
            Hierarchy h = now == null ? null : new Hierarchy(index, now);
            return new Answer(now, h, h == null ? null : h.top());
        }, a -> {
            if (wanted != me) {
                return;
            }
            if (a.top() == null) {
                rows.getRoot().getChildren().clear();
                state.showEmpty("hierarchy", Symbols.shortName(q.about()) + " is not in the open archives any more.", null, null);
                return;
            }
            shown = a.question();
            history.moved(a.question());
            show(a.hierarchy(), a.top(), me);
        }, error -> {
            if (wanted == me) {
                state.showError("The hierarchy can't be read: " + Messages.reason(error), () -> show(q));
            }
        });
    }

    private void show(Hierarchy h, Node top, int me) {
        HierarchyItem first = new HierarchyItem(top, MOST, i -> read(h, i, me));
        rows.getRoot().getChildren().setAll(List.of(first));
        first.setExpanded(true);
        rows.getSelectionModel().select(0);
        state.showContent();
    }

    private void read(Hierarchy h, HierarchyItem i, int me) {
        Node n = i.node();
        boolean self = n.role() == Role.SELF;
        record Below(Level level, String summary) {
        }
        workbench.services().later(Priority.SEARCH, () -> {
            Level l = h.below(n, i.most, () -> wanted != me);
            return new Below(l, self ? h.summary(l) : null);
        }, b -> {
            if (wanted != me) {
                return;
            }
            i.fill(b.level(), none(n));
            filter();
            if (self) {
                count.set(b.summary());
                if (!StateView.hasKeyboard(field)) {
                    Rows.reveal(rows, i);
                }
            } else if (n.role() == Role.ABOVE) {
                i.all().forEach(c -> c.setExpanded(true)); // down to the type that was asked for
            }
        }, error -> {
            if (wanted == me) {
                i.note("Can't be read: " + Messages.reason(error));
            }
        });
    }

    private String none(Node n) {
        String where = libraries.isSelected() ? "" : " outside of libraries";
        return switch (shown.kind()) {
            case CALLERS -> (n.sym().kind() == SymbolKind.FIELD ? "Nobody uses it" : "No callers") + (where.isEmpty() ? " in the open archives" : where);
            case CALLEES -> "Calls nothing" + where;
            case TYPE -> shown.part() == Part.SUPERTYPES ? "No supertypes" : "No subtypes" + (where.isEmpty() ? " in the open archives" : where);
        };
    }

    // ------------------------------------------------------------------ the rows

    private void filter() {
        String text = text();
        for (TreeItem<Row> i : rows.getRoot().getChildren()) {
            ((HierarchyItem) i).filter(text.isEmpty() ? null : n -> position(n, text) >= 0);
        }
    }

    private String text() {
        return field.getText().strip().toLowerCase(Locale.ROOT);
    }

    private static int position(Node n, String text) {
        return n.name().toLowerCase(Locale.ROOT).indexOf(text);
    }

    private RowContent row(Row r) {
        Node n = r.node();
        if (n == null) {
            return RowContent.note(r.note());
        }
        Glyph g = n.sym() != null ? Glyph.of(n.sym().kind(), n.sym().flags()) : Glyph.of(n.isType() ? SymbolKind.CLASS : SymbolKind.METHOD);
        String tip = n.qualified() + "\n" + (n.sym() == null ? "Not in the open archives" : n.sym().archive().name());
        RowContent c = RowContent.of(g, n.name()).detail(n.detail()).atRight(n.isRecursive() ? "recursive" : null).tip(tip);
        String text = text();
        int at = text.isEmpty() ? -1 : position(n, text);
        return at < 0 ? c : c.marked(List.of(new RowContent.Range(at, at + text.length())));
    }

    private boolean open(Row r, How how) {
        Node n = r.node();
        if (n == null) {
            if (r.more() && how != How.PREVIEW) {
                HierarchyItem all = (HierarchyItem) rows.getSelectionModel().getSelectedItem().getParent();
                all.most *= 10;
                all.again();
            }
            return r.more();
        }
        if (n.sym() == null) {
            if (how != How.PREVIEW) {
                workbench.services().messages().hint(n.qualified() + " is not in the open archives");
            }
            return false; // Enter unfolds it instead
        }
        open(n, n.lines().isEmpty() || n.role() != Role.CALLER ? 0 : n.lines().get(0), how);
        return true;
    }

    /** @param line where a caller calls, or 0 for the declaration */
    private void open(Node n, int line, How how) {
        workbench.navigator().open(n.sym(), line, line == 0 ? null : called(n), how);
    }

    /** The name that stands on the line of a call, to select it there. */
    private String called(Node caller) {
        TreeItem<Row> i = rows.getSelectionModel().getSelectedItem();
        Node of = i == null || i.getValue().node() != caller || i.getParent() == null || i.getParent().getValue() == null ? null : i.getParent().getValue().node();
        return of == null || of.sym() == null ? null : of.name().replaceFirst("\\(.*", "");
    }

    private List<MenuItem> menu(Row r) {
        Node n = r.node();
        if (n == null) {
            return List.of();
        }
        List<MenuItem> m = new ArrayList<>();
        String missing = n.sym() == null ? "It is not in the open archives" : null;
        m.add(Menus.unavailable(Menus.item("open", "Open", "Enter", () -> open(r, How.KEEP)), missing));
        m.add(Menus.unavailable(Menus.item("split", "Open Beside", "Ctrl+Enter", () -> open(r, How.BESIDE)), missing));
        if (n.role() == Role.CALLER && n.lines().size() > 1) {
            m.add(Menus.sub(null, "Open at Line", n.lines().stream().limit(20)
                    .<MenuItem>map(l -> Menus.item(null, "Line " + l, null, () -> open(n, l, How.KEEP))).toList()));
        }
        if (n.role() == Role.CALLER && !n.lines().isEmpty()) {
            m.add(Menus.item(null, "Go to Its Declaration", null, () -> open(n, 0, How.KEEP)));
        }
        m.add(Menus.line());
        if (n.sym() != null) {
            m.addAll(workbench.menus().items("usages", "typeHierarchy", "callHierarchy", "callees", "callTrace"));
        } else {
            m.add(Menus.item("hierarchy", "Type Hierarchy", workbench.menus().key("typeHierarchy"), () -> ask(Question.ofType(n.type(), libraries.isSelected()))));
        }
        m.add(Menus.line());
        m.add(Menus.item("copy", "Copy Name", null, () -> copy(n.name().replaceFirst("\\(.*", ""))));
        m.add(Menus.item(null, "Copy Qualified Name", "Ctrl+C", () -> copy(n.qualified())));
        return m;
    }

    private void copy(String text) {
        Rows.copy(text);
        workbench.services().messages().hint("Copied: " + text);
    }
}

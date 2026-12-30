package com.javalens.fx.features.structure;

import com.javalens.core.Settings;
import com.javalens.core.nav.Target;
import com.javalens.fx.components.Menus;
import com.javalens.fx.components.RowActions;
import com.javalens.fx.components.RowContent;
import com.javalens.fx.components.Rows;
import com.javalens.fx.components.SearchField;
import com.javalens.fx.components.StateView;
import com.javalens.fx.workbench.ClassEditor;
import com.javalens.fx.workbench.EditorArea.How;
import com.javalens.fx.workbench.Subject;
import com.javalens.fx.workbench.ViewContent;
import com.javalens.fx.workbench.Workbench;
import com.javalens.index.Signatures;
import com.javalens.index.Sym;
import com.javalens.ui.common.editor.Members;
import com.javalens.ui.common.editor.Outline;
import com.javalens.ui.common.editor.Place;
import com.javalens.ui.common.editor.Symbols;
import com.javalens.ui.common.icons.Glyph;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** The Structure panel: types, methods and fields of the class in front as a tree. It follows the caret. */
final class StructureView implements ViewContent {
    private final Workbench workbench;
    private final Settings settings;
    private final SearchField field = SearchField.filter("Filter the structure", "Filter members");
    private final TreeView<Outline.Node> rows;
    private final StateView state;
    private final BorderPane node = new BorderPane();
    /** Nested types the user has folded, by their names, so they stay folded when the class is read again. */
    private final Set<String> folded = new HashSet<>();
    private ClassEditor editor;
    private Members members = Members.NONE;
    private boolean unreadable;

    StructureView(Workbench w) {
        workbench = w;
        settings = w.services().lens().settings();
        rows = Rows.tree("Structure", this::row, new RowActions<Outline.Node>()
                .onClick(n -> go(n.sym()))
                .onOpen(n -> {
                    go(n.sym());
                    editor.focus();
                    return true;
                })
                .onOpenBeside(n -> workbench.editors().open(editor.input(), place(n.sym()), How.BESIDE))
                .menu(n -> menu(n.get(0).sym()))
                .copy(n -> n.sym().name())
                .onEscape(this::leave)
                .onType(this::startFilter));
        state = new StateView(rows);
        StackPane box = new StackPane(field);
        box.getStyleClass().add("jl-filter-box");
        node.setTop(box);
        node.setCenter(state);
        node.setMinSize(0, 0);
        field.textProperty().addListener(o -> fill());
        field.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.DOWN) {
                focusRows();
                e.consume();
            } else if (e.getCode() == KeyCode.ENTER) {
                firstMatch();
                e.consume();
            } else if (e.getCode() == KeyCode.ESCAPE && field.getText().isEmpty()) {
                leave(); // the Esc before this one emptied the box
                e.consume();
            }
        });
        w.services().preferences().follow(s -> List.of(s.structureByName, s.structureFields), x -> fill());
        w.editors().onChange(this::update);
        w.editors().onCaret(this::follow);
        fill();
        update();
    }

    // ------------------------------------------------------------------ the panel

    @Override
    public Node node() {
        return node;
    }

    @Override
    public List<MenuItem> more() {
        return List.of(
                Menus.check("Sort by Name", settings.structureByName, on -> workbench.services().preferences().change(s -> s.structureByName = on)),
                Menus.check("Show Fields", settings.structureFields, on -> workbench.services().preferences().change(s -> s.structureFields = on)));
    }

    @Override
    public Subject subject() {
        TreeItem<Outline.Node> i = rows.getSelectionModel().getSelectedItem();
        return i == null || i.getValue() == null ? Subject.NONE : Subject.of(i.getValue().sym(), i.getValue().sym().name());
    }

    @Override
    public void focus() {
        if (rows.getRoot().getChildren().isEmpty()) {
            field.requestFocus();
        } else {
            focusRows();
        }
    }

    private void focusRows() {
        rows.requestFocus();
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

    private String filter() {
        return field.getText().strip().toLowerCase(Locale.ROOT);
    }

    // ------------------------------------------------------------------ the members

    /** Another file is in front, or more is known about this one. */
    private void update() {
        ClassEditor now = workbench.editors().current() instanceof ClassEditor c ? c : null;
        Members found = now == null ? Members.NONE : now.members();
        boolean broken = now != null && now.isUnreadable();
        if (now != editor || found != members || broken != unreadable) {
            unreadable = broken;
            if (now != editor) {
                folded.clear();
            }
            editor = now;
            members = found;
            fill();
        } else {
            follow();
        }
    }

    private void fill() {
        String text = filter();
        List<Outline.Node> found = Outline.of(members, new Outline.Options(text, settings.structureByName, settings.structureFields));
        rows.getRoot().getChildren().setAll(found.stream().map(n -> item(n, !text.isEmpty())).toList());
        if (!found.isEmpty()) {
            state.showContent();
            if (text.isEmpty()) {
                follow();
            } else {
                select(firstMatch(rows.getRoot()));
            }
        } else if (editor == null) {
            state.showEmpty("structure", "Open a class to see what is in it.", null, null);
        } else if (!text.isEmpty()) {
            state.showEmpty("filter", "No member contains “" + field.getText().strip() + "”.", "Clear the filter", field::clear);
        } else if (editor.isUnreadable()) {
            state.showEmpty("structure", "The class can't be read, so its members are unknown.", null, null);
        } else {
            state.showEmpty("structure", "The members appear here as soon as the class is decompiled and indexed.", null, null);
        }
    }

    private TreeItem<Outline.Node> item(Outline.Node n, boolean filtered) {
        TreeItem<Outline.Node> i = new TreeItem<>(n);
        n.children().forEach(c -> i.getChildren().add(item(c, filtered)));
        String type = n.sym().owner();
        i.setExpanded(filtered || !folded.contains(type));
        if (!filtered) {
            i.expandedProperty().addListener((o, was, now) -> {
                if (now) {
                    folded.remove(type);
                } else {
                    folded.add(type);
                }
            });
        }
        return i;
    }

    private RowContent row(Outline.Node n) {
        Sym s = n.sym();
        String name = s.kind().isType() ? s.name().substring(s.name().lastIndexOf('.') + 1) : Signatures.nameWithParams(s);
        String type = s.kind().isType() ? "" : Signatures.typeSuffix(s);
        RowContent c = RowContent.of(Glyph.of(s.kind(), s.flags()), name).detail(type.isEmpty() ? null : type);
        int at = n.match() ? name.toLowerCase(Locale.ROOT).indexOf(filter()) : -1;
        return at < 0 ? c : c.marked(List.of(new RowContent.Range(at, at + filter().length())));
    }

    // ------------------------------------------------------------------ the caret

    /** Selects the member the caret is in, above all of them the class. While the user filters, the selection is theirs. */
    private void follow() {
        if (editor == null || !filter().isEmpty() || rows.getRoot().getChildren().isEmpty()) {
            return;
        }
        TreeItem<Outline.Node> best = nearest(rows.getRoot(), editor.line(), null);
        if (best == null) {
            best = rows.getRoot().getChildren().get(0);
        }
        while (best != null && best != rows.getRoot() && rows.getRow(best) < 0) {
            best = best.getParent(); // it is in a folded type
        }
        select(best);
    }

    private void select(TreeItem<Outline.Node> i) {
        if (i != null && i != rows.getRoot() && rows.getSelectionModel().getSelectedItem() != i) {
            Rows.reveal(rows, i);
        }
    }

    /** The member that begins nearest above a line. */
    private static TreeItem<Outline.Node> nearest(TreeItem<Outline.Node> in, int line, TreeItem<Outline.Node> best) {
        for (TreeItem<Outline.Node> i : in.getChildren()) {
            int at = i.getValue().member().line();
            if (at <= line && (best == null || at >= best.getValue().member().line())) {
                best = i;
            }
            best = nearest(i, line, best);
        }
        return best;
    }

    private static TreeItem<Outline.Node> firstMatch(TreeItem<Outline.Node> in) {
        for (TreeItem<Outline.Node> i : in.getChildren()) {
            TreeItem<Outline.Node> found = i.getValue().match() ? i : firstMatch(i);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private void firstMatch() {
        TreeItem<Outline.Node> i = rows.getSelectionModel().getSelectedItem();
        if (i != null) {
            go(i.getValue().sym());
            editor.focus();
        }
    }

    // ------------------------------------------------------------------ going there

    private static Place place(Sym s) {
        return new Place.Declaration(Target.of(s));
    }

    private void go(Sym s) {
        ClassEditor e = editor;
        workbench.editors().jump(() -> e.show(place(s)));
    }

    private List<MenuItem> menu(Sym s) {
        List<MenuItem> m = new ArrayList<>();
        m.add(Menus.item(null, "Go To", "Enter", () -> {
            go(s);
            editor.focus();
        }));
        m.add(Menus.item("split", "Open Beside", "Ctrl+Enter", () -> workbench.editors().open(editor.input(), place(s), How.BESIDE)));
        m.add(Menus.line());
        m.addAll(workbench.menus().items("usages", "callHierarchy", "callTrace", "typeHierarchy"));
        m.add(Menus.line());
        m.add(Menus.item("copy", "Copy Name", "Ctrl+C", () -> copy(s.name())));
        m.add(Menus.item(null, "Copy Qualified Name", null, () -> copy(Symbols.qualified(s))));
        return m;
    }

    private void copy(String text) {
        Rows.copy(text);
        workbench.services().messages().hint("Copied: " + text);
    }
}

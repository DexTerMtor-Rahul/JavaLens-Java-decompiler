package com.javalens.fx.features.traces;

import com.javalens.core.StackTraces.Frame;
import com.javalens.core.TaskScheduler.Priority;
import com.javalens.core.WorkspaceListener;
import com.javalens.core.nav.Target;
import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.Menus;
import com.javalens.fx.components.RowActions;
import com.javalens.fx.components.RowContent;
import com.javalens.fx.components.Rows;
import com.javalens.fx.components.StateView;
import com.javalens.fx.components.Texts;
import com.javalens.fx.components.Tone;
import com.javalens.fx.workbench.EditorArea.How;
import com.javalens.fx.workbench.ViewContent;
import com.javalens.fx.workbench.Workbench;
import com.javalens.index.Sym;
import com.javalens.index.SymbolKind;
import com.javalens.index.WorkspaceIndex;
import com.javalens.ui.common.editor.Place;
import com.javalens.ui.common.icons.Glyph;
import com.javalens.ui.common.platform.Messages;
import com.javalens.ui.common.trace.StackTrace;
import com.javalens.ui.common.trace.StackTrace.Part;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** The pasted traces, the newest on top. A call opens its line; calls into classes that aren't open are folded away. */
final class TracesView implements ViewContent {
    static final String ID = "tw.traces";
    private static final int MOST = 50;
    /** Shorter runs of calls that lead nowhere stay in place: they tell how one got here. */
    private static final int LONG_RUN = 4;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private record Pasted(StackTrace trace, LocalTime at) {
    }

    /** One of a trace, a cause in it, a call, or calls that are folded away. */
    private record Row(Pasted pasted, Part part, Frame frame, String called, int hidden) {
    }

    private final Workbench workbench;
    private final TreeView<Row> rows;
    private final StateView state;
    private final SimpleStringProperty count = new SimpleStringProperty();
    private final List<Pasted> traces = new ArrayList<>();
    /** The classes of the traces that are in the open archives, by their internal name. */
    private Map<String, Sym> known = Map.of();
    private int asked;

    TracesView(Workbench w) {
        workbench = w;
        rows = Rows.tree("Stack traces", this::row, new RowActions<Row>()
                .onClick(r -> open(r, How.PREVIEW))
                .onOpen(r -> open(r, How.KEEP))
                .onOpenBeside(r -> open(r, How.BESIDE))
                .menu(r -> menu(r.get(0)))
                .copy(TracesView::text)
                .onDelete(r -> remove(r.stream().map(Row::pasted).distinct().toList()))
                .onEscape(w.editors()::focus));
        state = new StateView(rows);
        state.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.isShortcutDown() && e.getCode() == KeyCode.V) {
                w.services().commands().run("pasteTrace");
                e.consume();
            }
        });
        w.services().lens().workspace().addListener(new WorkspaceListener() {
            @Override
            public void archivesChanged() {
                w.services().ui().execute(() -> find(false));
            }

            @Override
            public void indexChanged(WorkspaceIndex index, boolean complete) {
                if (complete) {
                    w.services().ui().execute(() -> find(false));
                }
            }
        });
        showState();
    }

    // ------------------------------------------------------------------ the panel

    @Override
    public Node node() {
        return state;
    }

    @Override
    public List<Node> actions() {
        return List.of(Buttons.icon("paste", "Paste Stack Trace", workbench.menus().key("pasteTrace"), () -> workbench.services().commands().run("pasteTrace")));
    }

    @Override
    public List<MenuItem> more() {
        return List.of(removeAll());
    }

    @Override
    public ObservableValue<String> count() {
        return count;
    }

    @Override
    public void focus() {
        state.requestFocus();
        if (!traces.isEmpty() && rows.getSelectionModel().isEmpty()) {
            rows.getSelectionModel().select(0);
        }
    }

    private void showState() {
        count.set(traces.isEmpty() ? null : Texts.count(traces.size()));
        if (traces.isEmpty()) {
            state.showEmpty("paste", "Copy a stack trace and paste it here. Its calls lead to the code.", "Paste Stack Trace",
                    () -> workbench.services().commands().run("pasteTrace"));
        } else {
            state.showContent();
        }
    }

    // ------------------------------------------------------------------ the traces

    void add(List<StackTrace> found) {
        LocalTime now = LocalTime.now();
        List<Pasted> fresh = found.stream().map(t -> new Pasted(t, now)).toList();
        if (fresh.isEmpty()) {
            return;
        }
        traces.removeIf(p -> found.stream().anyMatch(t -> t.text().equals(p.trace().text()))); // pasted again: it moves to the top
        traces.addAll(0, fresh);
        while (traces.size() > MOST) {
            traces.remove(traces.size() - 1);
        }
        find(true);
    }

    /** Looks up which calls lead somewhere, then shows them. */
    private void find(boolean select) {
        if (traces.isEmpty()) {
            return;
        }
        int me = ++asked;
        WorkspaceIndex index = workbench.services().lens().workspace().index();
        List<String> types = traces.stream().flatMap(p -> p.trace().parts().stream()).flatMap(p -> p.frames().stream()).map(Frame::outerInternalName).distinct().toList();
        workbench.services().later(Priority.NAVIGATE, () -> {
            Map<String, Sym> all = new HashMap<>();
            types.forEach(t -> index.findType(t).ifPresent(s -> all.put(t, s)));
            return all;
        }, all -> {
            if (me == asked) {
                boolean same = !select && known.keySet().equals(all.keySet());
                known = all;
                if (!same) {
                    fill(select);
                }
            }
        }, error -> workbench.services().messages().error("The classes of the stack trace can't be looked up: " + Messages.reason(error), error));
    }

    private void fill(boolean select) {
        List<TreeItem<Row>> all = new ArrayList<>();
        for (Pasted p : traces) {
            List<Part> parts = p.trace().parts();
            TreeItem<Row> top = new TreeItem<>(new Row(p, null, null, null, 0));
            top.getChildren().addAll(calls(p, parts.get(0)));
            for (Part cause : parts.subList(1, parts.size())) {
                TreeItem<Row> c = new TreeItem<>(new Row(p, cause, null, null, 0));
                c.getChildren().addAll(calls(p, cause));
                c.setExpanded(true);
                top.getChildren().add(c);
            }
            all.add(top);
        }
        if (select) {
            all.get(0).setExpanded(true);
        } else {
            for (int i = 0; i < Math.min(all.size(), rows.getRoot().getChildren().size()); i++) {
                all.get(i).setExpanded(rows.getRoot().getChildren().get(i).isExpanded());
            }
        }
        rows.getRoot().getChildren().setAll(all);
        showState();
        if (select) {
            // The first call into the user's own code is where most people start to look.
            TreeItem<Row> first = leaves(all.get(0)).filter(i -> isOpen(i.getValue()) && !known.get(i.getValue().frame().outerInternalName()).archive().library())
                    .findFirst().or(() -> leaves(all.get(0)).filter(i -> isOpen(i.getValue())).findFirst()).orElse(all.get(0));
            Rows.reveal(rows, first);
            focus();
        }
    }

    private static Stream<TreeItem<Row>> leaves(TreeItem<Row> i) {
        return i.isLeaf() ? Stream.of(i) : i.getChildren().stream().flatMap(TracesView::leaves);
    }

    private boolean isOpen(Row r) {
        return r.frame() != null && known.containsKey(r.frame().outerInternalName());
    }

    private List<TreeItem<Row>> calls(Pasted p, Part part) {
        List<TreeItem<Row>> all = new ArrayList<>();
        List<TreeItem<Row>> run = new ArrayList<>();
        String called = null;
        for (Frame f : part.frames()) {
            Row r = new Row(p, part, f, called, 0);
            called = f.method().equals("<init>") ? f.className().replaceFirst(".*[.$]", "") : f.method().startsWith("<") || f.method().contains("$") ? null : f.method();
            if (isOpen(r)) {
                all.addAll(fold(p, part, run));
                run.clear();
                all.add(new TreeItem<>(r));
            } else {
                run.add(new TreeItem<>(r));
            }
        }
        all.addAll(fold(p, part, run));
        return all;
    }

    private static List<TreeItem<Row>> fold(Pasted p, Part part, List<TreeItem<Row>> run) {
        if (run.size() < LONG_RUN) {
            return List.copyOf(run);
        }
        TreeItem<Row> folded = new TreeItem<>(new Row(p, part, null, null, run.size()));
        folded.getChildren().addAll(run);
        return List.of(folded);
    }

    private void remove(List<Pasted> some) {
        List<Pasted> before = List.copyOf(traces);
        traces.removeAll(some);
        fill(false);
        rows.getSelectionModel().select(0);
        workbench.services().messages().toast(Messages.Level.INFO, Texts.count(some.size(), "stack trace", "stack traces") + " removed", new Messages.Action("Undo", () -> {
            traces.clear();
            traces.addAll(before);
            find(false);
            fill(false);
        }));
    }

    // ------------------------------------------------------------------ the rows

    private RowContent row(Row r) {
        if (r.hidden() > 0) {
            return RowContent.note(Texts.count(r.hidden(), "call", "calls") + " in classes that aren't open");
        }
        if (r.frame() == null) {
            Part p = r.part() == null ? r.pasted().trace().parts().get(0) : r.part();
            String more = p.more() == 0 ? "" : " · " + p.more() + " more as above";
            return RowContent.of(Tone.DANGER.glyph(), p.shortHeading()).tip(p.heading())
                    .detail(r.part() == null ? TIME.format(r.pasted().at()) + " · " + Texts.count(r.pasted().trace().calls(), "call", "calls") : more.isEmpty() ? null : more.substring(3));
        }
        Frame f = r.frame();
        int dot = f.className().lastIndexOf('.');
        String name = f.className().substring(dot + 1).replace('$', '.') + "." + f.method();
        String where = f.line() > 0 ? "line " + f.line() : f.fileName().isEmpty() ? "no line" : f.fileName();
        if (!isOpen(r)) {
            return RowContent.note(name).detail(where).tip(f.className() + "." + f.method() + "\nThis class is not in the open archives");
        }
        Sym s = known.get(f.outerInternalName());
        return RowContent.of(Glyph.of(SymbolKind.METHOD), name).detail(where + (dot < 0 ? "" : " · " + f.className().substring(0, dot)))
                .tip(f.className() + "." + f.method() + "\n" + s.archive().name());
    }

    private static String text(Row r) {
        Frame f = r.frame();
        return f == null ? r.part() == null ? r.pasted().trace().text() : r.part().heading()
                : "at " + f.className() + "." + f.method() + "(" + f.fileName() + (f.line() > 0 ? ":" + f.line() : "") + ")";
    }

    private boolean open(Row r, How how) {
        Frame f = r.frame();
        if (f == null) {
            return false; // Enter folds it
        }
        if (!isOpen(r)) {
            if (how != How.PREVIEW) {
                workbench.services().messages().hint(f.className() + " is not in the open archives");
            }
            return true;
        }
        Place at = f.line() > 0 ? new Place.Original(f.line(), r.called())
                : new Place.Declaration(new Target(f.internalName(), f.method(), null, SymbolKind.METHOD, null));
        workbench.navigator().openClass(f.outerInternalName(), at, how);
        return true;
    }

    private MenuItem removeAll() {
        return Menus.unavailable(Menus.item("trash", "Remove All", null, () -> remove(List.copyOf(traces))), traces.isEmpty() ? "There are no stack traces" : null);
    }

    private List<MenuItem> menu(Row r) {
        List<MenuItem> m = new ArrayList<>();
        if (r.frame() != null) {
            String missing = isOpen(r) ? null : "Its class is not in the open archives";
            m.add(Menus.unavailable(Menus.item(null, "Go To", "Enter", () -> open(r, How.KEEP)), missing));
            m.add(Menus.unavailable(Menus.item("split", "Open Beside", "Ctrl+Enter", () -> open(r, How.BESIDE)), missing));
            m.add(Menus.line());
        }
        m.add(Menus.item("copy", "Copy", "Ctrl+C", () -> Rows.copy(text(r))));
        if (r.frame() != null || r.part() != null) {
            m.add(Menus.item(null, "Copy Stack Trace", null, () -> Rows.copy(r.pasted().trace().text())));
        }
        m.add(Menus.line());
        m.add(Menus.item(null, "Remove Stack Trace", "Delete", () -> remove(List.of(r.pasted()))));
        m.add(removeAll());
        return m;
    }
}

package com.javalens.fx.features.editor;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.Entry;
import com.javalens.api.vfs.EntryKind;
import com.javalens.core.TaskScheduler.Priority;
import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.ChoiceBar;
import com.javalens.fx.components.Chooser;
import com.javalens.fx.components.Crumbs;
import com.javalens.fx.components.InfoBar;
import com.javalens.fx.components.Menus;
import com.javalens.fx.components.RowContent;
import com.javalens.fx.components.StateView;
import com.javalens.fx.workbench.Editor;
import com.javalens.fx.workbench.EditorArea.How;
import com.javalens.fx.workbench.Subject;
import com.javalens.ui.common.editor.EntryKey;
import com.javalens.ui.common.editor.Place;
import com.javalens.ui.common.icons.Glyph;
import com.javalens.ui.common.project.ProjectNode;
import com.javalens.ui.common.project.ProjectTree;
import javafx.scene.Node;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/**
 * The tab of a file: its path, the choice between the views of it, a bar with what there is to
 * know, and the view in front. Nothing is read before the tab is in front for the first time, so a
 * restored session with twenty tabs starts as fast as one with a single tab.
 */
abstract class FileEditor implements Editor {
    private static final int NARROW = 720;
    private static final int NARROWER = 480;

    final Kit kit;
    final Entry entry;
    private final Map<View, Pane> panes = new EnumMap<>(View.class);
    private final Crumbs crumbs = new Crumbs();
    private final ChoiceBar<View> choice = ChoiceBar.segments("View of the file");
    private final StackPane middle = new StackPane();
    private final StateView state = new StateView(middle);
    /** Stands for {@link #choice} when there is little room. */
    private final MenuButton fewer = Buttons.dropDown("", null, "View of the file", List.of(Menus.line()));
    private final HBox header = new HBox(crumbs, choice, fewer);
    private MenuButton tool;
    private final VBox top = new VBox(header);
    private BorderPane root;
    private List<View> views = List.of();
    private View front;
    /** Where to go once it is known what the file can be shown as. */
    private Place pending;
    private List<String> path = List.of();
    private boolean closed;

    FileEditor(Kit kit, Entry entry) {
        this.kit = kit;
        this.entry = entry;
    }

    // ------------------------------------------------------------------ building

    /** Begins to read the file. */
    abstract void start();

    abstract Pane make(View v);

    @Override
    public final Node node() {
        if (root == null) {
            header.getStyleClass().add("jl-editor-header");
            HBox.setHgrow(crumbs, javafx.scene.layout.Priority.ALWAYS);
            choice.setMinWidth(HBox.USE_PREF_SIZE);
            choice.valueProperty().addListener((o, was, now) -> switchTo(now));
            fewer.setMinWidth(MenuButton.USE_PREF_SIZE);
            fewer.setOnShowing(e -> fewer.getItems().setAll(viewChoices()));
            header.widthProperty().addListener(o -> fit());
            fit();
            root = new BorderPane(state, top, null, null, null);
            root.setMinSize(0, 0);
            top.setMinWidth(0);
            header.setMinWidth(0);
            showPath();
            start();
        }
        return root;
    }

    /** A drop-down in the header, before the choice of views. When it gets narrow, only its icon stays. */
    final void addTool(MenuButton b) {
        tool = b;
        header.getChildren().add(1, b);
    }

    /** The path needs most of the room; what is beside it gets smaller in a narrow window. */
    private void fit() {
        double w = header.getWidth() == 0 ? Double.MAX_VALUE : header.getWidth();
        if (tool != null) {
            tool.setContentDisplay(w < NARROW ? ContentDisplay.GRAPHIC_ONLY : ContentDisplay.LEFT);
        }
        boolean several = views.size() > 1;
        show(choice, several && w >= NARROWER);
        show(fewer, several && w < NARROWER);
    }

    private static void show(Node n, boolean on) {
        n.setVisible(on);
        n.setManaged(on);
    }

    /** The bar under the header; null for none. */
    final void setBar(InfoBar bar) {
        top.getChildren().setAll(header);
        if (bar != null) {
            top.getChildren().add(bar);
        }
    }

    final void showLoading(String text) {
        state.showLoading(text, null);
    }

    final void showError(String text, Runnable retry) {
        state.showError(text, retry);
    }

    /** It is known now what the file can be shown as. The first one is what opens. */
    final void setViews(View... all) {
        views = List.of(all);
        views.forEach(v -> choice.add(v, v.label, null, kit.menus().key(v.command)));
        fit();
        Place p = pending;
        pending = null;
        front(views.get(0));
        if (p != null) {
            show(p);
        }
        state.showContent();
    }

    // ------------------------------------------------------------------ views

    final boolean has(View v) {
        return views.contains(v);
    }

    /** The view in front, or null while it isn't known what the file is. */
    final View view() {
        return front;
    }

    /** The view that shows what the file means, rather than its bytes. */
    final View main() {
        return views.get(0);
    }

    /** The view in front, or null. */
    final Pane pane() {
        return front == null ? null : panes.get(front);
    }

    final Pane pane(View v) {
        Pane p = panes.get(v);
        if (p == null) {
            p = make(v);
            panes.put(v, p);
        }
        return p;
    }

    /** All views that were looked at so far. */
    final List<Pane> panes() {
        return List.copyOf(panes.values());
    }

    private void front(View v) {
        if (v == front) {
            return;
        }
        boolean focused = StateView.hasKeyboard(middle);
        front = v;
        Pane p = pane(v);
        middle.getChildren().setAll(p);
        choice.setValue(v);
        fewer.setText(v.label);
        if (focused) {
            p.focus();
        }
        changed();
    }

    /** Shows the file in another way, at the same line of the source. */
    final void switchTo(View v) {
        if (v == null || front == null || v == front || !has(v)) {
            return;
        }
        Place same = pane().elsewhere();
        kit.editors().jump(() -> {
            front(v);
            Pane p = pane();
            // Left there and unmoved since in the other view, it stays exactly where it was.
            if (same != null && !(p.isReady() && same.equals(p.elsewhere()))) {
                p.go(same);
            }
        });
    }

    /** Something about the file or the view has changed. */
    final void changed() {
        showPath();
        kit.editors().contentChanged(this);
    }

    @Override
    public final void show(Place p) {
        if (front == null) {
            pending = p;
        } else if (p instanceof Place.Left l) {
            View v = View.named(l.view());
            if (v != null && has(v)) {
                front(v);
                pane().go(p);
            }
        } else {
            front(main());
            pane().go(p);
        }
    }

    @Override
    public final Subject subject() {
        return pane() == null ? Subject.NONE : pane().subject();
    }

    @Override
    public final Place place() {
        return pending != null ? pending : front == null ? Place.START : pane().place();
    }

    @Override
    public final void focus() {
        if (front == null) {
            state.requestFocus();
        } else {
            pane().focus();
        }
    }

    @Override
    public void closed() {
        closed = true;
        panes.values().forEach(Pane::closed);
    }

    /** Works in the background and goes on with the result, unless the tab was closed meanwhile. */
    final <T> void later(Priority p, Callable<T> work, Consumer<T> then, Consumer<Throwable> failed) {
        kit.later(p, work, r -> {
            if (!closed) {
                then.accept(r);
            }
        }, error -> {
            if (!closed) {
                failed.accept(error);
            }
        });
    }

    final boolean isClosed() {
        return closed;
    }

    // ------------------------------------------------------------------ what it is

    @Override
    public final Object input() {
        return entry;
    }

    final String key() {
        return EntryKey.of(entry);
    }

    @Override
    public Glyph glyph() {
        return new ProjectTree(kit.lens).glyph(new ProjectNode.FileNode(entry, null)); // as in the tree
    }

    @Override
    public String name() {
        return isClass() ? entry.name().substring(0, entry.name().length() - ".class".length()) : entry.name();
    }

    @Override
    public boolean isClass() {
        return entry.kind() == EntryKind.CLASS;
    }

    /** The package of a class, the folder of another file. */
    @Override
    public String where() {
        return EntryKey.folder(entry);
    }

    @Override
    public String origin() {
        return entry.archive().name();
    }

    @Override
    public String outside() {
        Archive around = entry.archive().parent();
        return around == null ? entry.archive().location() : around.name();
    }

    @Override
    public String tip() {
        return key();
    }

    // ------------------------------------------------------------------ the path in the header

    /** What the caret is in, from the outside to the inside, after the file. */
    List<Crumbs.Crumb> inside() {
        return List.of();
    }

    /** What a click on the name of the file does. */
    void nameClicked() {
        kit.services.commands().run("selectInProject");
    }

    /** Called when the caret has moved, too. */
    final void showPath() {
        Archive a = entry.archive();
        List<Crumbs.Crumb> all = new ArrayList<>();
        all.add(new Crumbs.Crumb(a.name(), Glyph.of(a.format()), () -> kit.services.commands().run("selectInProject")));
        if (!where().isEmpty()) {
            all.add(new Crumbs.Crumb(where(), null, this::chooseNeighbour));
        }
        all.add(new Crumbs.Crumb(name(), glyph(), this::nameClicked));
        all.addAll(inside());
        List<String> now = all.stream().map(Crumbs.Crumb::text).toList();
        if (!now.equals(path)) {
            path = now;
            crumbs.show(all);
        }
    }

    /** Lists the files beside this one. */
    private void chooseNeighbour() {
        if (entry.parent() == null) {
            return;
        }
        List<Entry> files = entry.parent().children().stream().filter(e -> !e.isDirectory() && !(e.kind() == EntryKind.CLASS && e.name().indexOf('$') > 0)).toList();
        new Chooser<Entry>("Files in " + where(), "Files in " + where(), text -> files.stream()
                .filter(e -> e.name().toLowerCase(Locale.ROOT).contains(text.strip().toLowerCase(Locale.ROOT))).toList(),
                e -> RowContent.of(Glyph.of(e), e.name()), "No file here has this name",
                e -> kit.editors().open(e), e -> kit.editors().open(e, null, How.BESIDE)).startAt(entry).show(kit.workbench.stage());
    }

    // ------------------------------------------------------------------ menus

    private List<MenuItem> viewChoices() {
        return views.stream().map(v -> (MenuItem) Menus.choice(v.label, v == front, kit.menus().key(v.command), () -> kit.services.commands().run(v.command))).toList();
    }

    /** The last section of the menu over the content: how it is shown. */
    final List<MenuItem> viewItems() {
        List<MenuItem> m = new ArrayList<>();
        m.add(Menus.line());
        if (views.size() > 1) {
            m.addAll(viewChoices());
        }
        if (has(View.BYTECODE)) {
            m.addAll(kit.menus().items("compare"));
        }
        if (pane() instanceof TextPane) {
            m.addAll(kit.menus().items("lineNumbers", "foldAll", "unfoldAll"));
        }
        m.addAll(kit.menus().items("splitRight"));
        return m;
    }
}

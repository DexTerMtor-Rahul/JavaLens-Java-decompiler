package com.javalens.fx.features.project;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.ArchiveFormat;
import com.javalens.api.vfs.Entry;
import com.javalens.api.vfs.EntryKind;
import com.javalens.core.Settings;
import com.javalens.core.TaskScheduler;
import com.javalens.core.WorkspaceListener;
import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.Explorer;
import com.javalens.fx.components.Menus;
import com.javalens.fx.components.RowActions;
import com.javalens.fx.components.RowContent;
import com.javalens.fx.components.Rows;
import com.javalens.fx.components.SearchField;
import com.javalens.fx.components.StateView;
import com.javalens.fx.components.Texts;
import com.javalens.fx.workbench.CommandMenus;
import com.javalens.fx.workbench.Editor;
import com.javalens.fx.workbench.EditorArea;
import com.javalens.fx.workbench.Subject;
import com.javalens.fx.workbench.ViewContent;
import com.javalens.fx.workbench.Workbench;
import com.javalens.index.Signatures;
import com.javalens.index.WorkspaceIndex;
import com.javalens.ui.common.editor.Symbols;
import com.javalens.ui.common.platform.Messages;
import com.javalens.ui.common.platform.Services;
import com.javalens.ui.common.project.ProjectFilter;
import com.javalens.ui.common.project.ProjectNode;
import com.javalens.ui.common.project.ProjectNode.ArchiveNode;
import com.javalens.ui.common.project.ProjectNode.FileNode;
import com.javalens.ui.common.project.ProjectNode.FolderNode;
import com.javalens.ui.common.project.ProjectNode.GroupNode;
import com.javalens.ui.common.project.ProjectNode.JdkNode;
import com.javalens.ui.common.project.ProjectNode.NoteNode;
import com.javalens.ui.common.project.ProjectNode.PackageNode;
import com.javalens.ui.common.project.ProjectTree;
import com.javalens.ui.common.search.SearchScope;
import javafx.animation.PauseTransition;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.value.ObservableValue;
import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The Project panel: archives, folders, packages and files as a tree, and a box that narrows it. */
final class ProjectView implements ViewContent {
    /** Typing goes on for longer than this only when the user has paused to look. */
    private static final int FILTER_DELAY_MS = 150;
    /** More rows than this are not unfolded at once; the user can still unfold them. */
    private static final int UNFOLD = 2_000;

    private final Workbench workbench;
    private final Services services;
    private final Settings settings;
    private final ProjectTree tree;
    private final TreeView<ProjectNode> rows;
    /** The whole tree. The view shows another one while there is a filter. */
    private final TreeItem<ProjectNode> all = new TreeItem<>();
    private final SearchField field = SearchField.filter("Filter the project tree", "Filter files and packages");
    private final StateView state;
    private final BorderPane node = new BorderPane();
    private final SimpleStringProperty count = new SimpleStringProperty();
    private final PauseTransition typed = new PauseTransition(Duration.millis(FILTER_DELAY_MS));
    private ProjectFilter filter;
    /** Goes up with every search, so a slow one knows that its result is no longer wanted. */
    private volatile int wanted;

    ProjectView(Workbench w) {
        workbench = w;
        services = w.services();
        settings = services.lens().settings();
        tree = new ProjectTree(services.lens());
        rows = Rows.tree("Project", this::row, new RowActions<ProjectNode>()
                .onOpen(n -> open(n, EditorArea.How.KEEP))
                .onOpenBeside(n -> open(n, EditorArea.How.BESIDE))
                .onClick(n -> open(n, EditorArea.How.PREVIEW))
                .menu(n -> menu(n.get(0)))
                .copy(n -> ProjectTree.path(n) == null ? tree.name(n) : ProjectTree.path(n))
                .onEscape(this::leave)
                .onType(this::startFilter));
        rows.setRoot(all);
        state = new StateView(rows);
        StackPane box = new StackPane(field);
        box.getStyleClass().add("jl-filter-box");
        node.setTop(box);
        node.setCenter(state);
        node.setMinSize(0, 0);

        typed.setOnFinished(e -> applyFilter());
        field.textProperty().addListener((o, was, now) -> {
            if (now.isBlank()) {
                applyFilter(); // back to the whole tree at once
            } else {
                typed.playFromStart();
            }
        });
        field.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.DOWN) {
                focusRows();
                e.consume();
            } else if (e.getCode() == KeyCode.ENTER) {
                if (filter == null || selected() == null || !open(selected(), EditorArea.How.KEEP)) {
                    focusRows();
                }
                e.consume();
            } else if (e.getCode() == KeyCode.ESCAPE && !e.isConsumed() && field.getText().isEmpty()) {
                leave(); // the Esc before this one emptied the box
                e.consume();
            }
        });
        services.lens().workspace().addListener(new WorkspaceListener() {
            @Override
            public void archivesChanged() {
                services.ui().execute(ProjectView.this::reload);
            }

            @Override
            public void indexChanged(WorkspaceIndex index, boolean complete) {
                services.ui().execute(rows::refresh); // kinds of classes and "indexed" are known now
            }
        });
        services.preferences().follow(s -> s.showJdkRuntime, on -> reload());
        w.editors().onChange(() -> selectOpenedFile(false));
        reload();
        selectOpenedFile(false);
    }

    // ------------------------------------------------------------------ the panel

    @Override
    public Node node() {
        return node;
    }

    @Override
    public List<Node> actions() {
        return List.of(Buttons.icon("collapse", "Collapse All", this::collapseAll));
    }

    @Override
    public List<MenuItem> more() {
        return List.of(
                Menus.choice("Show Folders", !tree.packages(), () -> setPackages(false)),
                Menus.choice("Show Packages", tree.packages(), () -> setPackages(true)),
                Menus.line(),
                Menus.check("Always Select Opened File", settings.selectOpenedFile, on -> {
                    services.preferences().change(s -> s.selectOpenedFile = on);
                    selectOpenedFile(false);
                }),
                Menus.check("Show JDK Runtime", settings.showJdkRuntime, on -> services.preferences().change(s -> s.showJdkRuntime = on)));
    }

    @Override
    public ObservableValue<String> count() {
        return count;
    }

    @Override
    public Subject subject() {
        ProjectNode n = selected();
        if (n instanceof FileNode f) {
            Entry e = f.entry();
            String internal = e.kind() == EntryKind.CLASS ? e.archive().internalNameOf(e) : null;
            if (internal != null) {
                WorkspaceIndex index = services.lens().workspace().index();
                String name = Signatures.simpleTypeName(internal);
                return new Subject(() -> Symbols.type(index, internal, e.archive()), name, name, null, null);
            }
            // An archive in an archive need not be opened to be searched.
            return e.kind() == EntryKind.ARCHIVE ? Subject.in(new SearchScope(e.archive(), List.of(e.path()), e.name())) : Subject.text(e.name());
        }
        SearchScope scope = n instanceof ArchiveNode a ? SearchScope.of(a.archive())
                : n instanceof GroupNode g ? SearchScope.of(g.archive(), List.of(g.dir()), g.label())
                : n instanceof FolderNode d ? SearchScope.of(d.archive(), d.dir())
                : n instanceof PackageNode p ? SearchScope.of(p.archive(), p.dirs(), p.name()) : null;
        return scope == null ? Subject.NONE : Subject.in(scope);
    }

    /** Why nothing in here can be searched, or null. */
    private static String cannotSearch(ProjectNode n) {
        Archive a = n instanceof FileNode f ? f.entry().archive() : n instanceof FolderNode d ? d.archive()
                : n instanceof GroupNode g ? g.archive() : n instanceof PackageNode p ? p.archive() : null;
        return n instanceof JdkNode || a != null && a.format() == ArchiveFormat.JRT ? "The Java runtime is not indexed, so it can't be searched" : null;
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
        if (filter != null) {
            field.clear();
        } else {
            workbench.editors().focus();
        }
    }

    private RowContent row(ProjectNode n) {
        if (n instanceof NoteNode note) {
            return RowContent.note(note.text());
        }
        String name = tree.name(n);
        String detail = tree.detail(n);
        RowContent c = RowContent.of(tree.glyph(n), name).detail(detail.isEmpty() ? null : detail);
        int at = filter == null ? -1 : filter.positionIn(name);
        return at < 0 ? c : c.marked(List.of(new RowContent.Range(at, at + filter.text().length())));
    }

    private boolean open(ProjectNode n, EditorArea.How how) {
        return n instanceof FileNode f && f.entry().kind() != EntryKind.ARCHIVE && workbench.editors().open(f.entry(), null, how);
    }

    // ------------------------------------------------------------------ reading the tree

    /** Archives were opened or closed. What was unfolded stays unfolded. */
    private void reload() {
        Map<ProjectNode, TreeItem<ProjectNode>> before = new HashMap<>();
        all.getChildren().forEach(i -> before.put(i.getValue(), i));
        List<TreeItem<ProjectNode>> now = new ArrayList<>();
        for (ProjectNode n : tree.roots()) {
            TreeItem<ProjectNode> item = before.get(n);
            if (item == null) {
                item = new ProjectItem(n, tree, this::readLater);
                // A single archive has nothing to choose from, so it is unfolded.
                item.setExpanded(n instanceof ArchiveNode && services.lens().workspace().roots().size() == 1);
            }
            now.add(item);
        }
        if (!now.equals(all.getChildren())) {
            all.getChildren().setAll(now);
        }
        if (now.isEmpty()) {
            field.clear();
        } else if (filter != null) {
            applyFilter();
        }
        showState();
    }

    private void readLater(ProjectItem item) {
        ProjectNode n = item.getValue();
        services.later(TaskScheduler.Priority.NAVIGATE, () -> tree.children(n), item::fill, error -> item.fail(Messages.reason(error)));
    }

    private void setPackages(boolean on) {
        if (on != tree.packages()) {
            ProjectNode at = selected();
            tree.setPackages(on);
            all.getChildren().clear();
            reload();
            if (at instanceof FileNode f) {
                reveal(f.entry());
            } else {
                selectOpenedFile(false);
            }
        }
    }

    private void collapseAll() {
        collapse(rows.getRoot());
        rows.getRoot().setExpanded(true);
        rows.getSelectionModel().select(0);
        rows.scrollTo(0);
    }

    /** Only what is unfolded has been read; asking for more would read whole archives. */
    private static void collapse(TreeItem<ProjectNode> item) {
        if (item.isExpanded()) {
            item.getChildren().forEach(ProjectView::collapse);
            item.setExpanded(false);
        }
    }

    private ProjectNode selected() {
        TreeItem<ProjectNode> i = rows.getSelectionModel().getSelectedItem();
        return i == null ? null : i.getValue();
    }

    private void showState() {
        if (!all.getChildren().isEmpty() && (filter == null || filter.matches() > 0)) {
            state.showContent();
        } else if (filter != null) {
            state.showEmpty("filter", "No file, folder or package contains “" + field.getText().strip() + "”.", "Clear the filter", field::clear);
        } else {
            state.showEmpty("project", "No archive is open. You can also drop one here.", "Open…", () -> services.commands().run("open"));
        }
    }

    // ------------------------------------------------------------------ the filter

    private void startFilter(String firstLetter) {
        field.requestFocus();
        field.appendText(firstLetter);
        field.end();
    }

    private void applyFilter() {
        typed.stop();
        int me = ++wanted;
        String text = field.getText().strip();
        if (text.isEmpty() || all.getChildren().isEmpty()) {
            if (filter != null) {
                ProjectNode at = selected();
                filter = null;
                count.set(null);
                rows.setRoot(all);
                if (at instanceof FileNode f) {
                    reveal(f.entry()); // what was found stays in view
                }
            }
            showState();
            return;
        }
        boolean packages = tree.packages();
        services.later(TaskScheduler.Priority.SEARCH, () -> {
            ProjectFilter f = ProjectFilter.find(services.lens(), text, packages, () -> wanted != me);
            return f == null ? null : new Found(f, narrowed(f, me));
        }, found -> {
            if (wanted != me || found == null) {
                return;
            }
            filter = found.filter;
            count.set(filter.isCut() ? "more than " + Texts.count(filter.matches()) : Texts.count(filter.matches(), "match", "matches"));
            rows.setRoot(found.root);
            rows.scrollTo(0);
            showState();
            TreeItem<ProjectNode> first = firstMatch(found.root);
            if (first != null) {
                Rows.reveal(rows, first);
            }
        }, error -> {
            if (wanted == me) {
                state.showError("The filter failed: " + Messages.reason(error), this::applyFilter);
            }
        });
    }

    private record Found(ProjectFilter filter, TreeItem<ProjectNode> root) {
    }

    /** The first row whose name has the text in it: Enter opens it straight from the box. */
    private TreeItem<ProjectNode> firstMatch(TreeItem<ProjectNode> below) {
        for (TreeItem<ProjectNode> i : below.getChildren()) {
            if (filter.positionIn(tree.name(i.getValue())) >= 0) {
                return i;
            }
            TreeItem<ProjectNode> deeper = i.isExpanded() ? firstMatch(i) : null;
            if (deeper != null) {
                return deeper;
            }
        }
        return null;
    }

    /** The tree with only what the filter shows, unfolded down to the matches. Runs in the background. */
    private TreeItem<ProjectNode> narrowed(ProjectFilter f, int me) throws IOException {
        TreeItem<ProjectNode> root = new TreeItem<>();
        int[] unfolded = {0};
        for (ProjectNode n : tree.roots()) {
            if (f.shows(n)) {
                root.getChildren().add(narrowed(n, f, me, unfolded));
            }
        }
        root.setExpanded(true);
        return root;
    }

    private TreeItem<ProjectNode> narrowed(ProjectNode n, ProjectFilter f, int me, int[] unfolded) throws IOException {
        if (!f.leadsDown(n) || unfolded[0] > UNFOLD || wanted != me) {
            return new ProjectItem(n, tree, this::readLater); // it matches itself: everything in it
        }
        TreeItem<ProjectNode> item = new TreeItem<>(n);
        List<TreeItem<ProjectNode>> below = new ArrayList<>();
        for (ProjectNode c : tree.children(n)) {
            if (f.shows(c)) {
                unfolded[0]++;
                below.add(narrowed(c, f, me, unfolded));
            }
        }
        item.getChildren().setAll(below);
        item.setExpanded(true);
        return item;
    }

    // ------------------------------------------------------------------ finding a file in the tree

    /** @param asked the user wants it now, so a filter gives way */
    void selectOpenedFile(boolean asked) {
        Editor e = workbench.editors().current();
        Entry entry = e == null ? null : EditorArea.fileOf(e.input());
        if (entry == null || !asked && (!settings.selectOpenedFile || filter != null)) {
            return;
        }
        if (asked && filter != null) {
            field.clear();
        }
        reveal(entry);
    }

    private void reveal(Entry target) {
        reveal(all, target, ProjectTree.chain(target));
    }

    private void reveal(TreeItem<ProjectNode> below, Entry target, List<Archive> chain) {
        for (TreeItem<ProjectNode> i : below.getChildren()) {
            if (!(i.getValue() instanceof NoteNode) && tree.leadsTo(i.getValue(), target, chain)) {
                if (i.getValue() instanceof FileNode f && f.entry() == target) {
                    if (rows.getRoot() == all) {
                        Rows.reveal(rows, i);
                    }
                    return;
                }
                i.setExpanded(true);
                if (i instanceof ProjectItem p && !p.isReady()) {
                    p.addEventHandler(TreeItem.<ProjectNode>childrenModificationEvent(), new EventHandler<>() {
                        @Override
                        public void handle(TreeItem.TreeModificationEvent<ProjectNode> e) {
                            if (e.getTreeItem() == p && p.isReady()) {
                                p.removeEventHandler(TreeItem.<ProjectNode>childrenModificationEvent(), this);
                                // The tree counts its new rows only after this event.
                                services.ui().execute(() -> reveal(p, target, chain));
                            }
                        }
                    });
                } else {
                    reveal(i, target, chain);
                }
                return;
            }
        }
    }

    // ------------------------------------------------------------------ menus

    private List<MenuItem> menu(ProjectNode n) {
        if (n instanceof NoteNode) {
            return List.of();
        }
        CommandMenus menus = workbench.menus();
        List<MenuItem> m = new ArrayList<>();
        Entry file = n instanceof FileNode f ? f.entry() : null;
        boolean isClass = file != null && file.kind() == EntryKind.CLASS;
        if (file != null && file.kind() != EntryKind.ARCHIVE) {
            m.add(Menus.item("open", "Open", "Enter", () -> open(n, EditorArea.How.KEEP)));
            m.add(Menus.item("split", "Open Beside", "Ctrl+Enter", () -> open(n, EditorArea.How.BESIDE)));
            m.add(Menus.line());
        }
        if (isClass) {
            m.addAll(menus.items("usages", "typeHierarchy", "callTrace"));
        }
        m.add(cannotSearch(n) == null ? menus.item("findInFiles") : Menus.unavailable(menus.item("findInFiles"), cannotSearch(n)));
        if (isClass) {
            m.addAll(menus.items("searchPool"));
        }
        m.add(Menus.line());
        m.add(Menus.sub("copy", "Copy", copies(n)));
        if (n instanceof ArchiveNode a) {
            Path onDisk = Path.of(a.archive().location());
            m.add(Menus.item("external", "Show in Explorer", null, () -> Explorer.show(onDisk)));
        }
        if (!(n instanceof FileNode) || tree.isSlow(n)) {
            m.add(Menus.item("collapse", "Collapse All in Here", null, () -> collapse(rows.getSelectionModel().getSelectedItem())));
        }
        if (!isClass && !(n instanceof JdkNode) && (file == null || file.kind() == EntryKind.ARCHIVE)) {
            m.addAll(menus.items(null, "exportSources"));
        }
        if (n instanceof ArchiveNode a) {
            m.add(Menus.line());
            m.add(Menus.item("close", "Close " + a.archive().name(), null, () -> services.lens().workspace().close(a.archive())));
        }
        return m;
    }

    private List<MenuItem> copies(ProjectNode n) {
        List<MenuItem> m = new ArrayList<>();
        copy(m, "Name", tree.name(n));
        if (n instanceof FileNode f) {
            String internal = f.entry().archive().internalNameOf(f.entry());
            if (internal != null) {
                copy(m, "Qualified Name", Signatures.javaName(internal));
            }
        }
        String path = ProjectTree.path(n);
        if (path != null) {
            copy(m, n instanceof ArchiveNode ? "Location" : "Path", path);
        }
        if (n instanceof FileNode f) {
            copy(m, "Location", f.entry().archive().location() + "!/" + f.entry().path());
        }
        return m;
    }

    private void copy(List<MenuItem> to, String what, String text) {
        to.add(Menus.item(null, what, null, () -> {
            Rows.copy(text);
            services.messages().hint("Copied: " + text);
        }));
    }
}

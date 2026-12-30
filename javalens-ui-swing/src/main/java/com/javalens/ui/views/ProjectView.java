package com.javalens.ui.views;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.Entry;
import com.javalens.api.vfs.EntryKind;
import com.javalens.core.TaskScheduler;
import com.javalens.index.Signatures;
import com.javalens.index.Sym;
import com.javalens.index.WorkspaceIndex;
import com.javalens.ui.App;
import com.javalens.ui.Ui;
import com.javalens.ui.common.editor.Symbols;
import com.javalens.ui.common.project.ProjectNode;
import com.javalens.ui.common.project.ProjectNode.ArchiveNode;
import com.javalens.ui.common.project.ProjectNode.FileNode;
import com.javalens.ui.common.project.ProjectNode.FolderNode;
import com.javalens.ui.common.project.ProjectNode.GroupNode;
import com.javalens.ui.common.project.ProjectNode.NoteNode;
import com.javalens.ui.common.project.ProjectNode.PackageNode;
import com.javalens.ui.common.project.ProjectTree;
import com.javalens.ui.icons.Icons;
import com.javalens.ui.theme.Theme;

import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.event.TreeExpansionEvent;
import javax.swing.event.TreeWillExpandListener;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Font;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The Project tool window: open archives as a tree. "Folders" mode (the default) is JD-GUI's
 * layout: the real folder structure, single-child package chains compacted to
 * {@code com.ofss.pmts}, every class file shown with {@code .class} (inner classes included).
 * "Packages" mode shows class roots ({@code WEB-INF/classes}) as flattened packages and library
 * folders as "N JARs". Nested archives expand in place; children load lazily. What the tree
 * contains comes from {@link ProjectTree}, shared with the JavaFX UI.
 */
public final class ProjectView extends JPanel {
    /** Child of a node that was not read yet. */
    private static final Object LOADING = new Object() {
        @Override
        public String toString() {
            return "Loading…";
        }
    };

    private final App app;
    private final ProjectTree project;
    private final DefaultMutableTreeNode root = new DefaultMutableTreeNode();
    private final DefaultTreeModel model = new DefaultTreeModel(root);
    private final JTree tree = new JTree(model);
    /** Entry to select once an asynchronously loading nested archive is ready. */
    private Entry pendingSelect;
    /** Nodes whose children are being loaded in the background (avoids loading twice). */
    private final java.util.Set<DefaultMutableTreeNode> loading = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private Consumer<Archive> exportAction = a -> {
    };

    public ProjectView(App app) {
        super(new BorderLayout());
        this.app = app;
        this.project = new ProjectTree(app.lens());
        tree.setRootVisible(false);
        tree.setShowsRootHandles(true);
        tree.setRowHeight(Theme.ROW_HEIGHT);
        tree.setCellRenderer(new Renderer());
        tree.setToggleClickCount(0);
        tree.putClientProperty("JTree.lineStyle", "None");
        tree.setBorder(Ui.pad(4, 8, 4, 4));
        tree.addTreeWillExpandListener(new TreeWillExpandListener() {
            @Override
            public void treeWillExpand(TreeExpansionEvent e) {
                load((DefaultMutableTreeNode) e.getPath().getLastPathComponent());
            }

            @Override
            public void treeWillCollapse(TreeExpansionEvent e) {
            }
        });
        tree.putClientProperty(com.javalens.ui.util.ContextMenus.KEY, Boolean.TRUE);
        tree.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                TreePath p = tree.getPathForLocation(e.getX(), e.getY());
                if (p == null) {
                    return;
                }
                if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2) {
                    activate(p);
                }
            }

            @Override
            public void mousePressed(MouseEvent e) {
                popup(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                popup(e);
            }
        });
        tree.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "jl-open");
        tree.getActionMap().put("jl-open", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                TreePath p = tree.getSelectionPath();
                if (p != null) {
                    activate(p);
                }
            }
        });
        JScrollPane sp = new JScrollPane(tree);
        sp.setBorder(null);
        add(sp, BorderLayout.CENTER);
        Theme.onChange(() -> tree.setRowHeight(Theme.ROW_HEIGHT));
    }

    public JTree tree() {
        return tree;
    }

    public void setExportAction(Consumer<Archive> a) {
        this.exportAction = a;
    }

    private java.util.function.BiConsumer<Archive, Entry> folderExportAction = (a, e) -> {
    };

    /** Save Sources of one package or folder (JD-GUI saves sources per node). */
    public void setFolderExportAction(java.util.function.BiConsumer<Archive, Entry> a) {
        this.folderExportAction = a;
    }

    /** The "Packages ▾" header control. */
    public JComponent modeSwitch() {
        javax.swing.JButton b = Ui.dropdownButton(project.packages() ? "Packages" : "Folders", null);
        b.setFont(Theme.uiFont(Font.PLAIN, Theme.FONT_CAPTION));
        b.setToolTipText("Project view layout");
        b.addActionListener(e -> {
            JPopupMenu m = new JPopupMenu();
            for (String mode : List.of("Folders", "Packages")) {
                JMenuItem it = new javax.swing.JRadioButtonMenuItem(mode, mode.equals("Packages") == project.packages());
                it.addActionListener(a -> {
                    project.setPackages(mode.equals("Packages"));
                    b.setText(mode);
                    reload();
                });
                m.add(it);
            }
            m.addSeparator();
            javax.swing.JCheckBoxMenuItem follow = new javax.swing.JCheckBoxMenuItem("Always Select Opened File",
                    app.lens().settings().selectOpenedFile);
            follow.addActionListener(a -> {
                app.lens().settings().selectOpenedFile = follow.isSelected();
                app.lens().saveSettings();
            });
            m.add(follow);
            m.show(b, 0, b.getHeight());
        });
        return b;
    }

    /** Rebuilds the top level from the workspace roots. */
    public void reload() {
        Set<String> expanded = expandedKeys();
        root.removeAllChildren();
        project.roots().forEach(n -> root.add(treeNode(n)));
        model.reload();
        restoreExpanded(expanded);
        if (root.getChildCount() > 0 && expanded.isEmpty()) {
            tree.expandPath(new TreePath(((DefaultMutableTreeNode) root.getChildAt(0)).getPath()));
        }
    }

    /** Repaints labels (index state, kinds). */
    public void refresh() {
        tree.repaint();
    }

    private DefaultMutableTreeNode treeNode(ProjectNode n) {
        if (!project.hasChildren(n)) {
            return new DefaultMutableTreeNode(n, false);
        }
        DefaultMutableTreeNode t = new DefaultMutableTreeNode(n);
        t.add(new DefaultMutableTreeNode(LOADING));
        return t;
    }

    private boolean isLoaded(DefaultMutableTreeNode t) {
        return !(t.getChildCount() == 1 && ((DefaultMutableTreeNode) t.getChildAt(0)).getUserObject() == LOADING);
    }

    private void load(DefaultMutableTreeNode t) {
        if (isLoaded(t)) {
            return;
        }
        ProjectNode n = (ProjectNode) t.getUserObject();
        if (!project.isSlow(n)) {
            setChildren(t, read(n));
        } else if (loading.add(t)) {
            app.lens().scheduler().submit(TaskScheduler.Priority.NAVIGATE, () -> read(n))
                    .thenAccept(kids -> SwingUtilities.invokeLater(() -> {
                        loading.remove(t);
                        setChildren(t, kids);
                        if (pendingSelect != null) {
                            Entry again = pendingSelect;
                            pendingSelect = null;
                            select(again);
                        }
                    }));
        }
    }

    private List<ProjectNode> read(ProjectNode n) {
        try {
            return project.children(n);
        } catch (java.io.IOException | RuntimeException e) {
            return List.of(new NoteNode("Cannot open: " + e.getMessage()));
        }
    }

    private void setChildren(DefaultMutableTreeNode t, List<ProjectNode> kids) {
        t.removeAllChildren();
        kids.forEach(k -> t.add(treeNode(k)));
        model.nodeStructureChanged(t);
    }

    // ------------------------------------------------------------------ actions

    private void activate(TreePath p) {
        Object u = ((DefaultMutableTreeNode) p.getLastPathComponent()).getUserObject();
        if (u instanceof FileNode fn && fn.entry().kind() != EntryKind.ARCHIVE) {
            app.openEntry(fn.entry());
        } else if (tree.isExpanded(p)) {
            tree.collapsePath(p);
        } else {
            tree.expandPath(p);
        }
    }

    private void popup(MouseEvent e) {
        if (!e.isPopupTrigger()) {
            return;
        }
        TreePath p = tree.getPathForLocation(e.getX(), e.getY());
        if (p == null) {
            return;
        }
        tree.setSelectionPath(p);
        DefaultMutableTreeNode node = (DefaultMutableTreeNode) p.getLastPathComponent();
        Object u = node.getUserObject();
        JPopupMenu m = new JPopupMenu();
        WorkspaceIndex idx = app.lens().workspace().index();
        if (u instanceof FileNode fn) {
            Entry en = fn.entry();
            if (en.kind() != EntryKind.ARCHIVE) {
                m.add(item("Open", () -> app.openEntry(en)));
            }
            String internal = en.archive().internalNameOf(en);
            if (internal != null) {
                m.add(item("Find Usages", () -> findUsagesOfClass(en, internal)));
                m.add(item("Type Hierarchy", () -> app.showTypeHierarchy(internal)));
                m.add(item("Find in Files…", () -> app.findInFiles(Signatures.simpleTypeName(internal), rootOf(en.archive()))));
                m.add(item("Search Declarations and References…", () -> app.searchPool(Signatures.simpleTypeName(internal))));
                m.addSeparator();
                m.add(item("Copy Qualified Name", () -> copy(Signatures.javaName(internal))));
            }
            m.add(item("Copy Path", () -> copy(en.path())));
        } else if (u instanceof PackageNode pn) {
            m.add(item("Find in Files…", () -> app.findInFiles(null, rootOf(pn.archive()))));
            if (!pn.dirs().isEmpty()) {
                m.add(item("Save Sources of " + pn.name() + "…", () -> folderExportAction.accept(pn.archive(), pn.dirs().get(0))));
            }
            m.addSeparator();
            m.add(item("Copy Package Name", () -> copy(pn.name())));
        } else if (u instanceof FolderNode dn) {
            m.add(item("Find in Files…", () -> app.findInFiles(null, rootOf(dn.archive()))));
            m.add(item("Save Sources of " + dn.label() + "…", () -> folderExportAction.accept(dn.archive(), dn.dir())));
            m.addSeparator();
            m.add(item("Copy Path", () -> copy(dn.dir().path())));
        } else if (u instanceof GroupNode gn) {
            m.add(item("Find in Files…", () -> app.findInFiles(null, rootOf(gn.archive()))));
            m.addSeparator();
            m.add(item("Copy Path", () -> copy(gn.dir().path())));
        } else if (u instanceof ArchiveNode an) {
            m.add(item("Find in Files…", () -> app.findInFiles(null, rootOf(an.archive()))));
            m.addSeparator();
            m.add(item("Copy Location", () -> copy(an.archive().location())));
        }
        if (node.getChildCount() > 0) {
            m.add(item("Collapse All", () -> collapseUnder(p)));
        }
        Archive archive = archiveOf(node);
        if (archive != null) {
            if (m.getComponentCount() > 0) {
                m.addSeparator();
            }
            m.add(item("Export Sources of " + archive.name() + "…", () -> exportAction.accept(archive)));
            if (archive.parent() == null && app.lens().workspace().roots().contains(archive)) {
                m.add(item("Close " + archive.name(), () -> app.lens().workspace().close(archive)));
            }
        }
        if (m.getComponentCount() > 0) {
            com.javalens.ui.util.ContextMenus.show(m, tree, e.getX(), e.getY());
        }
    }

    /** Find Usages of the class in this very archive (duplicate classes across jars are common). */
    private void findUsagesOfClass(Entry en, String internal) {
        Sym pick = Symbols.type(app.lens().workspace().index(), internal, en.archive());
        if (pick == null) {
            app.notify(app.lens().workspace().isIndexing() ? "Still indexing; try again in a moment"
                    : Signatures.javaName(internal) + " is not in the index");
            return;
        }
        app.findUsages(pick);
    }

    /** The workspace root an archive belongs to. */
    private static Archive rootOf(Archive a) {
        Archive r = a;
        while (r != null && r.parent() != null) {
            r = r.parent();
        }
        return r;
    }

    private void collapseUnder(TreePath p) {
        for (int i = tree.getRowCount() - 1; i >= 0; i--) {
            TreePath row = tree.getPathForRow(i);
            if (row != null && p.isDescendant(row) && !row.equals(p)) {
                tree.collapsePath(row);
            }
        }
        tree.collapsePath(p);
    }

    private Archive archiveOf(DefaultMutableTreeNode t) {
        Object u = t.getUserObject();
        if (u instanceof ArchiveNode an) {
            return an.archive();
        }
        if (u instanceof FileNode fn && fn.entry().kind() == EntryKind.ARCHIVE) {
            try {
                return fn.entry().archive().openNested(fn.entry());
            } catch (java.io.IOException ex) {
                return null;
            }
        }
        return null;
    }

    private static JMenuItem item(String text, Runnable r) {
        JMenuItem i = new JMenuItem(text);
        i.addActionListener(e -> r.run());
        return i;
    }

    private static void copy(String s) {
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(s), null);
    }

    /** Selects and scrolls to the top-level node of a workspace root. */
    public void selectRoot(Archive archive) {
        for (int i = 0; i < root.getChildCount(); i++) {
            DefaultMutableTreeNode c = (DefaultMutableTreeNode) root.getChildAt(i);
            if (c.getUserObject() instanceof ArchiveNode an && an.archive() == archive) {
                TreePath p = new TreePath(c.getPath());
                tree.setSelectionPath(p);
                tree.expandPath(p);
                centerPath(p);
                tree.requestFocusInWindow();
                return;
            }
        }
    }

    /** Expands the tree to an entry and selects it (autoscroll from source). */
    public void select(Entry target) {
        List<Archive> chain = ProjectTree.chain(target);
        DefaultMutableTreeNode cur = root;
        for (int guard = 0; guard < 64 && cur != null; guard++) {
            DefaultMutableTreeNode next = null;
            for (int i = 0; i < cur.getChildCount(); i++) {
                DefaultMutableTreeNode c = (DefaultMutableTreeNode) cur.getChildAt(i);
                if (c.getUserObject() instanceof ProjectNode n && project.leadsTo(n, target, chain)) {
                    next = c;
                    break;
                }
            }
            if (next == null) {
                return;
            }
            Object u = next.getUserObject();
            if (u instanceof FileNode fn && fn.entry() == target) {
                TreePath p = new TreePath(next.getPath());
                tree.setSelectionPath(p);
                centerPath(p);
                return;
            }
            load(next);
            tree.expandPath(new TreePath(next.getPath()));
            if (!isLoaded(next)) {
                pendingSelect = target; // resumes when the nested archive has loaded
                return;
            }
            cur = next;
        }
    }

    /** Scrolls so the row is in the middle of the visible tree area. */
    private void centerPath(TreePath p) {
        tree.scrollPathToVisible(p);
        SwingUtilities.invokeLater(() -> {
            java.awt.Rectangle row = tree.getPathBounds(p);
            java.awt.Rectangle view = tree.getVisibleRect();
            if (row != null) {
                int y = Math.max(0, row.y - (view.height - row.height) / 2);
                tree.scrollRectToVisible(new java.awt.Rectangle(0, y, 1, view.height));
            }
        });
    }

    private Set<String> expandedKeys() {
        Set<String> s = new java.util.HashSet<>();
        for (int i = 0; i < tree.getRowCount(); i++) {
            TreePath p = tree.getPathForRow(i);
            if (tree.isExpanded(p)) {
                s.add(p.toString());
            }
        }
        return s;
    }

    private void restoreExpanded(Set<String> keys) {
        for (int i = 0; i < tree.getRowCount(); i++) {
            TreePath p = tree.getPathForRow(i);
            if (keys.contains(p.toString())) {
                load((DefaultMutableTreeNode) p.getLastPathComponent());
                tree.expandPath(p);
            }
        }
    }

    // ------------------------------------------------------------------ rendering

    private final class Renderer extends DefaultTreeCellRenderer {
        @Override
        public Component getTreeCellRendererComponent(JTree t, Object value, boolean sel, boolean expanded, boolean leaf,
                                                      int row, boolean focus) {
            super.getTreeCellRendererComponent(t, value, sel, expanded, leaf, row, false);
            setFont(Theme.uiFont(Font.PLAIN, 14));
            setBorder(Ui.pad(0, 2, 0, 0));
            Object u = ((DefaultMutableTreeNode) value).getUserObject();
            ProjectNode n = u instanceof ProjectNode p ? p : null;
            String main = n == null ? "Loading…" : project.name(n);
            String extra = n == null ? "" : project.detail(n);
            Icon icon = n == null ? null : Icons.of(project.glyph(n));
            setIcon(icon);
            String muted = Ui.hex(sel ? Theme.p().textMutedOnSelection() : Theme.p().textMuted());
            setText("<html>" + Ui.html(main) + (extra.isEmpty() ? ""
                    : " <font color='" + muted + "'>&nbsp;" + Ui.html(extra) + "</font>") + "</html>");
            setForeground(Theme.p().text());
            setIconTextGap(8);
            return this;
        }
    }
}

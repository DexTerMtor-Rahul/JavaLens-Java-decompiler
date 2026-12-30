package com.javalens.ui.views;

import com.javalens.core.TaskScheduler;
import com.javalens.index.Signatures;
import com.javalens.index.Sym;
import com.javalens.index.SymbolKind;
import com.javalens.index.Usage;
import com.javalens.index.WorkspaceIndex;
import com.javalens.ui.App;
import com.javalens.ui.Ui;
import com.javalens.ui.icons.Icons;
import com.javalens.ui.theme.Theme;

import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTree;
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
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.Optional;

/**
 * Type hierarchy (super types above, sub types below, across every archive) or call hierarchy
 * (callers of a method, expanded lazily).
 */
public final class HierarchyView extends JPanel {
    public enum Mode { TYPES, CALLS }

    private final App app;
    private final Mode mode;
    private final DefaultMutableTreeNode root = new DefaultMutableTreeNode();
    private final DefaultTreeModel model = new DefaultTreeModel(root);
    private final JTree tree = new JTree(model);

    /** A node: a type by name, or a caller member with line. */
    record TypeNode(String internalName, String relation, Sym sym) {
    }

    record CallNode(Sym member, int line, boolean loaded) {
    }

    record Message(String text) {
    }

    public HierarchyView(App app, Mode mode) {
        super(new BorderLayout());
        this.app = app;
        this.mode = mode;
        tree.setRootVisible(false);
        tree.setShowsRootHandles(true);
        tree.setRowHeight(Theme.ROW_HEIGHT);
        tree.setBorder(Ui.pad(4, 8, 4, 4));
        tree.setCellRenderer(new Renderer());
        tree.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (javax.swing.SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2) {
                    TreePath p = tree.getPathForLocation(e.getX(), e.getY());
                    if (p != null) {
                        open(((DefaultMutableTreeNode) p.getLastPathComponent()).getUserObject());
                    }
                }
            }
        });
        com.javalens.ui.util.ContextMenus.install(tree, this::menu);
        tree.addTreeWillExpandListener(new TreeWillExpandListener() {
            @Override
            public void treeWillExpand(TreeExpansionEvent e) {
                DefaultMutableTreeNode n = (DefaultMutableTreeNode) e.getPath().getLastPathComponent();
                if (n.getUserObject() instanceof CallNode c && !c.loaded()) {
                    loadCallers(n, c.member());
                }
            }

            @Override
            public void treeWillCollapse(TreeExpansionEvent e) {
            }
        });
        JScrollPane sp = new JScrollPane(tree);
        sp.setBorder(null);
        add(sp, BorderLayout.CENTER);
        root.add(new DefaultMutableTreeNode(new Message(mode == Mode.TYPES
                ? "Put the caret on a class and press Ctrl+H" : "Put the caret on a method and press Ctrl+Alt+H")));
        model.reload();
    }

    private javax.swing.JPopupMenu menu() {
        TreePath p = tree.getSelectionPath();
        if (p == null) {
            return null;
        }
        Object u = ((DefaultMutableTreeNode) p.getLastPathComponent()).getUserObject();
        Sym sym = u instanceof TypeNode t ? t.sym() : u instanceof CallNode c ? c.member() : null;
        String name = u instanceof TypeNode t ? t.internalName() : sym != null ? sym.owner() : null;
        if (name == null) {
            return null;
        }
        javax.swing.JPopupMenu m = new javax.swing.JPopupMenu();
        m.add(com.javalens.ui.util.ContextMenus.item("Open", () -> open(u), sym != null, "Not in the index (JDK or a missing library)"));
        m.add(com.javalens.ui.util.ContextMenus.item("Find Usages", () -> app.findUsages(sym), sym != null,
                "Not in the index (JDK or a missing library)"));
        if (u instanceof TypeNode t) {
            m.add(com.javalens.ui.util.ContextMenus.item("Type Hierarchy of " + com.javalens.index.Signatures.simpleTypeName(t.internalName()),
                    () -> showType(t.internalName())));
        } else if (sym != null && sym.kind().isMethod()) {
            m.add(com.javalens.ui.util.ContextMenus.item("Call Hierarchy of " + sym.name(), () -> app.showCallHierarchy(sym)));
        }
        m.addSeparator();
        String copy = u instanceof TypeNode ? com.javalens.index.Signatures.javaName(name) : com.javalens.index.Signatures.qualified(sym);
        m.add(com.javalens.ui.util.ContextMenus.item("Copy Name", () -> java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                .setContents(new java.awt.datatransfer.StringSelection(copy), null)));
        return m;
    }

    private void open(Object u) {
        if (u instanceof TypeNode t) {
            if (t.sym() != null) {
                app.openSym(t.sym());
            }
        } else if (u instanceof CallNode c) {
            Sym t = c.member().enclosingType();
            if (t != null && c.line() > 0) {
                app.openClassAtOriginalLine(t.outerClass(), c.member().archive().archive(), c.line());
            } else {
                app.openSym(c.member());
            }
        }
    }

    /** Shows super types (chain to Object) and the full sub-type tree of a type. */
    public void showType(String internalName) {
        WorkspaceIndex idx = app.lens().workspace().index();
        root.removeAllChildren();
        List<String> supers = idx.allSupertypes(internalName);
        DefaultMutableTreeNode parent = root;
        // Super-class chain first (extends), then interfaces of the type itself.
        java.util.List<String> chain = new java.util.ArrayList<>();
        String cur = internalName;
        while (true) {
            String next = null;
            for (String[] s : idx.supertypesOf(cur)) {
                if (s[1].equals("extends")) {
                    next = s[0];
                }
            }
            if (next == null) {
                break;
            }
            chain.add(0, next);
            cur = next;
        }
        for (String s : chain) {
            DefaultMutableTreeNode n = new DefaultMutableTreeNode(new TypeNode(s, "extends", idx.findType(s).orElse(null)));
            parent.add(n);
            parent = n;
        }
        DefaultMutableTreeNode self = new DefaultMutableTreeNode(new TypeNode(internalName, "self", idx.findType(internalName).orElse(null)));
        parent.add(self);
        for (String[] s : idx.supertypesOf(internalName)) {
            if (s[1].equals("implements")) {
                self.add(new DefaultMutableTreeNode(new TypeNode(s[0], "implements", idx.findType(s[0]).orElse(null))));
            }
        }
        addSubtypes(idx, self, internalName, 0);
        model.reload();
        for (int i = 0; i < tree.getRowCount() && i < 200; i++) {
            tree.expandRow(i);
        }
        tree.setSelectionPath(new TreePath(self.getPath()));
        if (supers.isEmpty() && idx.findType(internalName).isEmpty()) {
            root.removeAllChildren();
            root.add(new DefaultMutableTreeNode(new Message(Signatures.javaName(internalName) + " is not indexed")));
            model.reload();
        }
    }

    private void addSubtypes(WorkspaceIndex idx, DefaultMutableTreeNode n, String type, int depth) {
        if (depth > 12) {
            return;
        }
        for (String sub : idx.subtypesOf(type)) {
            DefaultMutableTreeNode c = new DefaultMutableTreeNode(new TypeNode(sub, "sub", idx.findType(sub).orElse(null)));
            n.add(c);
            addSubtypes(idx, c, sub, depth + 1);
        }
    }

    /** Shows callers of a method, one level at a time. */
    public void showCalls(Sym method) {
        root.removeAllChildren();
        DefaultMutableTreeNode top = new DefaultMutableTreeNode(new CallNode(method, 0, false));
        top.add(new DefaultMutableTreeNode(new Message("Loading…")));
        root.add(top);
        model.reload();
        tree.expandPath(new TreePath(top.getPath()));
    }

    private void loadCallers(DefaultMutableTreeNode n, Sym method) {
        n.setUserObject(new CallNode(method, ((CallNode) n.getUserObject()).line(), true));
        app.lens().scheduler().submit(TaskScheduler.Priority.SEARCH, () -> app.lens().workspace().index().usages(method, () -> false))
                .thenAccept(us -> SwingUtilities.invokeLater(() -> {
                    n.removeAllChildren();
                    for (Usage u : us) {
                        Sym from = u.from();
                        DefaultMutableTreeNode c = new DefaultMutableTreeNode(new CallNode(from, u.line(), false));
                        if (from.kind().isMethod()) {
                            c.add(new DefaultMutableTreeNode(new Message("Loading…")));
                        }
                        n.add(c);
                    }
                    if (us.isEmpty()) {
                        n.add(new DefaultMutableTreeNode(new Message("No callers")));
                    }
                    model.nodeStructureChanged(n);
                }));
    }

    public Mode mode() {
        return mode;
    }

    private final class Renderer extends DefaultTreeCellRenderer {
        @Override
        public Component getTreeCellRendererComponent(JTree t, Object value, boolean sel, boolean exp, boolean leaf, int row,
                                                      boolean focus) {
            super.getTreeCellRendererComponent(t, value, sel, exp, leaf, row, false);
            Object u = ((DefaultMutableTreeNode) value).getUserObject();
            setFont(Theme.uiFont(Font.PLAIN, 14));
            setIconTextGap(8);
            setForeground(Theme.p().text());
            String muted = Ui.hex(sel ? Theme.p().textMutedOnSelection() : Theme.p().textMuted());
            if (u instanceof TypeNode n) {
                setIcon(n.sym() != null ? Icons.kind(n.sym().kind(), n.sym().flags()) : Icons.kind(SymbolKind.CLASS));
                String where = n.sym() != null ? n.sym().archive().name() : "not indexed";
                String name = n.relation().equals("self") ? "<b>" + Ui.html(Signatures.simpleTypeName(n.internalName())) + "</b>"
                        : Ui.html(Signatures.simpleTypeName(n.internalName()));
                setText("<html>" + name + " &nbsp;<font color='" + muted + "'>" + Ui.html(Signatures.packageName(n.internalName()))
                        + " · " + Ui.html(where) + "</font></html>");
            } else if (u instanceof CallNode c) {
                setIcon(Icons.kind(c.member().kind(), c.member().flags()));
                setText("<html>" + Ui.html(Signatures.qualified(c.member())) + " &nbsp;<font color='" + muted + "'>"
                        + (c.line() > 0 ? "line " + c.line() + " · " : "") + Ui.html(c.member().archive().name()) + "</font></html>");
            } else if (u instanceof Message m) {
                setIcon(null);
                setText("<html><font color='" + muted + "'>" + Ui.html(m.text()) + "</font></html>");
            }
            return this;
        }
    }

    Optional<Sym> unused() {
        return Optional.empty();
    }
}

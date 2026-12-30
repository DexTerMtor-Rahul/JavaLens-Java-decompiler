package com.javalens.ui.views;

import com.formdev.flatlaf.FlatClientProperties;
import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.Entry;
import com.javalens.core.TaskScheduler;
import com.javalens.core.TextSearch;
import com.javalens.index.IndexedArchive;
import com.javalens.index.Signatures;
import com.javalens.index.query.ConstantPoolSearch;
import com.javalens.ui.common.platform.Messages;
import com.javalens.ui.common.search.Searches;
import com.javalens.index.Sym;
import com.javalens.index.Usage;
import com.javalens.ui.App;
import com.javalens.ui.Ui;
import com.javalens.ui.icons.Icons;
import com.javalens.ui.theme.Theme;
import com.javalens.ui.util.ContextMenus;

import javax.swing.DefaultComboBoxModel;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * The Find tool window: usages grouped archive › class › line, with the decompiled line as a
 * snippet and the symbol highlighted (snippets fill in as their classes decompile), and Find in
 * Files, which streams matching lines from decompiled sources and text resources.
 */
public final class FindView extends JPanel {
    private final App app;
    private final DefaultMutableTreeNode root = new DefaultMutableTreeNode();
    private final DefaultTreeModel model = new DefaultTreeModel(root);
    private final JTree tree = new JTree(model);
    private final JLabel summary = new JLabel();
    private final AtomicInteger generation = new AtomicInteger();
    /** The search the user stopped: what it found stays, unless another one began meanwhile. */
    private int stoppedRun = -1;
    private String highlight = "";

    // Find in Files bar
    private final JPanel textBar = new JPanel(new BorderLayout(8, 0));
    private final JTextField textField = new JTextField();
    private final JToggleButton matchCase = toggle("case-sensitive", "Match case");
    private final JToggleButton wholeWord = toggle("whole-word", "Whole words");
    private final JToggleButton regex = toggle("regex", "Regular expression (only classes containing its literal words are decompiled)");
    private final JToggleButton anyTerm = toggle("list", "Any of these words: separate terms with | (a line matches when it has any of them)");
    private final JCheckBox libraries = new JCheckBox("Include libraries");
    private final JComboBox<ScopeItem> scope = new JComboBox<>();
    private final JButton findButton = new JButton("Find");
    private volatile boolean searching;
    private final ConcurrentLinkedQueue<TextSearch.Hit> pending = new ConcurrentLinkedQueue<>();
    private final Map<Object, DefaultMutableTreeNode> archiveNodes = new IdentityHashMap<>();
    private final Map<Entry, DefaultMutableTreeNode> fileNodes = new IdentityHashMap<>();
    private final Timer drain = new Timer(150, e -> drainHits());
    private volatile String progress = "";
    private volatile String scanProgress = "";
    private volatile String decompileProgress = "";
    /** Shown before the progress while a search runs (e.g. that every class has to be decompiled). */
    private volatile String textNotice = "";
    private String textQuery = "";
    private int textMatches;

    record ArchiveGroup(String name, int count) {
    }

    record ClassGroup(Sym type, String label, int count) {
    }

    /** A line row; snippet arrives later. */
    static final class Row {
        final Usage usage;
        volatile String snippet;
        volatile int outputLine;
        final Runnable open;

        Row(Usage usage, Runnable open) {
            this.usage = usage;
            this.open = open;
        }
    }

    /** A generic row (search results, instruction hits). */
    record Item(Icon icon, String text, String muted, Runnable open) {
    }

    /** An archive or file group in Find in Files results; counts grow as hits stream in. */
    static final class TextGroup {
        final String label;
        final Icon icon;
        final Entry entry;
        int count;

        TextGroup(String label, Icon icon, Entry entry) {
            this.label = label;
            this.icon = icon;
            this.entry = entry;
        }
    }

    /** One matching line. */
    record TextRow(TextSearch.Hit hit) {
    }

    /** Scope choice: null archive means every open archive. */
    record ScopeItem(Archive archive) {
        @Override
        public String toString() {
            return archive == null ? "All archives" : archive.name();
        }
    }

    public FindView(App app) {
        super(new BorderLayout());
        this.app = app;
        summary.setFont(Theme.uiFont(Font.PLAIN, 14));
        tree.setRootVisible(false);
        tree.setShowsRootHandles(true);
        tree.setRowHeight(Theme.ROW_HEIGHT);
        tree.setCellRenderer(new Renderer());
        javax.swing.ToolTipManager.sharedInstance().registerComponent(tree);
        tree.setBorder(Ui.pad(4, 8, 4, 4));
        tree.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == (isRow(e) ? 1 : 2)) { // a row opens at the first click, once
                    openSelected();
                }
            }
        });
        ContextMenus.install(tree, this::menu);
        tree.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    openSelected();
                }
            }
        });
        JScrollPane sp = new JScrollPane(tree);
        sp.setBorder(null);
        add(sp, BorderLayout.CENTER);
        buildTextBar();
        buildPoolBar();
        add(buildNorth(), BorderLayout.NORTH);
        tree.addTreeExpansionListener(new javax.swing.event.TreeExpansionListener() {
            @Override
            public void treeExpanded(javax.swing.event.TreeExpansionEvent e) {
                Object u = ((DefaultMutableTreeNode) e.getPath().getLastPathComponent()).getUserObject();
                if (u instanceof PoolFile f) {
                    loadSnippets((DefaultMutableTreeNode) e.getPath().getLastPathComponent(), f);
                }
            }

            @Override
            public void treeCollapsed(javax.swing.event.TreeExpansionEvent e) {
            }
        });
        setMode("usages");
    }

    // ------------------------------------------------------------------ modes

    private final java.awt.CardLayout cards = new java.awt.CardLayout();
    private final JPanel cardPanel = new JPanel(cards);
    private final Map<String, JToggleButton> modeButtons = new LinkedHashMap<>();
    private String mode = "usages";

    /** Usages · Text · Search switch on the left, the active mode's bar on the right. */
    private JPanel buildNorth() {
        JPanel north = new JPanel(new BorderLayout(10, 0));
        north.setOpaque(false);
        north.setBorder(javax.swing.BorderFactory.createCompoundBorder(Ui.bottomLine(), Ui.pad(5, 8, 5, 8)));
        JPanel sw = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        sw.setOpaque(false);
        javax.swing.ButtonGroup g = new javax.swing.ButtonGroup();
        String[][] modes = {{"usages", "Usages", "Find Usages results (Alt+F7)"},
                {"text", "Text", "Find in Files: text in decompiled sources and resources (Ctrl+Shift+F)"},
                {"search", "Search", "Declarations and references by name, as JD-GUI's Search (Ctrl+Shift+S)"}};
        for (String[] m : modes) {
            JToggleButton b = new JToggleButton(m[1]);
            b.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
            b.putClientProperty(FlatClientProperties.STYLE, "toolbar.selectedBackground: $List.selectionBackground");
            b.setFocusable(false);
            b.setToolTipText(m[2]);
            b.addActionListener(e -> {
                setMode(m[0]);
                if (m[0].equals("search")) {
                    preparePoolBar();
                    SwingUtilities.invokeLater(poolField::requestFocusInWindow);
                } else if (m[0].equals("text")) {
                    prepareScope(scope, null);
                    SwingUtilities.invokeLater(textField::requestFocusInWindow);
                }
            });
            g.add(b);
            sw.add(b);
            modeButtons.put(m[0], b);
        }
        north.add(sw, BorderLayout.WEST);
        cardPanel.setOpaque(false);
        JLabel hint = Ui.muted("Right-click a symbol › Find Usages (Alt+F7) to list where it is used.");
        cardPanel.add(hint, "usages");
        cardPanel.add(textBar, "text");
        cardPanel.add(poolBar, "search");
        north.add(cardPanel, BorderLayout.CENTER);
        return north;
    }

    private void setMode(String m) {
        mode = m;
        cards.show(cardPanel, m);
        JToggleButton b = modeButtons.get(m);
        if (b != null && !b.isSelected()) {
            b.setSelected(true);
        }
        revalidate();
        repaint();
    }

    /** Fills a scope combo with "All archives" and each workspace root, selecting {@code chosenRoot} if given. */
    private void prepareScope(JComboBox<ScopeItem> combo, Archive chosenRoot) {
        ScopeItem keep = (ScopeItem) combo.getSelectedItem();
        DefaultComboBoxModel<ScopeItem> m = new DefaultComboBoxModel<>();
        m.addElement(new ScopeItem(null));
        ScopeItem chosen = null;
        for (Archive a : app.lens().workspace().roots()) {
            ScopeItem it = new ScopeItem(a);
            m.addElement(it);
            if (a == chosenRoot || chosenRoot == null && keep != null && keep.archive() == a) {
                chosen = it;
            }
        }
        combo.setModel(m);
        combo.setSelectedItem(chosen != null ? chosen : m.getElementAt(0));
    }

    private static JToggleButton toggle(String icon, String tip) {
        JToggleButton b = new JToggleButton(Icons.get(icon));
        b.setSelectedIcon(Icons.get(icon, Icons.Tone.ACTIVE));
        b.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        b.putClientProperty(FlatClientProperties.STYLE, "toolbar.selectedBackground: $List.selectionBackground");
        b.setMargin(new java.awt.Insets(1, 2, 1, 2));
        b.setFocusable(false);
        b.setToolTipText(tip);
        return b;
    }

    private void buildTextBar() {
        textBar.setBorder(null);
        textBar.setOpaque(false);
        textField.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Text to find in decompiled sources and resource files");
        textField.putClientProperty(FlatClientProperties.TEXT_FIELD_LEADING_ICON, Icons.get("search", Icons.STRIPE, Icons.Tone.MUTED));
        textField.addActionListener(e -> startTextSearch());
        libraries.setSelected(app.lens().settings().includeLibrariesInSearch);
        JPanel field = new JPanel(new BorderLayout(4, 0));
        field.setOpaque(false);
        field.add(textField, BorderLayout.CENTER);
        JPanel toggles = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
        toggles.setOpaque(false);
        toggles.add(matchCase);
        toggles.add(wholeWord);
        toggles.add(regex);
        toggles.add(anyTerm);
        // "Any of these words" splits plain text at |; a regex has its own alternation.
        regex.addActionListener(e -> {
            if (regex.isSelected()) {
                anyTerm.setSelected(false);
            }
        });
        anyTerm.addActionListener(e -> {
            if (anyTerm.isSelected()) {
                regex.setSelected(false);
            }
        });
        field.add(toggles, BorderLayout.EAST);
        textBar.add(field, BorderLayout.CENTER);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        right.setOpaque(false);
        libraries.setOpaque(false);
        libraries.setFocusable(false);
        scope.setFocusable(false);
        scope.setToolTipText("Search one archive or all open archives");
        right.add(Ui.muted("in"));
        right.add(scope);
        right.add(libraries);
        findButton.addActionListener(e -> {
            if (searching) {
                stoppedRun = generation.getAndIncrement();
            } else {
                startTextSearch();
            }
        });
        right.add(findButton);
        textBar.add(right, BorderLayout.EAST);
    }

    private boolean isRow(MouseEvent e) {
        TreePath p = tree.getPathForLocation(e.getX(), e.getY());
        if (p == null) {
            return false;
        }
        Object u = ((DefaultMutableTreeNode) p.getLastPathComponent()).getUserObject();
        return u instanceof Row || u instanceof TextRow || u instanceof PoolRow;
    }

    /** "Usages of placeOrder(OrderRequest) · 4 results in 2 archives · 11 ms" in the header. */
    /** Presses Stop if a Find in Files search is running. */
    public void stopTextSearch() {
        if (searching) {
            findButton.doClick(0);
        }
    }

    public JLabel summaryLabel() {
        return summary;
    }

    /** The first {@code max} visible rows as plain text, indented by depth (demo scripts and tests). */
    public String describeTree(int max) {
        StringBuilder sb = new StringBuilder();
        for (int r = 0; r < Math.min(max, tree.getRowCount()); r++) {
            TreePath p = tree.getPathForRow(r);
            Object u = ((DefaultMutableTreeNode) p.getLastPathComponent()).getUserObject();
            String text;
            if (u instanceof Row row) {
                text = (row.outputLine > 0 ? row.outputLine : row.usage.line()) + "  " + (row.snippet != null ? row.snippet : row.usage.detail());
            } else if (u instanceof PoolRow pr) {
                text = pr.line() + "  " + pr.verbText() + (pr.snippet != null ? "  | " + pr.snippet : "");
            } else if (u instanceof PoolFile f) {
                text = f.label + "  [" + f.badge() + "]";
            } else if (u instanceof ClassGroup c) {
                text = c.label() + "  (" + c.count() + ")";
            } else {
                text = String.valueOf(u);
            }
            sb.append("\n    ").append("  ".repeat(Math.max(0, p.getPathCount() - 2))).append(text);
        }
        return sb.toString();
    }

    private Object selectedObject() {
        TreePath p = tree.getSelectionPath();
        return p == null ? null : ((DefaultMutableTreeNode) p.getLastPathComponent()).getUserObject();
    }

    private void openSelected() {
        Object u = selectedObject();
        if (u instanceof Row r) {
            r.open.run();
        } else if (u instanceof TextRow t) {
            openText(t.hit());
        } else if (u instanceof Item i && i.open() != null) {
            i.open().run();
        } else if (u instanceof ClassGroup g && g.type() != null) {
            app.openSym(g.type());
        } else if (u instanceof TextGroup g && g.entry != null) {
            app.openEntry(g.entry);
        } else if (u instanceof PoolRow r) {
            openPoolRow(r);
        } else if (u instanceof PoolFile f) {
            openPoolFile(f);
        }
    }

    private JPopupMenu menu() {
        Object u = selectedObject();
        if (u == null) {
            return null;
        }
        JPopupMenu m = new JPopupMenu();
        m.add(ContextMenus.item("Open", this::openSelected));
        String line = lineText(u);
        if (line != null) {
            m.add(ContextMenus.item("Copy Line", () -> copy(line)));
        }
        if (u instanceof Row r) {
            m.add(ContextMenus.item("Find Usages of " + r.usage.from().name(), () -> app.findUsages(r.usage.from())));
        }
        if (u instanceof PoolRow r) {
            Sym target = r.hit.declaration() ? r.hit.from() : null;
            if (target != null && !target.kind().isLiteral()) {
                m.add(ContextMenus.item("Find Usages of " + target.name(), () -> app.findUsages(target)));
            }
            m.add(ContextMenus.item("Copy Name", () -> copy(r.hit.name())));
        }
        if (u instanceof PoolFile f) {
            m.add(ContextMenus.item("Copy Qualified Name", () -> copy(Signatures.javaName(f.outerClass))));
        }
        if (mode.equals("search") && (u instanceof PoolRow || u instanceof PoolFile || u instanceof TextGroup)) {
            m.add(ContextMenus.item("Search References Only", () -> {
                poolDecl.setSelected(false);
                poolRefs.setSelected(true);
                poolChoicesChanged();
            }));
            m.add(ContextMenus.item("Search Declarations Only", () -> {
                poolDecl.setSelected(true);
                poolRefs.setSelected(false);
                poolChoicesChanged();
            }));
        }
        m.add(ContextMenus.item("Copy All Results", () -> copy(allText())));
        m.addSeparator();
        TreePath p = tree.getSelectionPath();
        m.add(ContextMenus.item("Remove from Results", () -> {
            DefaultMutableTreeNode n = (DefaultMutableTreeNode) p.getLastPathComponent();
            if (n.getParent() != null) {
                model.removeNodeFromParent(n);
            }
        }));
        m.add(ContextMenus.item("Expand All", () -> {
            for (int i = 0; i < tree.getRowCount(); i++) {
                tree.expandRow(i);
            }
        }));
        m.add(ContextMenus.item("Collapse All", () -> {
            for (int i = tree.getRowCount() - 1; i >= 0; i--) {
                tree.collapseRow(i);
            }
        }));
        return m;
    }

    private static String lineText(Object u) {
        if (u instanceof Row r) {
            return r.snippet != null ? r.snippet : Signatures.qualified(r.usage.from()) + " → " + r.usage.detail();
        }
        if (u instanceof TextRow t) {
            return t.hit().text();
        }
        if (u instanceof PoolRow r) {
            return r.snippet != null && !r.snippet.isEmpty() ? r.snippet : r.describe();
        }
        if (u instanceof PoolFile f) {
            return Signatures.javaName(f.outerClass);
        }
        if (u instanceof Item i) {
            return i.text() + (i.muted() == null ? "" : "  " + i.muted());
        }
        return null;
    }

    private String allText() {
        StringBuilder sb = new StringBuilder();
        java.util.Enumeration<?> en = root.preorderEnumeration();
        while (en.hasMoreElements()) {
            DefaultMutableTreeNode n = (DefaultMutableTreeNode) en.nextElement();
            Object u = n.getUserObject();
            String indent = "  ".repeat(Math.max(0, n.getLevel() - 1));
            if (u instanceof ArchiveGroup a) {
                sb.append(indent).append(a.name()).append('\n');
            } else if (u instanceof ClassGroup c) {
                sb.append(indent).append(c.label()).append('\n');
            } else if (u instanceof TextGroup g) {
                sb.append(indent).append(g.label).append('\n');
            } else if (u instanceof Row r) {
                sb.append(indent).append(r.outputLine > 0 ? r.outputLine : r.usage.line()).append(": ").append(lineText(r)).append('\n');
            } else if (u instanceof TextRow t) {
                sb.append(indent).append(t.hit().line()).append(": ").append(t.hit().text()).append('\n');
            } else if (u instanceof Item i) {
                sb.append(indent).append(lineText(i)).append('\n');
            } else if (u instanceof PoolFile f) {
                sb.append(indent).append(f.label).append("  (").append(f.badge()).append(")\n");
            } else if (u instanceof PoolRow r) {
                sb.append(indent).append(r.line()).append(": ").append(lineText(r)).append('\n');
            }
        }
        return sb.toString();
    }

    private static void copy(String s) {
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(s), null);
    }

    // ------------------------------------------------------------------ usages

    /** Runs find usages for {@code target} and shows the results. */
    public void showUsages(Sym target) {
        int gen = generation.incrementAndGet();
        setMode("usages");
        String what = Signatures.nameWithParams(target);
        highlight = target.name();
        summary.setToolTipText(null);
        setSummary("Usages of ", what, " · searching…");
        root.removeAllChildren();
        model.reload();
        long t0 = System.nanoTime();
        app.lens().scheduler().submit(TaskScheduler.Priority.SEARCH, () -> app.lens().usages().usages(target, () -> generation.get() != gen))
                .whenComplete((usages, error) -> SwingUtilities.invokeLater(() -> {
                    if (generation.get() != gen) {
                        return;
                    }
                    if (error != null) {
                        setSummary("Usages of ", what, " · failed: " + Messages.reason(error));
                        return;
                    }
                    long ms = (System.nanoTime() - t0) / 1_000_000;
                    fill(usages, gen);
                    long archives = usages.stream().map(u -> u.from().archive()).distinct().count();
                    setSummary("Usages of ", what, " · " + usages.size() + (usages.size() == 1 ? " result" : " results")
                            + " in " + archives + (archives == 1 ? " archive" : " archives") + " · " + ms + " ms");
                }));
    }

    private void setSummary(String prefix, String code, String rest) {
        String muted = Ui.hex(Theme.p().textMuted());
        // <nobr>: one line, cut at the edge; a wrapped second line would be clipped by the header
        summary.setText("<html><nobr><font color='" + muted + "'>" + prefix + "</font><font face='JetBrains Mono'>" + Ui.html(code)
                + "</font><font color='" + muted + "'>" + Ui.html(rest) + "</font></nobr></html>");
    }

    /** The archive's name, plus its workspace root when several are open (the same jar can be in each EAR). */
    private String groupName(com.javalens.index.IndexedArchive ia) {
        if (app.lens().workspace().roots().size() < 2) {
            return ia.name();
        }
        com.javalens.api.vfs.Archive top = ia.archive();
        while (top.parent() != null) {
            top = top.parent();
        }
        return top == ia.archive() ? ia.name() : ia.name() + "  (" + top.name() + ")";
    }

    private void fill(List<Usage> usages, int gen) {
        root.removeAllChildren();
        Map<String, Map<String, List<Usage>>> grouped = new LinkedHashMap<>();
        for (Usage u : usages) {
            String a = groupName(u.from().archive()) + "\u0000" + System.identityHashCode(u.from().archive().archive());
            Sym t = u.from().enclosingType();
            String cls = t != null ? t.owner() : u.from().entryPath();
            grouped.computeIfAbsent(a, k -> new LinkedHashMap<>()).computeIfAbsent(cls, k -> new ArrayList<>()).add(u);
        }
        for (Map.Entry<String, Map<String, List<Usage>>> ga : grouped.entrySet()) {
            int count = ga.getValue().values().stream().mapToInt(List::size).sum();
            DefaultMutableTreeNode an = new DefaultMutableTreeNode(new ArchiveGroup(ga.getKey().split("\u0000")[0], count));
            for (Map.Entry<String, List<Usage>> gc : ga.getValue().entrySet()) {
                Usage first = gc.getValue().get(0);
                Sym type = first.from().enclosingType();
                String label = type != null ? Signatures.javaName(type.owner()) : gc.getKey();
                DefaultMutableTreeNode cn = new DefaultMutableTreeNode(new ClassGroup(type, label, gc.getValue().size()));
                for (Usage u : gc.getValue()) {
                    Row[] self = new Row[1];
                    Row row = new Row(u, () -> openUsage(u, self[0].outputLine));
                    self[0] = row;
                    cn.add(new DefaultMutableTreeNode(row, false));
                    app.lens().scheduler().submit(TaskScheduler.Priority.SEARCH, () -> app.lens().usages().withSnippet(u))
                            .thenAccept(ul -> SwingUtilities.invokeLater(() -> {
                                if (generation.get() == gen) {
                                    row.snippet = ul.snippet();
                                    row.outputLine = ul.outputLine();
                                    tree.repaint();
                                }
                            }));
                }
                an.add(cn);
            }
            root.add(an);
        }
        model.reload();
        // Expand the first archive and its first class, as in the mockup.
        for (int i = 0; i < root.getChildCount(); i++) {
            DefaultMutableTreeNode an = (DefaultMutableTreeNode) root.getChildAt(i);
            tree.expandPath(new TreePath(an.getPath()));
            if (i == 0 && an.getChildCount() > 0) {
                tree.expandPath(new TreePath(((DefaultMutableTreeNode) an.getChildAt(0)).getPath()));
            }
        }
        if (tree.getRowCount() > 2) {
            tree.setSelectionRow(2);
        }
    }

    private void openUsage(Usage u, int outputLine) {
        Sym from = u.from();
        if (from.kind().isResource()) {
            from.archive().archive().find(from.entryPath()).ifPresent(e -> app.openEntryAtLine(e, u.line()));
            return;
        }
        Sym t = from.enclosingType();
        boolean declaration = u.kind() == com.javalens.index.RefKind.TYPE_REF || u.kind() == com.javalens.index.RefKind.ANNOTATION;
        if (declaration && outputLine > 0 && t != null) {
            // The snippet was moved to the declaration line; open exactly that line.
            var entry = from.archive().archive().findClass(t.outerClass());
            if (entry.isPresent()) {
                app.openEntryAtLine(entry.get(), outputLine);
                return;
            }
        }
        if (t != null) {
            app.openClassAtOriginalLine(t.outerClass(), from.archive().archive(), u.line());
        }
    }

    /** Shows arbitrary rows (search results "Find in workspace", instruction hits). */
    public void showItems(String title, List<Item> items, String rest) {
        generation.incrementAndGet();
        setMode("usages");
        setSummary(title, "", rest);
        highlight = "";
        root.removeAllChildren();
        for (Item i : items) {
            root.add(new DefaultMutableTreeNode(i, false));
        }
        model.reload();
    }

    public void onOpen(Consumer<Entry> c) {
        // reserved for future use
    }

    // ------------------------------------------------------------------ find in files

    /** True while a Find in Files search runs (for tests and the demo script). */
    public boolean isSearching() {
        return searching;
    }

    /** Number of matching lines shown by the last Find in Files search. */
    public int textMatchCount() {
        return textMatches;
    }

    /**
     * Shows the Find in Files bar with {@code text} and {@code scopeRoot} (null for all archives);
     * starts searching when {@code text} is not blank, otherwise focuses the field.
     */
    public void findInFiles(String text, Archive scopeRoot) {
        setMode("text");
        prepareScope(scope, scopeRoot);
        libraries.setSelected(app.lens().settings().includeLibrariesInSearch);
        if (text != null) {
            textField.setText(text);
        }
        revalidate();
        if (textField.getText().isBlank()) {
            SwingUtilities.invokeLater(textField::requestFocusInWindow);
        } else {
            startTextSearch();
        }
    }

    private void startTextSearch() {
        String text = textField.getText();
        if (text.isBlank()) {
            return;
        }
        int gen = generation.incrementAndGet();
        ScopeItem si = (ScopeItem) scope.getSelectedItem();
        TextSearch.Options o = new TextSearch.Options(text, matchCase.isSelected(), wholeWord.isSelected(), regex.isSelected(),
                libraries.isSelected(), si == null ? null : si.archive(), 5000, anyTerm.isSelected() && !regex.isSelected());
        boolean everyClass;
        try {
            everyClass = TextSearch.decompilesEveryClass(o);
        } catch (RuntimeException ex) {
            everyClass = false;
        }
        textQuery = text;
        textMatches = 0;
        highlight = "";
        pending.clear();
        archiveNodes.clear();
        fileNodes.clear();
        root.removeAllChildren();
        model.reload();
        searching = true;
        findButton.setText("Stop");
        progress = "starting…";
        scanProgress = "";
        decompileProgress = "";
        textNotice = everyClass ? "nothing to narrow by, so every class is decompiled (slow)" : "";
        summary.setToolTipText(everyClass ? "<html>The text has only keywords, numbers or punctuation. Class files do not"
                + " contain those,<br>so no class can be ruled out and every class is decompiled: this can take minutes"
                + " on a large archive.<br>Add a name or a string from the code to the text to make the search fast.</html>"
                : null);
        updateTextSummary();
        drain.start();
        long started = System.nanoTime();
        TextSearch.Sink sink = new TextSearch.Sink() {
            @Override
            public void hit(TextSearch.Hit hit) {
                if (generation.get() == gen) {
                    pending.add(hit);
                }
            }

            @Override
            public void progress(String phase, int done, int total, int matches) {
                if (generation.get() != gen) {
                    return;
                }
                if (phase.equals("Scanning")) {
                    scanProgress = done >= total ? "" : String.format("checked %,d / %,d files", done, total);
                } else {
                    String eta = "";
                    double secs = (System.nanoTime() - started) / 1e9;
                    if (done > 20 && total > done && secs > 3) {
                        long left = Math.round((total - done) / (done / secs));
                        eta = left >= 90 ? " · about " + Math.round(left / 60.0) + " min left" : left >= 10 ? " · about " + left + " s left" : "";
                    }
                    decompileProgress = String.format("decompiled %,d / %,d classes", done, total) + eta;
                }
                String joined = scanProgress.isEmpty() ? decompileProgress
                        : decompileProgress.isEmpty() ? scanProgress : scanProgress + " · " + decompileProgress;
                progress = joined.isEmpty() ? "searching…" : joined;
            }
        };
        Thread t = new Thread(() -> {
            String end;
            String tip = null;
            try {
                TextSearch.Summary s = new TextSearch(app.lens()).run(o, sink, () -> generation.get() != gen);
                end = textSummary(s);
                tip = textStats(s);
            } catch (IllegalArgumentException ex) {
                end = ex.getMessage();
            } catch (RuntimeException ex) {
                end = "failed: " + ex;
            }
            String done = end;
            String doneTip = tip;
            SwingUtilities.invokeLater(() -> {
                if (isLatest(gen)) {
                    do {
                        drainHits();
                    } while (!pending.isEmpty());
                    searching = false;
                    drain.stop();
                    findButton.setText("Find");
                    progress = done;
                    textNotice = "";
                    summary.setToolTipText(doneTip);
                    updateTextSummary();
                }
            });
        }, "javalens-find-in-files-main");
        t.setDaemon(true);
        t.start();
    }

    /** True for the search on show, also when it was stopped. One that began later takes the view. */
    private boolean isLatest(int gen) {
        return generation.get() == gen || stoppedRun == gen && generation.get() == gen + 1;
    }

    private static String fmtMillis(long ms) {
        return ms < 1000 ? ms + " ms" : String.format("%.1f s", ms / 1000.0);
    }

    /** The end-of-search part of the header: what was decompiled, problems, time. */
    static String textSummary(TextSearch.Summary s) {
        String decompiled = s.everyClass()
                ? String.format("every class decompiled (%,d): no word of the text can be in a class file · ", s.candidates())
                : String.format("%,d %s decompiled", s.candidates(), s.candidates() == 1 ? "class" : "classes")
                + (s.fromIndex() == 0 ? String.format(" of %,d files checked · ", s.classesScanned())
                : s.classesScanned() == 0 ? " (found by the word index) · "
                : String.format(" (word index + %,d files checked) · ", s.classesScanned()));
        return (s.cancelled() ? "stopped · " : "") + (s.truncated() ? "first " + s.matches() + " shown · " : "")
                + decompiled
                + (s.undecompiled() > 0 ? s.undecompiled() + (s.undecompiled() == 1 ? " class" : " classes")
                + " could not be decompiled (listed at line 0) · " : "")
                + (s.unreadable() > 0 ? String.format("%,d", s.unreadable()) + " unreadable files skipped · " : "")
                + fmtMillis(s.millis());
    }

    /** Tooltip with the numbers behind a Find in Files run. */
    static String textStats(TextSearch.Summary s) {
        return "<html>Words looked for in class files: <b>" + (s.words().isEmpty() ? "none" : Ui.html(s.words())) + "</b><br>"
                + String.format("Classes found by the word index: %,d<br>", s.fromIndex())
                + String.format("Class files read (constant pool only): %,d, %.1f MB inflated<br>", s.poolScanned(),
                s.bytesRead() / 1e6)
                + String.format("Files checked: %,d in %s<br>", s.classesScanned(), fmtMillis(s.scanMillis()))
                + String.format("Classes decompiled: %,d (%,d from the cache)<br>", s.candidates(), s.cacheHits())
                + "Total: " + fmtMillis(s.millis()) + "</html>";
    }

    /** Sets a Find in Files option by name: case, word, regex or any (demo scripts). */
    public void setTextOption(String name, boolean on) {
        JToggleButton b = switch (name) {
            case "case" -> matchCase;
            case "word" -> wholeWord;
            case "regex" -> regex;
            case "any" -> anyTerm;
            default -> throw new IllegalArgumentException("Unknown Find in Files option: " + name);
        };
        if (b.isSelected() != on) {
            b.doClick(0);
        }
    }

    private void updateTextSummary() {
        String notice = textNotice;
        setSummary("Find ", "\"" + textQuery + "\"", " · " + textMatches + (textMatches == 1 ? " match" : " matches") + " in "
                + fileNodes.size() + (fileNodes.size() == 1 ? " file" : " files") + " · "
                + (notice.isEmpty() ? "" : notice + " · ") + progress);
    }

    private void drainHits() {
        int n = 0;
        TextSearch.Hit h;
        List<DefaultMutableTreeNode> changed = new ArrayList<>();
        while (n < 3000 && (h = pending.poll()) != null) {
            n++;
            DefaultMutableTreeNode an = archiveNodes.get(h.archive());
            if (an == null) {
                an = new DefaultMutableTreeNode(new TextGroup(groupName(h.archive()), Icons.get("jar"), null));
                archiveNodes.put(h.archive(), an);
                model.insertNodeInto(an, root, root.getChildCount());
                tree.expandPath(new TreePath(an.getPath()));
            }
            DefaultMutableTreeNode fn = fileNodes.get(h.entry());
            if (fn == null) {
                Icon icon = h.source() ? Icons.kind(com.javalens.index.SymbolKind.CLASS) : Icons.forEntry(h.entry());
                fn = new DefaultMutableTreeNode(new TextGroup(h.label(), icon, h.entry()));
                fileNodes.put(h.entry(), fn);
                model.insertNodeInto(fn, an, an.getChildCount());
                ((TextGroup) an.getUserObject()).count++;
                if (fileNodes.size() <= 25) {
                    tree.expandPath(new TreePath(fn.getPath()));
                }
                changed.add(an);
            }
            model.insertNodeInto(new DefaultMutableTreeNode(new TextRow(h), false), fn, fn.getChildCount());
            ((TextGroup) fn.getUserObject()).count++;
            changed.add(fn);
            textMatches++;
            if (fn.getChildCount() == 1 && fileNodes.size() <= 25) {
                tree.expandPath(new TreePath(fn.getPath()));
            }
        }
        for (DefaultMutableTreeNode c : changed) {
            model.nodeChanged(c);
        }
        if (tree.getSelectionCount() == 0 && textMatches > 0 && tree.getRowCount() > 2) {
            tree.setSelectionRow(2);
        }
        updateTextSummary();
    }

    private void openText(TextSearch.Hit h) {
        app.openEntryAtLine(h.entry(), h.line());
    }

    // ------------------------------------------------------------------ search (JD-GUI style)

    private final JPanel poolBar = new JPanel(new BorderLayout(8, 0));
    private final JTextField poolField = new JTextField();
    private final Map<ConstantPoolSearch.Kind, JCheckBox> poolKinds = new java.util.EnumMap<>(ConstantPoolSearch.Kind.class);
    private final JCheckBox poolDecl = new JCheckBox("Declarations");
    private final JCheckBox poolRefs = new JCheckBox("References");
    private final JCheckBox poolLibraries = new JCheckBox("Include libraries");
    private final JComboBox<ScopeItem> poolScope = new JComboBox<>();
    private final JButton poolButton = new JButton("Find");
    private final Timer poolDebounce = new Timer(250, e -> startPoolSearch());
    private final Timer poolDrain = new Timer(150, e -> drainPool());
    private final ConcurrentLinkedQueue<ConstantPoolSearch.Hit> poolPending = new ConcurrentLinkedQueue<>();
    private final Map<Object, DefaultMutableTreeNode> poolNodes = new java.util.HashMap<>();
    private volatile boolean poolSearching;
    private volatile String poolProgress = "";
    private java.util.regex.Pattern poolHighlight;
    private String poolQuery = "";
    private int poolFiles;
    private int poolDecls;
    private int poolRefCount;
    private boolean poolPrepared;

    /** A class file in Search results, with its match counts. */
    static final class PoolFile {
        final String label;
        final IndexedArchive archive;
        final String outerClass;
        final Sym type;
        /** For configuration files (no class): the entry to open. */
        String entryPath;
        int declarations;
        int references;
        int firstLine;
        boolean snippetsRequested;

        PoolFile(String label, IndexedArchive archive, String outerClass, Sym type) {
            this.label = label;
            this.archive = archive;
            this.outerClass = outerClass;
            this.type = type;
        }

        String badge() {
            return (declarations > 0 ? "decl " + declarations : "") + (declarations > 0 && references > 0 ? " · " : "")
                    + (references > 0 ? "refs " + references : "");
        }
    }

    /** One match in a Search result file; the decompiled line arrives when the file is expanded. */
    static final class PoolRow {
        final ConstantPoolSearch.Hit hit;
        volatile String snippet;
        volatile int outputLine;
        DefaultMutableTreeNode node;

        PoolRow(ConstantPoolSearch.Hit hit) {
            this.hit = hit;
        }

        int line() {
            return outputLine > 0 ? outputLine : hit.line();
        }

        /** "calls processUpdate · in run()" */
        String verbText() {
            Sym f = hit.from();
            String where = f.kind().isResource() ? "" : f.kind().isType() ? f.name() : f.kind().isLiteral() ? "" : f.kind() == com.javalens.index.SymbolKind.CONSTRUCTOR
                    ? Signatures.simpleTypeName(f.owner()) + "()" : f.name() + (f.kind().isMethod() ? "()" : "");
            String what = hit.kind() == ConstantPoolSearch.Kind.STRING ? quoted(hit.name()) : hit.verb() + " " + hit.name();
            return what + (where.isEmpty() || hit.declaration() ? "" : " · in " + where);
        }

        String describe() {
            return verbText();
        }

        /** A string constant as it reads in source: quoted, escapes shown, long ones shortened. */
        private static String quoted(String v) {
            String t = v.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
            return "\"" + (t.length() > 120 ? t.substring(0, 119) + "\u2026" : t) + "\"";
        }
    }

    private void buildPoolBar() {
        poolBar.setOpaque(false);
        poolField.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Name  (* = any string, ? = any character)");
        poolField.putClientProperty(FlatClientProperties.TEXT_FIELD_LEADING_ICON, Icons.get("search", Icons.STRIPE, Icons.Tone.MUTED));
        poolField.setToolTipText("<html>Type, constructor, method, field or string names, as JD-GUI's Search.<br>"
                + "<b>Owner.member</b> also filters by the owner's simple name.</html>");
        poolField.addActionListener(e -> {
            poolDebounce.stop();
            startPoolSearch();
        });
        poolField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                poolDebounce.restart();
            }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                poolDebounce.restart();
            }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent e) {
            }
        });
        poolDebounce.setRepeats(false);
        poolBar.add(poolField, BorderLayout.CENTER);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        right.setOpaque(false);
        right.add(Ui.muted("For"));
        String[][] labels = {{"TYPE", "Type"}, {"CONSTRUCTOR", "Constructor"}, {"METHOD", "Method"}, {"FIELD", "Field"},
                {"STRING", "String"}};
        for (String[] l : labels) {
            JCheckBox c = new JCheckBox(l[1]);
            poolKinds.put(ConstantPoolSearch.Kind.valueOf(l[0]), c);
            right.add(c);
        }
        right.add(new javax.swing.JSeparator(javax.swing.SwingConstants.VERTICAL) {
            @Override
            public java.awt.Dimension getPreferredSize() {
                return new java.awt.Dimension(1, 18);
            }
        });
        right.add(poolDecl);
        right.add(poolRefs);
        right.add(Ui.muted("in"));
        poolScope.setFocusable(false);
        poolScope.setToolTipText("Search one archive or all open archives");
        right.add(poolScope);
        right.add(poolLibraries);
        poolButton.addActionListener(e -> {
            if (poolSearching) {
                stoppedRun = generation.getAndIncrement();
            } else {
                startPoolSearch();
            }
        });
        right.add(poolButton);
        for (java.awt.Component c : right.getComponents()) {
            if (c instanceof JCheckBox cb) {
                cb.setOpaque(false);
                cb.setFocusable(false);
                cb.addActionListener(e -> poolChoicesChanged());
            }
        }
        poolScope.addActionListener(e -> {
            if (poolPrepared && !poolField.getText().isBlank()) {
                startPoolSearch();
            }
        });
        poolBar.add(right, BorderLayout.EAST);
    }

    /** Loads the remembered choices and the scope list. */
    private void preparePoolBar() {
        var st = app.lens().settings();
        poolPrepared = false;
        for (Map.Entry<ConstantPoolSearch.Kind, JCheckBox> e : poolKinds.entrySet()) {
            e.getValue().setSelected(st.poolKinds.contains(e.getKey().name()));
        }
        poolDecl.setSelected(st.poolDeclarations);
        poolRefs.setSelected(st.poolReferences);
        poolLibraries.setSelected(st.includeLibrariesInSearch);
        prepareScope(poolScope, null);
        poolPrepared = true;
    }

    private void poolChoicesChanged() {
        if (!poolPrepared) {
            return;
        }
        var st = app.lens().settings();
        st.poolKinds = new ArrayList<>();
        for (Map.Entry<ConstantPoolSearch.Kind, JCheckBox> e : poolKinds.entrySet()) {
            if (e.getValue().isSelected()) {
                st.poolKinds.add(e.getKey().name());
            }
        }
        st.poolDeclarations = poolDecl.isSelected();
        st.poolReferences = poolRefs.isSelected();
        app.lens().saveSettings();
        if (!poolField.getText().isBlank()) {
            startPoolSearch();
        }
    }

    /** Shows Search mode with {@code text} (searching at once when it is not blank). */
    public void searchPool(String text) {
        setMode("search");
        preparePoolBar();
        if (text != null && !text.isBlank()) {
            poolField.setText(text.strip());
            poolDebounce.stop();
            startPoolSearch();
        } else {
            SwingUtilities.invokeLater(poolField::requestFocusInWindow);
        }
    }

    /** Sets the kinds and limits, then searches (demo script): kinds like "TYPE,METHOD", limits "decl,refs". */
    public void searchPool(String text, String kinds, String limits) {
        searchPool(null);
        poolPrepared = false;
        if (kinds != null && !kinds.isBlank()) {
            for (Map.Entry<ConstantPoolSearch.Kind, JCheckBox> e : poolKinds.entrySet()) {
                e.getValue().setSelected(kinds.toUpperCase(java.util.Locale.ROOT).contains(e.getKey().name()));
            }
        }
        if (limits != null && !limits.isBlank()) {
            poolDecl.setSelected(limits.contains("decl"));
            poolRefs.setSelected(limits.contains("ref"));
        }
        poolPrepared = true;
        poolField.setText(text);
        poolDebounce.stop();
        startPoolSearch();
    }

    /** True while a Search runs (demo script). */
    public boolean isPoolSearching() {
        return poolSearching;
    }

    private void startPoolSearch() {
        summary.setToolTipText(null);
        String text = poolField.getText().strip();
        if (text.length() < 2 && !text.isEmpty() && !text.equals("*")) {
            return;
        }
        if (text.isEmpty()) {
            return;
        }
        java.util.EnumSet<ConstantPoolSearch.Kind> kinds = java.util.EnumSet.noneOf(ConstantPoolSearch.Kind.class);
        poolKinds.forEach((k, c) -> {
            if (c.isSelected()) {
                kinds.add(k);
            }
        });
        int gen = generation.incrementAndGet();
        setMode("search");
        poolQuery = text;
        poolHighlight = Searches.nameMarks(text, kinds);
        poolFiles = 0;
        poolDecls = 0;
        poolRefCount = 0;
        poolPending.clear();
        poolNodes.clear();
        highlight = "";
        root.removeAllChildren();
        model.reload();
        if (kinds.isEmpty() || !poolDecl.isSelected() && !poolRefs.isSelected()) {
            setSummary("Search ", text, " · pick at least one kind and Declarations or References");
            return;
        }
        ScopeItem si = (ScopeItem) poolScope.getSelectedItem();
        com.javalens.index.query.SearchOptions opts = new com.javalens.index.query.SearchOptions(ConstantPoolSearch.MAX_HITS,
                poolLibraries.isSelected(), si == null ? null : si.archive());
        boolean decl = poolDecl.isSelected();
        boolean refs = poolRefs.isSelected();
        poolSearching = true;
        poolButton.setText("Stop");
        poolProgress = "searching…";
        updatePoolSummary();
        poolDrain.start();
        ConstantPoolSearch.Sink poolSink = new ConstantPoolSearch.Sink() {
            @Override
            public void hits(IndexedArchive archive, List<ConstantPoolSearch.Hit> hits) {
                if (generation.get() == gen) {
                    poolPending.addAll(hits);
                }
            }

            @Override
            public void progress(int done, int total) {
                if (generation.get() == gen) {
                    poolProgress = "searching " + done + " / " + total + " archives…";
                }
            }
        };
        Thread t = new Thread(() -> {
            String end;
            try {
                java.util.function.BooleanSupplier stale = () -> generation.get() != gen;
                ConstantPoolSearch.Summary sm = ConstantPoolSearch.run(app.lens().workspace().index(), text, kinds, decl, refs, opts,
                        stale, poolSink);
                String note = "";
                // Nothing is named like that: it is probably text (a queue name, a key, a message),
                // so look in string constants rather than show an empty list.
                if (sm.files() == 0 && !sm.cancelled() && !kinds.contains(ConstantPoolSearch.Kind.STRING) && !stale.getAsBoolean()) {
                    long first = sm.millis();
                    sm = ConstantPoolSearch.run(app.lens().workspace().index(), text,
                            java.util.EnumSet.of(ConstantPoolSearch.Kind.STRING), true, true, opts, stale, poolSink);
                    sm = new ConstantPoolSearch.Summary(sm.files(), sm.declarations(), sm.references(), sm.truncated(),
                            sm.cancelled(), first + sm.millis());
                    if (sm.files() > 0) {
                        note = "nothing is named like that, so string constants containing it are shown · ";
                        java.util.regex.Pattern hl = Searches.nameMarks(text, java.util.EnumSet.of(ConstantPoolSearch.Kind.STRING));
                        SwingUtilities.invokeLater(() -> {
                            if (generation.get() == gen) {
                                poolHighlight = hl;
                            }
                        });
                    } else {
                        note = "nothing is named like that, and no string constant contains it · ";
                    }
                }
                end = note + (sm.cancelled() ? "stopped · " : "") + (sm.truncated() ? "first " + ConstantPoolSearch.MAX_HITS + " matches shown · " : "")
                        + fmtMillis(sm.millis());
            } catch (IllegalArgumentException ex) {
                end = ex.getMessage();
            } catch (RuntimeException ex) {
                end = "failed: " + ex;
            }
            String done = end;
            SwingUtilities.invokeLater(() -> {
                if (isLatest(gen)) {
                    do {
                        drainPool();
                    } while (!poolPending.isEmpty());
                    poolSearching = false;
                    poolDrain.stop();
                    poolButton.setText("Find");
                    poolProgress = done;
                    updatePoolSummary();
                    if (tree.getSelectionCount() == 0) {
                        selectFirstPoolRow();
                    }
                }
            });
        }, "javalens-search-pool");
        t.setDaemon(true);
        t.start();
    }

    private void updatePoolSummary() {
        setSummary("Search ", poolQuery, " · " + poolFiles + (poolFiles == 1 ? " matching file" : " matching files") + " · "
                + poolDecls + (poolDecls == 1 ? " declaration" : " declarations") + " · " + poolRefCount
                + (poolRefCount == 1 ? " reference" : " references") + " · " + poolProgress);
    }

    /** Moves streamed hits into the tree: [root ›] archive › package › file › match. */
    private void drainPool() {
        int n = 0;
        ConstantPoolSearch.Hit h;
        java.util.Set<DefaultMutableTreeNode> changed = new java.util.HashSet<>();
        boolean multiRoot = app.lens().workspace().roots().size() > 1;
        while (n < 4000 && (h = poolPending.poll()) != null) {
            n++;
            IndexedArchive ia = h.from().archive();
            DefaultMutableTreeNode parent = root;
            Archive top = ia.archive();
            while (top.parent() != null) {
                top = top.parent();
            }
            if (multiRoot && top != ia.archive()) {
                Archive rootArchive = top;
                parent = poolChild(parent, rootArchive, rootArchive.name(), () -> new TextGroup(rootArchive.name(),
                        Icons.forArchive(rootArchive.format()), null));
            }
            DefaultMutableTreeNode an = poolChild(parent, ia, ia.name(), () -> new TextGroup(ia.name(), Icons.forArchive(ia.archive().format()), null));
            boolean config = h.outerClass() == null; // named in web.xml, ejb-jar.xml, a services file…
            String fileKey = config ? h.from().entryPath() : h.outerClass();
            int slash = fileKey.lastIndexOf('/');
            String pkg = config ? (slash < 0 ? "(root)" : fileKey.substring(0, slash + 1))
                    : slash < 0 ? "(default package)" : fileKey.substring(0, slash).replace('/', '.');
            DefaultMutableTreeNode pn = poolChild(an, List.of(ia, pkg), pkg, () -> new TextGroup(pkg,
                    Icons.get(config ? "folder" : "package"), null));
            String cls = fileKey.substring(slash + 1);
            ConstantPoolSearch.Hit hit = h;
            boolean[] created = {false};
            DefaultMutableTreeNode fn = poolChild(pn, List.of(ia, fileKey), cls, () -> {
                created[0] = true;
                if (config) {
                    PoolFile pf = new PoolFile(cls, ia, null, null);
                    pf.entryPath = fileKey;
                    return pf;
                }
                Sym type = hit.from().enclosingType();
                while (type != null && type.parent() != null && type.parent().kind().isType()) {
                    type = type.parent();
                }
                return new PoolFile(cls, ia, hit.outerClass(), type);
            });
            PoolFile f = (PoolFile) fn.getUserObject();
            if (created[0]) {
                poolFiles++;
                for (DefaultMutableTreeNode g = pn; g != null && g != root; g = (DefaultMutableTreeNode) g.getParent()) {
                    if (g.getUserObject() instanceof TextGroup tg) {
                        tg.count++;
                        changed.add(g);
                    }
                }
            }
            if (h.declaration()) {
                f.declarations++;
                poolDecls++;
            } else {
                f.references++;
                poolRefCount++;
            }
            if (f.firstLine <= 0 && h.line() > 0) {
                f.firstLine = h.line();
            }
            PoolRow row = new PoolRow(h);
            // Declarations first, then references by line.
            int at = fn.getChildCount();
            while (at > 0) {
                PoolRow prev = (PoolRow) ((DefaultMutableTreeNode) fn.getChildAt(at - 1)).getUserObject();
                if (prev.hit.declaration() == h.declaration() ? prev.hit.line() <= h.line() : prev.hit.declaration()) {
                    break;
                }
                at--;
            }
            row.node = new DefaultMutableTreeNode(row, false);
            model.insertNodeInto(row.node, fn, at);
            changed.add(fn);
            if (f.snippetsRequested) {
                loadSnippet(row, generation.get());
            }
            if (created[0] && poolFiles <= 20) {
                TreePath tp = new TreePath(fn.getPath());
                tree.expandPath(tp.getParentPath());
                tree.expandPath(tp);
            }
        }
        for (DefaultMutableTreeNode c : changed) {
            if (c.getParent() != null) {
                model.nodeChanged(c);
            }
        }
        if (tree.getSelectionCount() == 0) {
            selectFirstPoolRow();
        }
        updatePoolSummary();
    }

    /** The child of {@code parent} for {@code key}, inserted in label order when new. */
    private DefaultMutableTreeNode poolChild(DefaultMutableTreeNode parent, Object key, String label, java.util.function.Supplier<Object> make) {
        Object k = parent == root ? key : List.of(System.identityHashCode(parent), key);
        DefaultMutableTreeNode n = poolNodes.get(k);
        if (n != null) {
            return n;
        }
        n = new DefaultMutableTreeNode(make.get());
        int at = 0;
        // Workspace roots keep their open order; everything else is alphabetical.
        while (at < parent.getChildCount() && compareNodes(labelOf(parent.getChildAt(at)), label, parent == root) < 0) {
            at++;
        }
        model.insertNodeInto(n, parent, at);
        poolNodes.put(k, n);
        return n;
    }

    private int compareNodes(String a, String b, boolean top) {
        if (top) {
            int ra = rootRank(a);
            int rb = rootRank(b);
            if (ra != rb) {
                return Integer.compare(ra, rb);
            }
        }
        return a.compareToIgnoreCase(b);
    }

    private int rootRank(String name) {
        List<Archive> roots = app.lens().workspace().roots();
        for (int i = 0; i < roots.size(); i++) {
            if (roots.get(i).name().equals(name)) {
                return i;
            }
        }
        return Integer.MAX_VALUE;
    }

    private static String labelOf(javax.swing.tree.TreeNode node) {
        Object u = ((DefaultMutableTreeNode) node).getUserObject();
        return u instanceof TextGroup g ? g.label : u instanceof PoolFile f ? f.label : String.valueOf(u);
    }

    private void selectFirstPoolRow() {
        for (int i = 0; i < tree.getRowCount(); i++) {
            Object u = ((DefaultMutableTreeNode) tree.getPathForRow(i).getLastPathComponent()).getUserObject();
            if (u instanceof PoolRow) {
                tree.setSelectionRow(i);
                return;
            }
        }
    }

    private void loadSnippets(DefaultMutableTreeNode fileNode, PoolFile f) {
        if (f.snippetsRequested) {
            return;
        }
        f.snippetsRequested = true;
        int gen = generation.get();
        for (int i = 0; i < fileNode.getChildCount(); i++) {
            if (((DefaultMutableTreeNode) fileNode.getChildAt(i)).getUserObject() instanceof PoolRow r) {
                loadSnippet(r, gen);
            }
        }
    }

    /** Decompiles the row's class (cached) and takes the matching line, as Find Usages rows do. */
    private void loadSnippet(PoolRow r, int gen) {
        ConstantPoolSearch.Hit h = r.hit;
        if (h.line() <= 0) {
            return;
        }
        com.javalens.index.RefKind kind = switch (h.kind()) {
            case METHOD -> h.declaration() ? com.javalens.index.RefKind.TYPE_REF : com.javalens.index.RefKind.CALL;
            case FIELD -> h.declaration() ? com.javalens.index.RefKind.TYPE_REF : com.javalens.index.RefKind.FIELD_READ;
            case CONSTRUCTOR -> h.declaration() ? com.javalens.index.RefKind.TYPE_REF : com.javalens.index.RefKind.NEW;
            case TYPE -> com.javalens.index.RefKind.TYPE_REF;
            case STRING -> null;
        };
        // TYPE_REF makes the snippet move to the nearest line that names the detail (a signature line).
        String detail = h.kind() == ConstantPoolSearch.Kind.TYPE ? h.owner() : h.name();
        Usage u = new Usage(h.from(), kind, h.line(), detail);
        app.lens().scheduler().submit(TaskScheduler.Priority.SEARCH, () -> app.lens().usages().withSnippet(u))
                .thenAccept(ul -> SwingUtilities.invokeLater(() -> {
                    if (generation.get() == gen) {
                        r.snippet = ul.snippet();
                        r.outputLine = ul.outputLine();
                        if (r.node != null && r.node.getParent() != null) {
                            model.nodeChanged(r.node); // re-measure: the snippet is wider than the placeholder
                        }
                    }
                }));
    }

    private void openPoolRow(PoolRow r) {
        ConstantPoolSearch.Hit h = r.hit;
        Archive a = h.from().archive().archive();
        if (h.outerClass() == null) {
            a.find(h.from().entryPath()).ifPresent(e -> {
                app.openEntryAtLine(e, h.line());
                highlightCurrent();
            });
            return;
        }
        if (r.outputLine > 0) {
            var entry = a.findClass(h.outerClass());
            if (entry.isPresent()) {
                app.openEntryAtLine(entry.get(), r.outputLine);
                highlightCurrent();
                return;
            }
        }
        app.openClassHighlighted(h.outerClass(), a, h.line(), poolHighlight);
    }

    private void openPoolFile(PoolFile f) {
        if (f.entryPath != null) {
            f.archive.archive().find(f.entryPath).ifPresent(e -> {
                app.openEntryAtLine(e, Math.max(1, f.firstLine));
                highlightCurrent();
            });
            return;
        }
        app.openClassHighlighted(f.outerClass, f.archive.archive(), f.firstLine, poolHighlight);
    }

    /** After opening at an output line: highlight the matches in the editor that opened. */
    private void highlightCurrent() {
        java.util.regex.Pattern p = poolHighlight;
        if (p != null) {
            SwingUtilities.invokeLater(() -> app.highlightInCurrentEditor(p));
        }
    }

    // ------------------------------------------------------------------ rendering

    private final class Renderer extends DefaultTreeCellRenderer {
        @Override
        public Component getTreeCellRendererComponent(JTree t, Object value, boolean sel, boolean exp, boolean leaf, int row,
                                                      boolean focus) {
            super.getTreeCellRendererComponent(t, value, sel, exp, leaf, row, false);
            Object u = ((DefaultMutableTreeNode) value).getUserObject();
            setFont(Theme.uiFont(Font.PLAIN, 14));
            setIconTextGap(8);
            setToolTipText(null);
            setForeground(Theme.p().text());
            String muted = Ui.hex(sel ? Theme.p().textMutedOnSelection() : Theme.p().textMuted());
            if (u instanceof ArchiveGroup a) {
                setIcon(Icons.get("jar"));
                setText("<html>" + Ui.html(a.name()) + " &nbsp;<font color='" + muted + "'>" + a.count()
                        + (a.count() == 1 ? " usage" : " usages") + "</font></html>");
            } else if (u instanceof ClassGroup c && c.type() == null) {
                // A configuration or text file: "web.xml  WEB-INF/" with its file-type icon.
                String path = c.label();
                int slash = path.lastIndexOf('/');
                setIcon(Icons.forFileName(path));
                setText("<html>" + Ui.html(path.substring(slash + 1)) + " &nbsp;<font color='" + muted + "'>"
                        + (slash > 0 ? Ui.html(path.substring(0, slash + 1)) + " · " : "") + c.count()
                        + (c.count() == 1 ? " usage" : " usages") + "</font></html>");
            } else if (u instanceof ClassGroup c) {
                setIcon(c.type() != null ? Icons.kind(c.type().kind(), c.type().flags()) : Icons.get("file"));
                setText("<html>" + Ui.html(c.label()) + (exp ? "" : " &nbsp;<font color='" + muted + "'>" + c.count()
                        + (c.count() == 1 ? " usage" : " usages") + "</font>") + "</html>");
            } else if (u instanceof TextGroup g) {
                setIcon(g.icon);
                String unit = g.entry == null ? (g.count == 1 ? " file" : " files") : (g.count == 1 ? " match" : " matches");
                setText("<html>" + Ui.html(g.label) + " &nbsp;<font color='" + muted + "'>" + g.count + unit + "</font></html>");
            } else if (u instanceof Row r) {
                setIcon(null);
                int line = r.outputLine > 0 ? r.outputLine : r.usage.line();
                String snippet = r.snippet == null ? Signatures.qualified(r.usage.from()) + " → " + r.usage.detail() : r.snippet;
                // The whole row in the code font (set on the label, not via <font face>, which
                // mis-measures highlighted runs), so line numbers line up in a column.
                setFont(Theme.codeFont().deriveFont(13f));
                setText("<html>" + lineNo(line, muted) + highlightSnippet(snippet) + "</html>");
            } else if (u instanceof TextRow tr) {
                setIcon(null);
                setFont(Theme.codeFont().deriveFont(13f));
                String no = tr.hit().line() > 0 ? lineNo(tr.hit().line(), muted)
                        : "<font color='" + muted + "'>&nbsp;&nbsp;&nbsp;&nbsp;·</font>&nbsp;&nbsp;"; // found in the class file only
                setText("<html>" + no + highlightRanges(tr.hit().text(), tr.hit().ranges()) + "</html>");
                setToolTipText(tr.hit().note());
            } else if (u instanceof PoolFile f) {
                setIcon(f.type != null ? Icons.kind(f.type.kind(), f.type.flags())
                        : f.entryPath != null ? Icons.forFileName(f.entryPath) : Icons.get("file"));
                setText("<html>" + Ui.html(f.label) + " &nbsp;<font color='" + muted + "'>" + f.badge() + "</font></html>");
            } else if (u instanceof PoolRow r) {
                setIcon(null);
                setFont(Theme.codeFont().deriveFont(13f));
                String verb = "<font color='" + muted + "'>" + Ui.html(r.verbText()) + "</font>";
                String body = r.snippet != null && !r.snippet.isEmpty() ? highlightPattern(r.snippet, poolHighlight) + " &nbsp;" + verb
                        : verb.replace(Ui.html(r.hit.name()), mark(Ui.html(r.hit.name())));
                setText("<html>" + lineNo(r.line(), muted) + body + "</html>");
            } else if (u instanceof Item i) {
                setIcon(i.icon());
                setText("<html>" + Ui.html(i.text()) + (i.muted() == null ? "" : " &nbsp;<font color='" + muted + "'>"
                        + Ui.html(i.muted()) + "</font>") + "</html>");
            }
            return this;
        }

        private String lineNo(int line, String muted) {
            return "<font color='" + muted + "'>" + String.format("%5d", line).replace(" ", "&nbsp;")
                    + "</font>&nbsp;&nbsp;";
        }

        private String mark(String escaped) {
            return "<font color='" + Ui.hex(Theme.p().matchFg()) + "' style='background-color:" + Ui.hex(Theme.p().matchBg())
                    + "'>" + escaped + "</font>";
        }

        private String highlightPattern(String s, java.util.regex.Pattern p) {
            if (p == null) {
                return Ui.html(s);
            }
            StringBuilder sb = new StringBuilder();
            java.util.regex.Matcher m = p.matcher(s);
            int pos = 0;
            while (m.find()) {
                if (m.end() == m.start()) {
                    continue;
                }
                sb.append(Ui.html(s.substring(pos, m.start()))).append(mark(Ui.html(m.group())));
                pos = m.end();
            }
            return sb.append(Ui.html(s.substring(pos))).toString();
        }

        private String highlightSnippet(String s) {
            String esc = Ui.html(s);
            if (highlight.isEmpty()) {
                return esc;
            }
            String h = Ui.html(highlight);
            return esc.replace(h, mark(h));
        }

        private String highlightRanges(String s, int[] ranges) {
            StringBuilder sb = new StringBuilder();
            int pos = 0;
            for (int i = 0; i + 1 < ranges.length; i += 2) {
                int a = Math.max(pos, ranges[i]);
                int b = Math.min(s.length(), ranges[i + 1]);
                if (a >= b) {
                    continue;
                }
                sb.append(Ui.html(s.substring(pos, a))).append(mark(Ui.html(s.substring(a, b))));
                pos = b;
            }
            sb.append(Ui.html(s.substring(pos)));
            return sb.toString();
        }
    }
}

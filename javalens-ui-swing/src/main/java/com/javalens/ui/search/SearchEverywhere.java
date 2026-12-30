package com.javalens.ui.search;

import com.formdev.flatlaf.FlatClientProperties;
import com.javalens.api.vfs.Archive;
import com.javalens.core.InstructionSearch;
import com.javalens.core.TaskScheduler;
import com.javalens.index.Signatures;
import com.javalens.index.IndexedArchive;
import com.javalens.index.Sym;
import com.javalens.index.SymbolKind;
import com.javalens.index.Usage;
import com.javalens.index.query.Query;
import com.javalens.index.query.SearchHit;
import com.javalens.index.query.SearchOptions;
import com.javalens.index.query.SearchResult;
import com.javalens.ui.App;
import com.javalens.ui.Ui;
import com.javalens.ui.common.platform.Messages;
import com.javalens.ui.icons.Icons;
import com.javalens.ui.theme.Theme;
import com.javalens.ui.util.ContextMenus;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.DefaultListModel;
import javax.swing.Icon;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.ListCellRenderer;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Point;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.Window;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Search Everywhere (Shift Shift): one box over classes, members, strings, resources, bytecode
 * and actions. Every keystroke cancels the previous query; results stream into grouped
 * sections with the matched characters highlighted.
 */
public final class SearchEverywhere extends JDialog {

    /** An application action listed in the Actions tab. */
    public record ActionItem(String name, String shortcut, Runnable run) {
    }

    private static final List<String> TABS = List.of("All", "Classes", "Members", "Usages", "Strings", "Resources", "Text",
            "Bytecode", "Actions");
    private static final int USAGES_IN_TAB = 300;
    private static final int PER_GROUP_IN_ALL = 8;

    private final App app;
    private final List<ActionItem> actions;
    private final JTextField field = new JTextField();
    private final JCheckBox libraries = new JCheckBox("Include libraries");
    private final DefaultListModel<Object> model = new DefaultListModel<>();
    private final JList<Object> list = new JList<>(model);
    private final JLabel status = new JLabel(" ");
    private final JComponent scopeChip;
    private final JComponent camelChip;
    private final Map<String, JToggleButton> tabButtons = new LinkedHashMap<>();
    private final AtomicReference<AtomicBoolean> running = new AtomicReference<>(new AtomicBoolean());
    private String tab = "All";
    /** Search only inside this workspace root (and what is nested in it); null searches every archive. */
    private Archive scope;
    private JPopupMenu scopeMenu;

    /** A section header ("MEMBERS"). */
    record Header(String title) {
    }

    /** An instruction match. */
    record InsnRow(InstructionSearch.Hit hit) {
    }

    /** A place that uses the searched class or member. */
    record UsageRow(Usage usage) {
    }

    /** A command row ("Show all 57 usages", "Find in decompiled sources"). */
    record CommandRow(String label, String hint, Runnable run) {
    }

    public SearchEverywhere(App app, List<ActionItem> actions) {
        super(app.frame(), false);
        this.app = app;
        this.actions = actions;
        setUndecorated(true);

        // An elevated, outlined surface above the black window; rounded by Windows 11 when shown.
        JPanel root = new JPanel(new BorderLayout());
        root.setBorder(Ui.outline());
        root.setBackground(Theme.p().elevated());

        // Tabs row: pill toggles
        JPanel tabsRow = new JPanel(new BorderLayout());
        tabsRow.setOpaque(false);
        tabsRow.setBorder(Ui.pad(10, 10, 8, 12));
        JPanel tabs = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
        tabs.setOpaque(false);
        ButtonGroup g = new ButtonGroup();
        for (String t : TABS) {
            JToggleButton b = new JToggleButton(t);
            b.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
            b.putClientProperty(FlatClientProperties.STYLE, "toolbar.selectedBackground: $List.selectionBackground; arc: 999");
            b.setFont(Theme.uiFont(Font.PLAIN, Theme.FONT_BODY));
            b.setFocusable(false);
            b.setMargin(new java.awt.Insets(4, 12, 4, 12));
            b.addActionListener(e -> setTab(t));
            g.add(b);
            tabs.add(b);
            tabButtons.put(t, b);
        }
        tabButtons.get("All").setSelected(true);
        tabsRow.add(tabs, BorderLayout.WEST);
        libraries.setSelected(app.lens().settings().includeLibrariesInSearch);
        libraries.setFont(Theme.uiFont(Font.PLAIN, Theme.FONT_BODY));
        libraries.setOpaque(false);
        libraries.setFocusable(false);
        libraries.addActionListener(e -> {
            app.lens().settings().includeLibrariesInSearch = libraries.isSelected();
            runQuery();
        });
        tabsRow.add(libraries, BorderLayout.EAST);

        // Search field with chips
        field.setFont(Theme.uiFont(Font.PLAIN, Theme.FONT_DIALOG));
        field.putClientProperty(FlatClientProperties.TEXT_FIELD_LEADING_ICON, Icons.get("search", Icons.STRIPE, Icons.Tone.MUTED));
        field.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Type a name, CamelCase abbreviation or ref: str: ann: insn: …");
        field.putClientProperty(FlatClientProperties.STYLE, "arc:10; margin:6,8,6,8; background: $Panel.background");
        scopeChip = Ui.pill("in: All archives", () -> Theme.p().text(), () -> Theme.p().pressed());
        ((JLabel) scopeChip).setIcon(Icons.get("chevron-down", 12, Icons.Tone.MUTED));
        ((JLabel) scopeChip).setHorizontalTextPosition(JLabel.LEFT);
        ((JLabel) scopeChip).setIconTextGap(4);
        scopeChip.setToolTipText("Choose which archive to search");
        scopeChip.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        scopeChip.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                showScopeMenu();
            }
        });
        camelChip = Ui.pill("CamelCase", () -> Theme.p().text(),
                () -> Theme.p().pressed());
        JPanel chips = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        chips.setOpaque(false);
        chips.add(scopeChip);
        chips.add(camelChip);
        field.putClientProperty(FlatClientProperties.TEXT_FIELD_TRAILING_COMPONENT, chips);
        JPanel fieldRow = new JPanel(new BorderLayout());
        fieldRow.setOpaque(false);
        fieldRow.setBorder(Ui.pad(0, 12, 10, 12));
        fieldRow.add(field, BorderLayout.CENTER);

        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        top.add(tabsRow, BorderLayout.NORTH);
        top.add(fieldRow, BorderLayout.SOUTH);
        root.add(top, BorderLayout.NORTH);

        list.setCellRenderer(new Renderer());
        list.setFocusable(false);
        list.setBackground(Theme.p().elevated());
        list.addMouseMotionListener(new java.awt.event.MouseMotionAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                int i = list.locationToIndex(e.getPoint());
                if (i >= 0 && !list.getCellBounds(i, i).contains(e.getPoint())) {
                    i = -1;
                }
                if (i != hoverIndex) {
                    hoverIndex = i;
                    list.repaint();
                }
            }
        });
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseExited(MouseEvent e) {
                hoverIndex = -1;
                list.repaint();
            }
        });
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e)) {
                    return;
                }
                int i = list.locationToIndex(e.getPoint());
                if (i >= 0 && !(model.get(i) instanceof Header) && list.getCellBounds(i, i).contains(e.getPoint())) {
                    list.setSelectedIndex(i);
                    openSelected(false);
                }
            }
        });
        ContextMenus.install(list, this::rowMenu);
        JScrollPane sp = new JScrollPane(list);
        sp.setBorder(Ui.topLine());
        sp.setPreferredSize(new Dimension(1040, 430));
        root.add(sp, BorderLayout.CENTER);

        JPanel footer = new JPanel(new BorderLayout());
        footer.setOpaque(false);
        footer.setBorder(BorderFactory.createCompoundBorder(Ui.topLine(), Ui.pad(7, 14, 7, 10)));
        status.setFont(Theme.uiFont(Font.PLAIN, Theme.FONT_CAPTION));
        status.setForeground(Theme.p().textMuted());
        footer.add(Ui.vcenter(status, java.awt.GridBagConstraints.WEST), BorderLayout.CENTER);
        JPanel hints = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        hints.setOpaque(false);
        hints.add(Ui.keyHint("Enter", "open"));
        hints.add(Ui.keyHint("Alt+F7", "find usages"));
        hints.add(Ui.keyHint("Ctrl+Enter", "open in split"));
        JLabel tryIt = Ui.muted("Try  ref:  str:  ann:  insn:");
        tryIt.setFont(Theme.uiFont(Font.PLAIN, 12));
        hints.add(tryIt);
        footer.add(hints, BorderLayout.EAST);
        root.add(footer, BorderLayout.SOUTH);
        setContentPane(root);
        Theme.onChange(() -> {
            // This dialog is usually hidden during a theme switch, so restyle it explicitly.
            javax.swing.SwingUtilities.updateComponentTreeUI(this);
            root.setBackground(Theme.p().elevated());
            list.setBackground(Theme.p().elevated());
            status.setForeground(Theme.p().textMuted());
        });

        field.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                runQuery();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                runQuery();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                runQuery();
            }
        });
        bind(KeyEvent.VK_DOWN, 0, () -> move(1));
        bind(KeyEvent.VK_UP, 0, () -> move(-1));
        bind(KeyEvent.VK_PAGE_DOWN, 0, () -> move(8));
        bind(KeyEvent.VK_PAGE_UP, 0, () -> move(-8));
        bind(KeyEvent.VK_ENTER, 0, () -> openSelected(false));
        bind(KeyEvent.VK_ENTER, KeyEvent.CTRL_DOWN_MASK, () -> {
            if (list.getSelectedValue() != null && !(list.getSelectedValue() instanceof Header)) {
                app.openNextInSplit();
                openSelected(false);
            }
        });
        bind(KeyEvent.VK_F7, KeyEvent.ALT_DOWN_MASK, () -> openSelected(true));
        bind(KeyEvent.VK_ESCAPE, 0, this::close);
        bind(KeyEvent.VK_TAB, 0, () -> cycleTab(1));
        bind(KeyEvent.VK_TAB, KeyEvent.SHIFT_DOWN_MASK, () -> cycleTab(-1));
        field.setFocusTraversalKeysEnabled(false);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowDeactivated(WindowEvent e) {
                // Popups (scope picker, row menu) may be separate windows owned by this dialog.
                Window other = e.getOppositeWindow();
                if (other != null && other.getOwner() == SearchEverywhere.this) {
                    return;
                }
                if (scopeMenu != null && scopeMenu.isVisible() || rowMenuOpen) {
                    return;
                }
                close();
            }
        });
        pack();
    }

    private void bind(int key, int mods, Runnable r) {
        String id = "se-" + key + "-" + mods;
        field.getInputMap().put(KeyStroke.getKeyStroke(key, mods), id);
        field.getActionMap().put(id, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                r.run();
            }
        });
    }

    /** Shows the popup centred near the top of the main window. */
    public void open(String startTab, String text) {
        setTab(startTab == null ? "All" : startTab);
        List<Archive> roots = app.lens().workspace().roots();
        if (scope != null && !roots.contains(scope)) {
            scope = null;
        }
        updateScopeChip();
        scopeChip.setVisible(!roots.isEmpty());
        if (text != null) {
            field.setText(text);
        }
        field.selectAll();
        Point p = app.frame().getLocationOnScreen();
        int x = p.x + (app.frame().getWidth() - getWidth()) / 2;
        int y = p.y + Math.max(60, app.frame().getHeight() / 9);
        setLocation(x, y);
        Ui.roundWindow(this);
        setVisible(true);
        field.requestFocusInWindow();
        runQuery();
    }

    private void close() {
        running.get().set(true);
        setVisible(false);
    }

    /** The archive searches are limited to, or null for every archive. */
    public Archive scope() {
        return scope;
    }

    /** Limits searches to {@code root} (a workspace root) or, with null, searches every archive. */
    public void setScope(Archive root) {
        scope = root;
        updateScopeChip();
        if (isVisible()) {
            runQuery();
        }
    }

    private void updateScopeChip() {
        ((JLabel) scopeChip).setText("in: " + (scope == null ? "All archives" : scope.name()));
        scopeChip.revalidate();
        scopeChip.repaint();
    }

    /** Opens the scope picker as a click on the chip does (demo script). */
    public void showScopePicker() {
        showScopeMenu();
    }

    /** The first {@code max} result rows as text (demo script). */
    public String describeRows(int max) {
        StringBuilder sb = new StringBuilder(model.size() + " rows");
        for (int i = 0; i < Math.min(max, model.size()); i++) {
            String t = String.valueOf(model.get(i));
            sb.append("\n    ").append(t.length() > 140 ? t.substring(0, 140) + "…" : t);
        }
        return sb.toString();
    }

    private void showScopeMenu() {
        JPopupMenu m = new JPopupMenu();
        ButtonGroup bg = new ButtonGroup();
        JRadioButtonMenuItem all = new JRadioButtonMenuItem("All archives", scope == null);
        all.addActionListener(e -> setScope(null));
        bg.add(all);
        m.add(all);
        List<Archive> roots = app.lens().workspace().roots();
        if (!roots.isEmpty()) {
            m.addSeparator();
        }
        for (Archive a : roots) {
            JRadioButtonMenuItem it = new JRadioButtonMenuItem(a.name(), Icons.forArchive(a.format()), a == scope);
            it.setToolTipText(a.location());
            it.addActionListener(e -> setScope(a));
            bg.add(it);
            m.add(it);
        }
        m.addPopupMenuListener(new javax.swing.event.PopupMenuListener() {
            @Override
            public void popupMenuWillBecomeVisible(javax.swing.event.PopupMenuEvent e) {
            }

            @Override
            public void popupMenuWillBecomeInvisible(javax.swing.event.PopupMenuEvent e) {
                SwingUtilities.invokeLater(field::requestFocusInWindow);
            }

            @Override
            public void popupMenuCanceled(javax.swing.event.PopupMenuEvent e) {
            }
        });
        scopeMenu = m;
        m.show(scopeChip, 0, scopeChip.getHeight() + 2);
    }

    private boolean rowMenuOpen;

    private JPopupMenu rowMenu() {
        Object o = list.getSelectedValue();
        if (o == null || o instanceof Header) {
            return null;
        }
        JPopupMenu m = new JPopupMenu();
        m.add(ContextMenus.item("Open", () -> openSelected(false)));
        Sym sym = o instanceof SearchHit h ? h.sym() : o instanceof UsageRow u ? u.usage().from() : null;
        if (sym != null && (sym.kind().isMember() || sym.kind().isType() || sym.kind().isLiteral())) {
            m.add(ContextMenus.item("Find Usages", () -> openSelected(true)));
        }
        if (o instanceof SearchHit h && h.sym().kind().isType()) {
            m.add(ContextMenus.item("Type Hierarchy", () -> {
                close();
                app.showTypeHierarchy(h.sym().owner());
            }));
        }
        String copy = copyText(o);
        if (copy != null) {
            m.addSeparator();
            m.add(ContextMenus.item("Copy", () -> java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new java.awt.datatransfer.StringSelection(copy), null)));
        }
        m.addPopupMenuListener(new javax.swing.event.PopupMenuListener() {
            @Override
            public void popupMenuWillBecomeVisible(javax.swing.event.PopupMenuEvent e) {
                rowMenuOpen = true;
            }

            @Override
            public void popupMenuWillBecomeInvisible(javax.swing.event.PopupMenuEvent e) {
                rowMenuOpen = false;
                SwingUtilities.invokeLater(field::requestFocusInWindow);
            }

            @Override
            public void popupMenuCanceled(javax.swing.event.PopupMenuEvent e) {
            }
        });
        return m;
    }

    private static String copyText(Object o) {
        if (o instanceof SearchHit h) {
            Sym s = h.sym();
            return s.kind().isType() ? com.javalens.index.Signatures.javaName(s.owner()) : s.kind().isMember()
                    ? com.javalens.index.Signatures.javaName(s.owner()) + "." + s.name() : s.name();
        }
        if (o instanceof UsageRow u) {
            return com.javalens.index.Signatures.qualified(u.usage().from());
        }
        if (o instanceof ActionItem a) {
            return a.name();
        }
        if (o instanceof InsnRow r) {
            return r.hit().insn();
        }
        return null;
    }

    private void setTab(String t) {
        tab = t;
        tabButtons.get(t).setSelected(true);
        runQuery();
    }

    private void cycleTab(int d) {
        int i = (TABS.indexOf(tab) + d + TABS.size()) % TABS.size();
        setTab(TABS.get(i));
    }

    private void move(int d) {
        int n = model.size();
        if (n == 0) {
            return;
        }
        int i = list.getSelectedIndex();
        int step = d > 0 ? 1 : -1;
        int target = i < 0 ? 0 : i + d;
        target = Math.max(0, Math.min(n - 1, target));
        while (target >= 0 && target < n && model.get(target) instanceof Header) {
            target += step;
        }
        if (target >= 0 && target < n) {
            list.setSelectedIndex(target);
            list.ensureIndexIsVisible(target);
        }
    }

    private Set<SymbolKind> kindsFor(String t) {
        return switch (t) {
            case "Classes" -> Query.TYPES;
            case "Members" -> EnumSet.of(SymbolKind.METHOD, SymbolKind.FIELD);
            case "Usages" -> {
                EnumSet<SymbolKind> k = EnumSet.copyOf(Query.TYPES);
                k.add(SymbolKind.METHOD);
                k.add(SymbolKind.FIELD);
                yield k;
            }
            case "Strings" -> EnumSet.of(SymbolKind.STRING, SymbolKind.NUMBER);
            case "Resources" -> Query.RESOURCES;
            default -> Query.DEFAULT_KINDS;
        };
    }

    private void runQuery() {
        AtomicBoolean cancel = new AtomicBoolean();
        running.getAndSet(cancel).set(true);
        String text = field.getText();
        camelChip.setVisible(looksCamel(text));
        String currentTab = tab;
        if (text.isBlank()) {
            model.clear();
            status.setText(currentTab.equals("Actions") ? actions.size() + " actions" : " ");
            if (currentTab.equals("Actions")) {
                showActions("");
            }
            return;
        }
        if (currentTab.equals("Actions")) {
            showActions(text);
            return;
        }
        boolean libs = libraries.isSelected();
        long t0 = System.nanoTime();
        SearchOptions scopeFilter = new SearchOptions(0, libs, scope);
        if (currentTab.equals("Bytecode") || text.startsWith("insn:")) {
            String pattern = text.startsWith("insn:") ? text.substring(5) : text;
            List<IndexedArchive> targets = app.lens().workspace().index().archives().stream().filter(scopeFilter::accepts).toList();
            app.lens().scheduler().submit(TaskScheduler.Priority.SEARCH, () -> InstructionSearch.search(
                            targets, pattern, libs, 200, cancel::get))
                    .whenComplete((hits, err) -> SwingUtilities.invokeLater(() -> {
                        if (cancel.get()) {
                            return;
                        }
                        if (err != null) {
                            failed(err);
                            return;
                        }
                        model.clear();
                        if (!hits.isEmpty()) {
                            model.addElement(new Header("INSTRUCTIONS"));
                        }
                        hits.forEach(h -> model.addElement(new InsnRow(h)));
                        finish(hits.size(), (System.nanoTime() - t0) / 1000);
                    }));
            return;
        }
        boolean literal = currentTab.equals("Strings") || currentTab.equals("Resources") || currentTab.equals("Text");
        Query query = literal ? Query.literal(text, kindsFor(currentTab)) : Query.parse(text, kindsFor(currentTab));
        int limit = currentTab.equals("All") || currentTab.equals("Text") ? 400 : 200;
        SearchOptions opts = new SearchOptions(limit, libs, scope);
        app.lens().scheduler().submit(TaskScheduler.Priority.SEARCH, () -> app.lens().workspace().index()
                        .search(query, opts, cancel::get))
                .whenComplete((r, err) -> SwingUtilities.invokeLater(() -> {
                    if (cancel.get()) {
                        return;
                    }
                    if (err != null) {
                        failed(err);
                        return;
                    }
                    if (currentTab.equals("Usages")) {
                        showUsagesOf(bestTarget(r, query), opts, cancel, USAGES_IN_TAB, t0);
                        return;
                    }
                    show(r, currentTab, text);
                    if (currentTab.equals("All")) {
                        Sym exact = exactType(r, query);
                        if (exact != null) {
                            appendUsages(exact, opts, cancel);
                        }
                    }
                }));
    }

    /** The class whose simple name equals the query, when the query names one class. */
    private static Sym exactType(SearchResult r, Query q) {
        if (q.special() != Query.Special.NONE || q.mode() != Query.Mode.TEXT || q.text().contains(" ")) {
            return null;
        }
        for (SearchHit h : r.hits()) {
            if (h.sym().kind().isType() && h.sym().name().equals(q.text())) {
                return h.sym();
            }
        }
        for (SearchHit h : r.hits()) {
            if (h.sym().kind().isType() && h.sym().name().equalsIgnoreCase(q.text())) {
                return h.sym();
            }
        }
        return null;
    }

    /** The symbol the Usages tab reports on: an exact class or member name first, else the top hit. */
    private static Sym bestTarget(SearchResult r, Query q) {
        Sym t = exactType(r, q);
        if (t != null) {
            return t;
        }
        for (SearchHit h : r.hits()) {
            if (h.sym().kind().isMember() && h.sym().name().equals(q.text())) {
                return h.sym();
            }
        }
        return r.hits().isEmpty() ? null : r.hits().get(0).sym();
    }

    private List<Usage> usagesIn(Sym target, SearchOptions opts, AtomicBoolean cancel) {
        List<Usage> all = app.lens().workspace().index().usages(target, cancel::get);
        List<Usage> out = new ArrayList<>(all.size());
        for (Usage u : all) {
            if (opts.accepts(u.from().archive())) {
                out.add(u);
            }
        }
        return out;
    }

    /** All tab: a USAGES group under the results when the query names exactly one class. */
    private void appendUsages(Sym type, SearchOptions opts, AtomicBoolean cancel) {
        app.lens().scheduler().submit(TaskScheduler.Priority.SEARCH, () -> usagesIn(type, opts, cancel))
                .whenComplete((usages, err) -> SwingUtilities.invokeLater(() -> {
                    if (cancel.get() || usages == null || usages.isEmpty()) {
                        return;
                    }
                    model.addElement(new Header("USAGES OF " + type.name() + " · " + usages.size()));
                    for (int i = 0; i < usages.size() && i < PER_GROUP_IN_ALL; i++) {
                        model.addElement(new UsageRow(usages.get(i)));
                    }
                    model.addElement(new CommandRow("Show all " + usages.size() + " usages of " + type.name(), "Find window",
                            () -> app.findUsages(type)));
                }));
    }

    /** Usages tab: every place that uses {@code target}. */
    private void showUsagesOf(Sym target, SearchOptions opts, AtomicBoolean cancel, int max, long t0) {
        model.clear();
        if (target == null) {
            finish(0, (System.nanoTime() - t0) / 1000);
            return;
        }
        status.setText("Finding usages of " + target.name() + " …");
        app.lens().scheduler().submit(TaskScheduler.Priority.SEARCH, () -> usagesIn(target, opts, cancel))
                .whenComplete((usages, err) -> SwingUtilities.invokeLater(() -> {
                    if (cancel.get()) {
                        return;
                    }
                    if (err != null) {
                        failed(err);
                        return;
                    }
                    model.clear();
                    String what = target.kind().isType() ? target.name() : Signatures.simpleTypeName(target.owner()) + "." + target.name();
                    model.addElement(new Header("USAGES OF " + what + " · " + usages.size()));
                    for (int i = 0; i < usages.size() && i < max; i++) {
                        model.addElement(new UsageRow(usages.get(i)));
                    }
                    if (usages.size() > max || !usages.isEmpty()) {
                        model.addElement(new CommandRow("Open all " + usages.size() + " usages in the Find window", "Alt+F7",
                                () -> app.findUsages(target)));
                    }
                    finish(usages.size(), (System.nanoTime() - t0) / 1000);
                }));
    }

    private void failed(Throwable error) {
        model.clear();
        status.setText("Failed: " + Messages.reason(error));
    }

    private static boolean looksCamel(String t) {
        for (int i = 1; i < t.length(); i++) {
            if (Character.isUpperCase(t.charAt(i)) && Character.isLowerCase(t.charAt(i - 1))) {
                return true;
            }
        }
        return false;
    }

    private void show(SearchResult r, String currentTab, String text) {
        model.clear();
        if (currentTab.equals("Text")) {
            Archive sc = scope;
            model.addElement(new CommandRow("Find \u201c" + text + "\u201d in decompiled sources and all files", "Ctrl+Shift+F",
                    () -> app.findInFiles(text, sc)));
            if (!r.hits().isEmpty()) {
                model.addElement(new Header("INDEXED MATCHES"));
            }
            r.hits().forEach(model::addElement);
            finish(r.total(), r.micros());
            return;
        }
        if (currentTab.equals("All")) {
            Map<String, List<SearchHit>> groups = new LinkedHashMap<>();
            for (String gname : List.of("MEMBERS", "CLASSES", "STRINGS", "RESOURCES")) {
                groups.put(gname, new ArrayList<>());
            }
            for (SearchHit h : r.hits()) {
                String gname = groupOf(h.sym().kind(), h);
                List<SearchHit> l = groups.get(gname);
                if (l.size() < PER_GROUP_IN_ALL) {
                    l.add(h);
                }
            }
            int shown = 0;
            for (Map.Entry<String, List<SearchHit>> e : groups.entrySet()) {
                if (!e.getValue().isEmpty()) {
                    model.addElement(new Header(e.getKey()));
                    e.getValue().forEach(model::addElement);
                    shown += e.getValue().size();
                }
            }
            addSearchPoolRow(text);
            finish(r.total() > r.hits().size() ? r.total() : shown, r.micros());
        } else {
            r.hits().forEach(model::addElement);
            if (currentTab.equals("Members") || currentTab.equals("Classes")) {
                addSearchPoolRow(text);
            }
            finish(r.total(), r.micros());
        }
    }

    /** Last row: every file declaring or referencing the name, as JD-GUI's Search lists them. */
    private void addSearchPoolRow(String text) {
        if (text.isBlank() || text.contains(":")) {
            return;
        }
        model.addElement(new CommandRow("Search declarations and references of \u201c" + text + "\u201d (all files)", "Ctrl+Shift+S",
                () -> app.searchPool(text)));
    }

    private static String groupOf(SymbolKind k, SearchHit h) {
        if (h.match() == SearchHit.MatchKind.REFERENCE || h.match() == SearchHit.MatchKind.ANNOTATED) {
            return "MEMBERS";
        }
        if (k.isType()) {
            return "CLASSES";
        }
        if (k.isMember()) {
            return "MEMBERS";
        }
        if (k.isLiteral()) {
            return "STRINGS";
        }
        return "RESOURCES";
    }

    private void finish(int total, long micros) {
        double ms = micros / 1000.0;
        String text = total + (total == 1 ? " result" : " results") + " · " + (ms < 10 ? String.format(Locale.ROOT, "%.1f", ms)
                : String.valueOf(Math.round(ms))) + " ms";
        if (app.lens().workspace().isIndexing()) {
            int[] p = app.lens().workspace().indexProgress();
            int pct = p[1] == 0 ? 0 : (int) (100L * p[0] / p[1]);
            text += " · indexing " + pct + "%, results may be incomplete";
        }
        status.setText(text);
        move(1);
        if (list.getSelectedIndex() < 0) {
            move(1);
        }
    }

    private void showActions(String text) {
        model.clear();
        String t = text.toLowerCase(Locale.ROOT);
        int n = 0;
        for (ActionItem a : actions) {
            if (t.isEmpty() || a.name().toLowerCase(Locale.ROOT).contains(t)
                    || com.javalens.index.query.CamelMatcher.match(text, a.name().replace(" ", "")) != null) {
                model.addElement(a);
                n++;
            }
        }
        status.setText(n + " actions");
        move(1);
    }

    private void openSelected(boolean usages) {
        Object o = list.getSelectedValue();
        if (o == null || o instanceof Header) {
            return;
        }
        close();
        if (o instanceof ActionItem a) {
            a.run().run();
        } else if (o instanceof CommandRow c) {
            c.run().run();
        } else if (o instanceof UsageRow ur) {
            Usage u = ur.usage();
            Sym from = u.from();
            if (usages) {
                app.findUsages(from);
            } else if (from.kind().isResource()) {
                from.archive().archive().find(from.entryPath()).ifPresent(e -> app.openEntryAtLine(e, u.line()));
            } else if (u.line() <= 0) {
                app.openSym(from);
            } else {
                Sym t = from.enclosingType();
                if (t != null) {
                    app.openClassAtOriginalLine(t.outerClass(), from.archive().archive(), u.line());
                }
            }
        } else if (o instanceof InsnRow ir) {
            InstructionSearch.Hit h = ir.hit();
            String outer = h.owner().contains("$") ? h.owner().substring(0, h.owner().indexOf('$')) : h.owner();
            app.openClassAtOriginalLine(outer, h.archive().archive(), h.line());
        } else if (o instanceof SearchHit h) {
            Sym s = h.sym();
            if (usages && (s.kind().isMember() || s.kind().isType() || s.kind().isLiteral())) {
                app.findUsages(s);
                return;
            }
            if (h.match() == SearchHit.MatchKind.REFERENCE || s.kind().isLiteral()) {
                Sym t = s.enclosingType();
                if (t != null) {
                    app.openClassAtOriginalLine(t.outerClass(), s.archive().archive(), h.line() > 0 ? h.line() : s.line());
                }
            } else if (s.kind() == SymbolKind.TEXT || s.kind() == SymbolKind.RESOURCE) {
                s.archive().archive().find(s.entryPath()).ifPresent(e -> app.openEntryAtLine(e, s.line()));
            } else {
                app.openSym(s);
            }
        }
    }

    // ------------------------------------------------------------------ rendering

    private int hoverIndex = -1;

    /** Rows: rounded selection and hover fills inset from the edges; 32 px tall. */
    private final class Renderer implements ListCellRenderer<Object> {
        private java.awt.Color fill;
        private final JPanel row = new JPanel(new BorderLayout()) {
            @Override
            protected void paintComponent(java.awt.Graphics g) {
                if (fill != null) {
                    java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
                    g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setColor(fill);
                    g2.fillRoundRect(6, 1, getWidth() - 12, getHeight() - 2, Theme.RADIUS_ROW * 2, Theme.RADIUS_ROW * 2);
                    g2.dispose();
                }
            }
        };
        private final JLabel left = new JLabel();
        private final JLabel right = new JLabel();
        private final JLabel header = new JLabel();

        Renderer() {
            row.setOpaque(false);
            row.add(left, BorderLayout.CENTER);
            row.add(right, BorderLayout.EAST);
            left.setIconTextGap(10);
            header.setBorder(Ui.pad(12, 18, 4, 16));
        }

        @Override
        public Component getListCellRendererComponent(JList<?> l, Object v, int index, boolean sel, boolean focus) {
            if (v instanceof Header h) {
                header.setText(h.title().toUpperCase(java.util.Locale.ROOT));
                header.setFont(Theme.uiSemibold(11));
                header.setForeground(Theme.p().textMuted());
                header.setOpaque(false);
                return header;
            }
            fill = sel ? Theme.p().selection() : index == hoverIndex ? Theme.p().hover() : null;
            row.setBorder(Ui.pad(0, 18, 0, 18));
            row.setPreferredSize(new Dimension(10, 32));
            left.setFont(Theme.uiFont(Font.PLAIN, Theme.FONT_BODY + 1));
            right.setFont(Theme.uiFont(Font.PLAIN, Theme.FONT_CAPTION));
            left.setForeground(Theme.p().text());
            right.setForeground(sel ? Theme.p().textMutedOnSelection() : Theme.p().textMuted());
            String muted = Ui.hex(sel ? Theme.p().textMutedOnSelection() : Theme.p().textMuted());
            if (v instanceof SearchHit h) {
                renderHit(h, muted);
            } else if (v instanceof InsnRow ir) {
                InstructionSearch.Hit h = ir.hit();
                left.setIcon(Icons.get("bytecode"));
                left.setText("<html><font face='JetBrains Mono'>" + Ui.html(h.insn()) + "</font> &nbsp;<font color='" + muted + "'>"
                        + Ui.html(Signatures.simpleTypeName(h.owner()) + "." + h.method()) + "</font></html>");
                right.setText(where(h.archive()) + (h.line() > 0 ? " · line " + h.line() : ""));
            } else if (v instanceof ActionItem a) {
                left.setIcon(Icons.get("run"));
                left.setText(a.name());
                right.setText(a.shortcut() == null ? "" : a.shortcut());
            } else if (v instanceof CommandRow c) {
                left.setIcon(Icons.get("search", Icons.STRIPE, Icons.Tone.ACTIVE));
                left.setText("<html><font color='" + Ui.hex(Theme.p().link()) + "'>" + Ui.html(c.label()) + "</font></html>");
                right.setText(c.hint() == null ? "" : c.hint());
            } else if (v instanceof UsageRow ur) {
                Usage u = ur.usage();
                Sym from = u.from();
                left.setIcon(Icons.kind(from.kind(), from.flags()));
                String where = from.kind().isType() ? from.name()
                        : Signatures.simpleTypeName(from.owner()) + "." + (from.kind() == SymbolKind.CONSTRUCTOR ? "<init>" : from.name());
                left.setText("<html><font color='" + Ui.hex(Theme.p().matchFg()) + "'>" + Ui.html(usageLabel(u)) + "</font> &nbsp;"
                        + Ui.html(where) + " &nbsp;<font color='" + muted + "'>"
                        + Ui.html(Signatures.packageName(from.owner() == null ? "" : from.owner())) + "</font></html>");
                right.setText(where(from.archive()) + (u.line() > 0 ? " · line " + u.line() : ""));
            }
            return row;
        }

        /** The archive's name, plus the workspace root it is in when several roots are open (the same jar may be in each). */
        private String where(com.javalens.index.IndexedArchive ia) {
            List<Archive> roots = app.lens().workspace().roots();
            if (roots.size() < 2) {
                return ia.name();
            }
            Archive top = ia.archive();
            while (top.parent() != null) {
                top = top.parent();
            }
            return top == ia.archive() ? ia.name() : ia.name() + " · " + top.name();
        }

        private String usageLabel(Usage u) {
            if (u.kind() == null) {
                return u.detail() == null ? "extends" : u.detail().startsWith("extends (") ? "extends (indirect)" : "extends";
            }
            return switch (u.kind()) {
                case NEW -> "new";
                case TYPE_REF -> "declared as";
                case TYPE_USE -> "cast / class literal";
                case CALL -> "call";
                case FIELD_READ -> "read";
                case FIELD_WRITE -> "write";
                case ANNOTATION -> "annotation";
                case CONFIG -> "config · " + u.detail();
            };
        }

        private void renderHit(SearchHit h, String muted) {
            Sym s = h.sym();
            Icon icon = Icons.kind(s.kind(), s.flags());
            String yellow = Ui.hex(Theme.p().matchFg());
            String name = highlight(s.name(), h.highlights(), yellow);
            String text;
            String rightText;
            switch (s.kind()) {
                case METHOD, CONSTRUCTOR -> {
                    String params = "(" + String.join(", ", Signatures.parameterTypes(s.desc())) + ")";
                    String ret = s.kind() == SymbolKind.METHOD ? " <font color='" + muted + "'>: " + Ui.html(Signatures.returnType(s.desc()))
                            + "</font>" : "";
                    text = name + Ui.html(params) + ret + " &nbsp;&nbsp;<font color='" + muted + "'>"
                            + Ui.html(Signatures.simpleTypeName(s.owner())) + "</font>";
                    rightText = where(s.archive());
                }
                case FIELD -> {
                    text = name + " <font color='" + muted + "'>: " + Ui.html(Signatures.returnType(s.desc())) + "</font> &nbsp;&nbsp;"
                            + "<font color='" + muted + "'>" + Ui.html(Signatures.simpleTypeName(s.owner())) + "</font>";
                    rightText = where(s.archive());
                }
                case CLASS, INTERFACE, ENUM, RECORD, ANNOTATION -> {
                    text = name + " &nbsp;&nbsp;<font color='" + muted + "'>" + Ui.html(Signatures.packageName(s.owner())) + "</font>";
                    rightText = where(s.archive());
                }
                case STRING, NUMBER -> {
                    String green = Ui.hex(Theme.p().synString());
                    String v = s.name().length() > 90 ? s.name().substring(0, 90) + "…" : s.name();
                    int[] hl = h.highlights();
                    text = "<font face='JetBrains Mono'><font color='" + green + "'>\"" + highlight(v, hl, yellow) + "\"</font></font>";
                    rightText = Signatures.simpleTypeName(s.owner()) + (s.line() > 0 ? " · line " + s.line() : "");
                }
                case TEXT -> {
                    text = "<font face='JetBrains Mono'>" + highlight(s.name(), h.highlights(), yellow) + "</font>";
                    String file = s.owner() == null ? "" : s.owner().substring(s.owner().lastIndexOf('/') + 1);
                    rightText = file + " · " + where(s.archive());
                }
                default -> {
                    text = name + " &nbsp;<font color='" + muted + "'>" + Ui.html(s.owner() == null ? "" : s.owner()) + "</font>";
                    rightText = where(s.archive());
                }
            }
            if (h.detail() != null) {
                text += " &nbsp;<font color='" + muted + "'>" + Ui.html(h.detail()) + (h.line() > 0 ? " · line " + h.line() : "")
                        + "</font>";
            }
            left.setIcon(icon);
            left.setText("<html>" + text + "</html>");
            right.setText(rightText);
        }

        private String highlight(String s, int[] positions, String color) {
            if (positions == null || positions.length == 0) {
                return Ui.html(s);
            }
            boolean[] mark = new boolean[s.length()];
            for (int p : positions) {
                if (p >= 0 && p < mark.length) {
                    mark[p] = true;
                }
            }
            StringBuilder sb = new StringBuilder();
            boolean on = false;
            for (int i = 0; i < s.length(); i++) {
                if (mark[i] != on) {
                    // Matched characters: match colour on the match background, readable on any row.
                    sb.append(mark[i] ? "<b><font color='" + color + "' style='background-color:" + Ui.hex(Theme.p().matchBg())
                            + "'>" : "</font></b>");
                    on = mark[i];
                }
                sb.append(Ui.html(String.valueOf(s.charAt(i))));
            }
            if (on) {
                sb.append("</font></b>");
            }
            return sb.toString();
        }
    }
}

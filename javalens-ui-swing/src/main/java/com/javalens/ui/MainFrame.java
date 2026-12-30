package com.javalens.ui;

import com.javalens.api.decompile.DecompilerEngine;
import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.Entry;
import com.javalens.api.vfs.EntryKind;
import com.javalens.core.ExportService;
import com.javalens.core.JavaLens;
import com.javalens.core.SourceDocument;
import com.javalens.core.TaskScheduler;
import com.javalens.core.WorkspaceListener;
import com.javalens.core.nav.Target;
import com.javalens.index.Signatures;
import com.javalens.index.Sym;
import com.javalens.index.SymbolKind;
import com.javalens.index.WorkspaceIndex;
import com.javalens.ui.common.editor.Members;
import com.javalens.ui.common.editor.Symbols;
import com.javalens.ui.compare.CompareView;
import com.javalens.ui.editor.ClassEditor;
import com.javalens.ui.editor.EditorArea;
import com.javalens.ui.editor.EditorTab;
import com.javalens.ui.editor.FindBar;
import com.javalens.ui.editor.ResourceEditor;
import com.javalens.ui.icons.Icons;
import com.javalens.ui.search.SearchEverywhere;
import com.javalens.ui.shell.MainToolbar;
import com.javalens.ui.shell.Popups;
import com.javalens.ui.shell.SettingsDialog;
import com.javalens.ui.shell.StatusBar;
import com.javalens.ui.shell.ToolWindowManager;
import com.javalens.ui.shell.ToolWindowManager.Anchor;
import com.javalens.ui.shell.WelcomePanel;
import com.javalens.ui.theme.Palette;
import com.javalens.ui.theme.Theme;
import com.javalens.ui.views.BookmarksView;
import com.javalens.ui.views.FindView;
import com.javalens.ui.views.HierarchyView;
import com.javalens.ui.views.LogView;
import com.javalens.ui.common.platform.NavigationHistory;
import com.javalens.ui.views.ProjectView;
import com.javalens.ui.views.SecurityView;
import com.javalens.ui.views.StringsView;
import com.javalens.ui.views.StructureView;

import javax.swing.AbstractAction;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.KeyStroke;
import javax.swing.ProgressMonitor;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.TransferHandler;
import java.awt.AWTEvent;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The IDE-style main window. Holds no decompiler or index logic: every action calls the
 * application services in {@link JavaLens}.
 */
public final class MainFrame extends JFrame implements App {

    /** A place in history: an entry and a line. */
    private record Location(Entry entry, int line) {
    }

    private final JavaLens lens;
    private final MainToolbar toolbar = new MainToolbar();
    private final StatusBar status = new StatusBar();
    private final WelcomePanel welcome;
    private final EditorArea editors;
    private final FindBar findBar;
    private final ToolWindowManager tools;
    private final ProjectView project;
    private final StructureView structure = new StructureView(this);
    private final FindView find;
    private final HierarchyView typeHierarchy;
    private final HierarchyView callHierarchy;
    private final StringsView strings;
    private final BookmarksView bookmarks;
    private final com.javalens.core.BookmarkStore bookmarkStore;
    /** One-shot: the next opened file goes to the other editor group. */
    private boolean splitNext;
    private final SecurityView security;
    private final LogView logView;
    private final SearchEverywhere searchEverywhere;
    private final CardLayout rootCards = new CardLayout();
    private final JPanel rootPanel = new JPanel(rootCards);
    private final JPanel compareHolder = new JPanel(new BorderLayout());
    private final NavigationHistory<Location> history = new NavigationHistory<>();
    private final Map<String, Runnable> actions = new LinkedHashMap<>();
    private final Map<String, String> actionNames = new LinkedHashMap<>();
    private final List<Entry> recentEntries = new ArrayList<>();
    private long lastShift;
    private boolean navigating;

    public MainFrame(JavaLens lens) {
        super("JavaLens");
        this.lens = lens;
        setIconImages(com.javalens.ui.theme.Branding.windowIcons());
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);

        welcome = new WelcomePanel(this::openDialog, this::browseJdk, this::openPath);
        welcome.setRecent(lens.settings().recentFiles);
        welcome.onRemoveRecent(p -> {
            lens.settings().recentFiles.remove(p.toString());
            lens.saveSettings();
            welcome.setRecent(lens.settings().recentFiles);
        });
        editors = new EditorArea(welcome);
        editors.setWrapTabs(lens.settings().wrapTabs);
        editors.setTabActions(new EditorArea.TabActions() {
            @Override
            public void copyPath(EditorTab t) {
                String path = EditorTab.key(t.entry());
                java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(path), null);
                status.setBreadcrumb("Copied " + path);
            }

            @Override
            public void selectInProject(EditorTab t) {
                tools.show("project");
                project.select(t.entry());
            }

            @Override
            public void splitRight(EditorTab t) {
                MainFrame.this.splitRight(t);
            }
        });
        findBar = new FindBar(() -> {
            EditorTab t = editors.current();
            return t == null ? null : t.activeView();
        }, lens.settings(), lens::saveSettings);
        JPanel editorWrap = new JPanel(new BorderLayout());
        editorWrap.add(findBar, BorderLayout.NORTH);
        editorWrap.add(editors, BorderLayout.CENTER);

        tools = new ToolWindowManager(editorWrap);
        project = new ProjectView(this);
        project.setExportAction(this::exportDialog);
        project.setFolderExportAction(this::saveFolderSources);
        find = new FindView(this);
        typeHierarchy = new HierarchyView(this, HierarchyView.Mode.TYPES);
        callHierarchy = new HierarchyView(this, HierarchyView.Mode.CALLS);
        strings = new StringsView(this);
        bookmarkStore = new com.javalens.core.BookmarkStore(lens.home().bookmarksFile());
        bookmarkStore.addListener(() -> Ui.edt(() -> editors.tabs().forEach(t -> {
            com.javalens.ui.editor.SourceView v = bookmarkView(t);
            if (v != null) {
                v.bookmarksChanged();
            }
        })));
        bookmarks = new BookmarksView(this, bookmarkStore, this::openBookmark);
        security = new SecurityView(this);
        logView = new LogView(this);

        Map<String, List<KeyStroke>> keys = Keymap.forPreset(lens.settings().keymap);
        tools.register("project", "Project", "project", Anchor.LEFT, project, ks(keys, "tw.project"))
                .headerRight().add(project.modeSwitch());
        tools.register("bookmarks", "Bookmarks", "bookmark", Anchor.LEFT, bookmarks, ks(keys, "tw.bookmarks"));
        tools.register("strings", "Strings", "strings", Anchor.LEFT, strings, ks(keys, "tw.strings"));
        tools.register("security", "Security scanner", "shield", Anchor.LEFT, security, ks(keys, "tw.security"));
        tools.register("find", "Find", "search", Anchor.BOTTOM, find, null).headerLeft().add(find.summaryLabel());
        tools.register("log", "Log", "log", Anchor.BOTTOM, logView, ks(keys, "tw.log"));
        tools.register("structure", "Structure", "structure", Anchor.RIGHT, structure, ks(keys, "tw.structure"));
        tools.register("typeHierarchy", "Type hierarchy", "hierarchy", Anchor.RIGHT, typeHierarchy, ks(keys, "typeHierarchy"));
        tools.register("callHierarchy", "Call hierarchy", "calls", Anchor.RIGHT, callHierarchy, ks(keys, "callHierarchy"));
        for (Anchor a : Anchor.values()) {
            Integer s = lens.settings().layout.get("tw." + a.name());
            if (s != null) {
                tools.setSize(a, s);
            }
        }
        tools.setSizeListener((a, s) -> lens.settings().layout.put("tw." + a.name(), s));
        tools.show("project");
        tools.show("structure");

        JPanel main = new JPanel(new BorderLayout());
        main.add(toolbar, BorderLayout.NORTH);
        main.add(tools, BorderLayout.CENTER);
        main.add(status, BorderLayout.SOUTH);
        rootPanel.add(main, "main");
        rootPanel.add(compareHolder, "compare");
        setContentPane(rootPanel);

        registerActions();
        searchEverywhere = new SearchEverywhere(this, actionItems(keys));
        wireToolbar();
        installKeymap(keys);
        installShiftShift();
        installDragAndDrop();
        wireEditors();
        wireWorkspace();

        getRootPane().putClientProperty(com.formdev.flatlaf.FlatClientProperties.FULL_WINDOW_CONTENT, true);
        java.awt.Rectangle usable = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        Integer w = lens.settings().layout.get("window.width");
        Integer h = lens.settings().layout.get("window.height");
        setSize(Math.min(w != null ? w : usable.width * 9 / 10, usable.width),
                Math.min(h != null ? h : usable.height * 9 / 10, usable.height));
        setLocationRelativeTo(null);
        Integer maximized = lens.settings().layout.get("window.maximized");
        if (maximized == null || maximized == 1) {
            setExtendedState(MAXIMIZED_BOTH);
        }
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                exit();
            }
        });
        Theme.onChange(() -> SwingUtilities.updateComponentTreeUI(searchEverywhere));
        updateEngineLabel();
    }

    private static KeyStroke ks(Map<String, List<KeyStroke>> keys, String id) {
        List<KeyStroke> l = keys.get(id);
        return l == null || l.isEmpty() ? null : l.get(0);
    }

    // ------------------------------------------------------------------ actions and keymap

    private void action(String id, String name, Runnable r) {
        actions.put(id, r);
        actionNames.put(id, name);
    }

    private void registerActions() {
        action("open", "Open File or Folder…", this::openDialog);
        action("openJdk", "Browse JDK Runtime", this::browseJdk);
        action("gotoClass", "Go to Class", () -> searchEverywhere("Classes", null));
        action("gotoFile", "Go to File / Resource", () -> searchEverywhere("Resources", null));
        action("gotoSymbol", "Go to Symbol", () -> searchEverywhere("Members", null));
        action("searchEverywhere", "Search Everywhere", () -> searchEverywhere("All", null));
        action("declaration", "Go to Declaration", () -> {
            if (editors.current() instanceof ResourceEditor re && re.textView() != null) {
                re.textView().openLinkAtCaret(); // .java sources, descriptors and logs: the link at the caret
            } else {
                withClassEditor(ClassEditor::goToDeclarationAtCaret);
            }
        });
        action("toggleSource", "Switch Original Source / Decompiled", this::toggleOriginalSource);
        action("usages", "Find Usages", this::findUsagesAtCaret);
        action("implementation", "Go to Implementation", this::implementationsAtCaret);
        action("structurePopup", "File Structure", this::fileStructurePopup);
        action("gotoLine", "Go to Line", this::gotoLine);
        action("find", "Find in Editor", () -> {
            EditorTab t = editors.current();
            findBar.open(t != null && t.textArea() != null ? t.textArea().getSelectedText() : null);
        });
        action("findInFiles", "Find in Files…", () -> {
            EditorTab t = editors.current();
            String sel = t != null && t.textArea() != null ? t.textArea().getSelectedText() : null;
            findInFiles(sel != null && !sel.isBlank() && !sel.contains("\n") ? sel : null, null);
        });
        action("searchPool", "Search Declarations and References…", () -> {
            EditorTab t = editors.current();
            String w = t != null && t.textArea() != null ? wordAt(t.textArea()) : null;
            searchPool(w);
        });
        action("copy", "Copy", () -> {
            EditorTab t = editors.current();
            if (t != null && t.textArea() != null) {
                t.textArea().copy();
            }
        });
        action("copyReference", "Copy Reference", () -> copyReference(true));
        action("quickInfo", "Quick Info", () -> withClassEditor(ClassEditor::showQuickInfoAtCaret));
        action("foldAll", "Collapse All Folds", () -> foldAll(true));
        action("unfoldAll", "Expand All Folds", () -> foldAll(false));
        action("copyQualifiedName", "Copy Qualified Name", () -> copyReference(false));
        action("splitRight", "Split Right", () -> splitRight(editors.current()));
        action("reopenClosedTab", "Reopen Closed Tab", this::reopenClosedTab);
        action("findNext", "Find Next", findBar::next);
        action("findPrev", "Find Previous", findBar::previous);
        action("recent", "Recent Files", this::recentPopup);
        action("back", "Back", this::goBack);
        action("forward", "Forward", this::goForward);
        action("switchEngine", "Switch Engine for This Class", () -> withClassEditor(ClassEditor::chooseEngine));
        action("lineNumbers", "Cycle Line Numbers (Original / Decompiled)", () ->
                ClassEditor.setLineNumberMode(com.javalens.ui.common.editor.EditorPrefs.nextLineNumberMode(
                        com.javalens.ui.editor.EditorPrefs.get().lineNumbers())));
        action("realign", "Align Code to Original Line Numbers", () -> withClassEditor(e -> toggleRealign(e.engineId())));
        action("toggleBytecode", "Toggle Source / Bytecode", () -> withClassEditor(ClassEditor::toggleSourceBytecode));
        action("typeHierarchy", "Type Hierarchy", this::typeHierarchyAtCaret);
        action("callHierarchy", "Call Hierarchy", this::callHierarchyAtCaret);
        action("compare", "Compare Engines", () -> withClassEditor(e -> {
            if (e.document() != null) {
                compare(e.document(), e.caretLine());
            }
        }));
        action("bookmark", "Toggle Bookmark", this::toggleBookmark);
        action("closeTab", "Close Tab", () -> {
            if (editors.current() != null) {
                editors.close(editors.current());
            }
        });
        action("closeAll", "Close All Tabs", editors::closeAll);
        action("pasteTrace", "Paste Stack Trace", () -> {
            tools.show("log");
            logView.pasteFromClipboard();
        });
        action("exportSources", "Export Sources…", () -> {
            List<Archive> roots = lens.workspace().roots();
            if (!roots.isEmpty()) {
                exportDialog(currentArchive().orElse(roots.get(0)));
            }
        });
        action("saveSource", "Save Source As…", this::saveSource);
        action("settings", "Settings…", this::openSettings);
        action("selectInProject", "Select Opened File in Project", () -> {
            EditorTab t = editors.current();
            if (t != null) {
                tools.show("project");
                project.select(t.entry());
            }
        });
        action("rebuildIndex", "Rebuild Indexes", () -> {
            try {
                lens.workspace().rebuildIndexes();
            } catch (java.io.IOException ex) {
                log("Rebuild failed: " + ex.getMessage());
            }
        });
        action("themeDark", "Theme: Dark", () -> setTheme(Palette.DARK));
        action("themeLight", "Theme: Light", () -> setTheme(Palette.LIGHT));
        action("themeHC", "Theme: High Contrast", () -> setTheme(Palette.HIGH_CONTRAST));
        action("tw.project", "Project", () -> tools.toggle("project"));
        action("tw.bookmarks", "Bookmarks", () -> tools.toggle("bookmarks"));
        action("tw.strings", "Strings", () -> {
            tools.toggle("strings");
            strings.reload();
        });
        action("tw.security", "Security Scanner", () -> tools.toggle("security"));
        action("tw.structure", "Structure", () -> tools.toggle("structure"));
        action("tw.log", "Log", () -> tools.toggle("log"));
        action("about", "About JavaLens", () -> JOptionPane.showMessageDialog(this, aboutPanel(), "About JavaLens",
                JOptionPane.PLAIN_MESSAGE, com.javalens.ui.theme.Branding.logoIcon(96)));
        action("memoryReport", "Memory Report", this::memoryReport);
        action("zoomIn", "Zoom In", () -> Theme.setEditorFontSize(Theme.editorFontSize() + 1));
        action("zoomOut", "Zoom Out", () -> Theme.setEditorFontSize(Theme.editorFontSize() - 1));
        action("zoomReset", "Reset Zoom", () -> Theme.setEditorFontSize(13));
        // Zoom from keys, Ctrl+wheel or Settings is saved shortly after the last change.
        javax.swing.Timer saveZoom = new javax.swing.Timer(500, e -> {
            if (lens.settings().editorFontSize != Theme.editorFontSize()) {
                lens.settings().editorFontSize = Theme.editorFontSize();
                lens.saveSettings();
            }
        });
        saveZoom.setRepeats(false);
        Theme.onEditorFont(saveZoom::restart);
        action("exit", "Exit", this::exit);
    }

    private List<SearchEverywhere.ActionItem> actionItems(Map<String, List<KeyStroke>> keys) {
        List<SearchEverywhere.ActionItem> out = new ArrayList<>();
        actions.forEach((id, r) -> out.add(new SearchEverywhere.ActionItem(actionNames.get(id), Keymap.first(keys, id), r)));
        return out;
    }

    private void installKeymap(Map<String, List<KeyStroke>> keys) {
        JComponent root = getRootPane();
        com.javalens.ui.editor.CodeArea.setAppShortcuts(keys.values().stream().flatMap(List::stream).toList());
        keys.forEach((id, strokes) -> {
            Runnable r = actions.get(id);
            if (r == null) {
                return;
            }
            for (KeyStroke k : strokes) {
                root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(k, id);
            }
            root.getActionMap().put(id, new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    r.run();
                }
            });
        });
    }

    /** Two Shift presses within 400 ms open Search Everywhere. */
    private void installShiftShift() {
        Toolkit.getDefaultToolkit().addAWTEventListener(e -> {
            KeyEvent ke = (KeyEvent) e;
            if (ke.getID() != KeyEvent.KEY_RELEASED) {
                if (ke.getID() == KeyEvent.KEY_PRESSED && ke.getKeyCode() != KeyEvent.VK_SHIFT) {
                    lastShift = 0;
                }
                return;
            }
            if (ke.getKeyCode() == KeyEvent.VK_SHIFT && ke.getModifiersEx() == 0) {
                long now = System.currentTimeMillis();
                if (now - lastShift < 400 && isActive()) {
                    lastShift = 0;
                    searchEverywhere("All", null);
                } else {
                    lastShift = now;
                }
            }
        }, AWTEvent.KEY_EVENT_MASK);
    }

    private void installDragAndDrop() {
        TransferHandler th = new TransferHandler() {
            @Override
            public boolean canImport(TransferSupport s) {
                return s.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
            }

            @Override
            @SuppressWarnings("unchecked")
            public boolean importData(TransferSupport s) {
                try {
                    List<File> files = (List<File>) s.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                    files.forEach(f -> openPath(f.toPath()));
                    return true;
                } catch (Exception ex) {
                    log("Drop failed: " + ex.getMessage());
                    return false;
                }
            }
        };
        getRootPane().setTransferHandler(th);
        welcome.setTransferHandler(th);
        editors.setTransferHandler(th);
        project.tree().setTransferHandler(th);
    }

    private void wireToolbar() {
        toolbar.onSearch(() -> searchEverywhere("All", null));
        toolbar.back.addActionListener(e -> goBack());
        toolbar.forward.addActionListener(e -> goForward());
        toolbar.theme.addActionListener(e -> setTheme(Theme.p().dark() ? Palette.LIGHT : Palette.DARK));
        toolbar.engine.addActionListener(e -> {
            JPopupMenu m = new JPopupMenu();
            javax.swing.ButtonGroup engines = new javax.swing.ButtonGroup();
            for (DecompilerEngine en : lens.engines().javaEngines()) {
                JMenuItem it = new javax.swing.JRadioButtonMenuItem(en.displayName() + " " + en.version(),
                        en.id().equals(lens.settings().engine));
                engines.add(it);
                it.addActionListener(a -> {
                    lens.settings().engine = en.id();
                    lens.saveSettings();
                    updateEngineLabel();
                    withClassEditor(ed -> ed.setEngine(en.id()));
                });
                m.add(it);
            }
            m.show(toolbar.engine, 0, toolbar.engine.getHeight());
        });
        toolbar.workspace.addActionListener(e -> {
            JPopupMenu m = new JPopupMenu();
            for (Archive a : lens.workspace().roots()) {
                JMenuItem it = new JMenuItem(a.name(), Icons.forArchive(a.format()));
                it.setToolTipText(a.location());
                it.addActionListener(x -> {
                    tools.show("project");
                    project.selectRoot(a);
                });
                m.add(it);
            }
            if (!lens.workspace().roots().isEmpty()) {
                m.addSeparator();
            }
            m.add(item("Open…", "open"));
            JMenu recent = new JMenu("Open Recent");
            recent.setIcon(Icons.get("history"));
            for (String f : lens.settings().recentFiles) {
                JMenuItem it = new JMenuItem(f, Icons.get(f.toLowerCase(java.util.Locale.ROOT).endsWith(".class") ? "file" : "jar"));
                it.addActionListener(x -> openPath(Path.of(f)));
                recent.add(it);
            }
            m.add(recent);
            for (Archive a : lens.workspace().roots()) {
                JMenuItem it = new JMenuItem("Close " + a.name(), Icons.get("close"));
                it.addActionListener(x -> lens.workspace().close(a));
                m.add(it);
            }
            m.show(toolbar.workspace, 0, toolbar.workspace.getHeight());
        });
        toolbar.menu.addActionListener(e -> mainMenu().show(toolbar.menu, 0, toolbar.menu.getHeight()));
        status.onCaretClick(() -> actions.get("gotoLine").run());
        status.onEngineClick(() -> toolbar.engine.doClick());
        status.onMemoryClick(() -> actions.get("memoryReport").run());
    }

    /** Menu icons per action id; actions without an entry get no icon. */
    private static final Map<String, String> MENU_ICONS = Map.ofEntries(
            Map.entry("open", "open"), Map.entry("openJdk", "globe"), Map.entry("saveSource", "export"),
            Map.entry("exportSources", "export"), Map.entry("closeTab", "close"), Map.entry("settings", "settings"),
            Map.entry("find", "search"), Map.entry("findInFiles", "search"), Map.entry("searchPool", "search"), Map.entry("bookmark", "bookmark"), Map.entry("pasteTrace", "paste"),
            Map.entry("searchEverywhere", "search"), Map.entry("gotoFile", "file"), Map.entry("recent", "history"),
            Map.entry("declaration", "link"), Map.entry("usages", "usages"), Map.entry("implementation", "hierarchy"),
            Map.entry("typeHierarchy", "hierarchy"), Map.entry("callHierarchy", "calls"),
            Map.entry("structurePopup", "structure"), Map.entry("back", "back"), Map.entry("forward", "forward"),
            Map.entry("selectInProject", "project"), Map.entry("toggleBytecode", "bytecode"),
            Map.entry("switchEngine", "engine"), Map.entry("compare", "compare"), Map.entry("tw.project", "project"),
            Map.entry("tw.bookmarks", "bookmark"), Map.entry("tw.strings", "strings"), Map.entry("tw.security", "shield"),
            Map.entry("tw.structure", "structure"), Map.entry("tw.log", "log"), Map.entry("rebuildIndex", "refresh"),
            Map.entry("memoryReport", "memory"), Map.entry("about", "info"), Map.entry("gotoLine", "list"),
            Map.entry("copy", "copy"), Map.entry("copyReference", "link"), Map.entry("copyQualifiedName", "code"),
            Map.entry("splitRight", "split"), Map.entry("reopenClosedTab", "history"), Map.entry("zoomIn", "plus"),
            Map.entry("zoomOut", "hide"));

    private JMenuItem item(String text, String actionId) {
        String icon = MENU_ICONS.get(actionId);
        JMenuItem it = new JMenuItem(text, icon == null ? null : Icons.get(icon));
        it.addActionListener(e -> actions.get(actionId).run());
        Map<String, List<KeyStroke>> keys = Keymap.forPreset(lens.settings().keymap);
        KeyStroke k = ks(keys, actionId);
        if (k != null) {
            it.setAccelerator(k);
        }
        return it;
    }

    private JPopupMenu mainMenu() {
        JPopupMenu m = new JPopupMenu();
        JMenu file = new JMenu("File");
        file.add(item("Open…", "open"));
        file.add(item("Browse JDK Runtime", "openJdk"));
        file.addSeparator();
        file.add(item("Save Source As…", "saveSource"));
        file.add(item("Export Sources…", "exportSources"));
        file.addSeparator();
        file.add(item("Close Tab", "closeTab"));
        file.add(item("Close All Tabs", "closeAll"));
        file.addSeparator();
        file.add(item("Settings…", "settings"));
        file.add(item("Exit", "exit"));
        JMenu edit = new JMenu("Edit");
        edit.add(item("Find in Editor", "find"));
        edit.add(item("Find in Files…", "findInFiles"));
        edit.add(item("Search Declarations and References…", "searchPool"));
        edit.add(item("Go to Line", "gotoLine"));
        edit.add(item("Toggle Bookmark", "bookmark"));
        edit.add(item("Paste Stack Trace", "pasteTrace"));
        JMenu nav = new JMenu("Navigate");
        nav.add(item("Search Everywhere (Shift Shift)", "searchEverywhere"));
        nav.add(item("Go to Class", "gotoClass"));
        nav.add(item("Go to Symbol", "gotoSymbol"));
        nav.add(item("Go to File", "gotoFile"));
        nav.add(item("Recent Files", "recent"));
        nav.addSeparator();
        nav.add(item("Declaration", "declaration"));
        nav.add(item("Find Usages", "usages"));
        nav.add(item("Implementation(s)", "implementation"));
        nav.add(item("Type Hierarchy", "typeHierarchy"));
        nav.add(item("Call Hierarchy", "callHierarchy"));
        nav.add(item("File Structure", "structurePopup"));
        nav.addSeparator();
        nav.add(item("Back", "back"));
        nav.add(item("Forward", "forward"));
        nav.add(item("Select in Project", "selectInProject"));
        JMenu view = new JMenu("View");
        view.add(item("Toggle Source / Bytecode", "toggleBytecode"));
        view.add(item("Switch Engine for This Class", "switchEngine"));
        view.add(item("Compare Engines", "compare"));
        view.addSeparator();
        view.add(item("Cycle Line Numbers (Original / Decompiled)", "lineNumbers"));
        view.add(item("Align Code to Original Line Numbers", "realign"));
        view.addSeparator();
        view.add(item("Quick Info", "quickInfo"));
        view.addSeparator();
        view.add(item("Collapse All Folds", "foldAll"));
        view.add(item("Expand All Folds", "unfoldAll"));
        view.add(item("Zoom In", "zoomIn"));
        view.add(item("Zoom Out", "zoomOut"));
        view.add(item("Reset Zoom", "zoomReset"));
        view.addSeparator();
        for (String tw : List.of("tw.project", "tw.bookmarks", "tw.strings", "tw.security", "tw.structure", "tw.log")) {
            view.add(item(actionNames.get(tw), tw));
        }
        view.addSeparator();
        javax.swing.ButtonGroup themes = new javax.swing.ButtonGroup();
        for (String[] th : new String[][]{{"Dark (Pure Black)", "themeDark", "dark"}, {"Light", "themeLight", "light"},
                {"High Contrast", "themeHC", "high-contrast"}}) {
            JMenuItem it = new javax.swing.JRadioButtonMenuItem("Theme: " + th[0], Theme.p().id().equals(th[2]));
            it.addActionListener(e -> actions.get(th[1]).run());
            themes.add(it);
            view.add(it);
        }
        JMenu tools = new JMenu("Tools");
        tools.add(item("Rebuild Indexes", "rebuildIndex"));
        tools.add(item("Security Scanner", "tw.security"));
        JMenu help = new JMenu("Help");
        help.add(item("Memory Report", "memoryReport"));
        help.add(item("About JavaLens", "about"));
        m.add(file);
        m.add(edit);
        m.add(nav);
        m.add(view);
        m.add(tools);
        m.add(help);
        return m;
    }

    // ------------------------------------------------------------------ wiring

    private void wireEditors() {
        editors.onSelection(t -> {
            if (t instanceof ClassEditor ce) {
                structure.show(ce);
            } else {
                structure.show(null);
            }
            status.setBreadcrumb(t == null ? " " : t.breadcrumb());
            trackActiveView();
            if (t != null && lens.settings().selectOpenedFile) {
                // Always select opened file: expand the Project tree to it and highlight it.
                project.select(t.entry());
            }
            if (t != null && !navigating) {
                markNavigation();
            }
        });
    }

    private final ClassEditor.Listener editorListener = new ClassEditor.Listener() {
        @Override
        public void caretMoved(ClassEditor editor, int sourceLine) {
            if (editors.current() == editor) {
                structure.caretMoved(sourceLine);
            }
        }

        @Override
        public void loaded(ClassEditor editor) {
            if (editors.current() == editor) {
                structure.show(editor);
                trackActiveView();
            }
            editors.refreshIcons();
        }

        @Override
        public void viewChanged(ClassEditor editor) {
            if (editors.current() == editor) {
                trackActiveView();
            }
        }
    };

    /** The source view in front, which the status bar (caret, selection) follows. */
    private com.javalens.ui.editor.SourceView activeView;
    private final com.javalens.ui.editor.SourceView.ViewListener caretStatus = new com.javalens.ui.editor.SourceView.ViewListener() {
        @Override
        public void caretChanged(int line, int column, int selectedChars, int selectedLines) {
            status.setCaret(line, column, selectedChars, selectedLines);
        }
    };

    private void trackActiveView() {
        EditorTab t = editors.current();
        com.javalens.ui.editor.SourceView v = t == null ? null : t.activeView();
        if (v != activeView) {
            if (activeView != null) {
                activeView.removeViewListener(caretStatus);
            }
            activeView = v;
            if (v != null) {
                v.addViewListener(caretStatus);
            }
        }
        findBar.retarget();
        if (v == null) {
            status.setCaret(0, 0, 0, 0);
        } else {
            int[] c = v.caretInfo();
            status.setCaret(c[0], c[1], c[2], c[3]);
        }
    }

    private void wireWorkspace() {
        lens.workspace().addListener(new WorkspaceListener() {
            @Override
            public void archivesChanged() {
                Ui.edt(() -> {
                    project.reload();
                    List<Archive> roots = lens.workspace().roots();
                    toolbar.workspace.setText(roots.isEmpty() ? "No workspace" : roots.get(0).name()
                            + (roots.size() > 1 ? " +" + (roots.size() - 1) : ""));
                    setTitle(roots.isEmpty() ? "JavaLens" : roots.get(0).name() + " – JavaLens");
                    welcome.setRecent(lens.settings().recentFiles);
                });
            }

            private long lastUpdate;

            @Override
            public void indexProgress(int done, int total, String current) {
                long now = System.currentTimeMillis();
                if (now - lastUpdate < 120 && done < total) {
                    return;
                }
                lastUpdate = now;
                Ui.edt(() -> status.setIndexing(current, total == 0 ? 0 : (int) (100L * done / total)));
            }

            @Override
            public void indexChanged(WorkspaceIndex index, boolean complete) {
                Ui.edt(() -> {
                    status.setIndexSize(index.classCount(), index.symbolCount());
                    if (complete) {
                        status.setIndexing(null, 0);
                    }
                    project.refresh();
                    editors.refreshIcons();
                    for (EditorTab t : editors.tabs()) {
                        if (t instanceof ClassEditor ce) {
                            ce.refreshHints();
                        }
                    }
                    if (tools.isVisible("strings")) {
                        strings.reload();
                    }
                });
            }

            @Override
            public void problem(String message, Throwable cause) {
                Ui.edt(() -> logView.append(message, false));
            }
        });
    }

    // ------------------------------------------------------------------ App

    @Override
    public JavaLens lens() {
        return lens;
    }

    @Override
    public JFrame frame() {
        return this;
    }

    @Override
    public String engine() {
        return lens.settings().engine;
    }

    @Override
    public void openEntry(Entry entry) {
        openEntryInternal(entry);
    }

    private EditorTab openEntryInternal(Entry entry) {
        if (entry.kind() == EntryKind.ARCHIVE || entry.isDirectory()) {
            tools.show("project");
            project.select(entry);
            return null;
        }
        Entry key = entry.kind() == EntryKind.CLASS ? lens.sources().outerEntry(entry) : entry;
        boolean inSplit = splitNext;
        splitNext = false;
        Optional<EditorTab> existing = inSplit ? editors.findInOtherGroup(key) : editors.find(key);
        EditorTab tab;
        if (existing.isPresent()) {
            tab = existing.get();
            editors.select(tab);
        } else {
            tab = entry.kind() == EntryKind.CLASS ? new ClassEditor(this, key, engine(), editorListener) : new ResourceEditor(this, key);
            if (inSplit) {
                editors.addToOtherGroup(tab);
            } else {
                editors.add(tab);
            }
            attachBookmarks(tab);
        }
        recentEntries.remove(key);
        recentEntries.add(0, key);
        if (recentEntries.size() > 30) {
            recentEntries.remove(recentEntries.size() - 1);
        }
        SwingUtilities.invokeLater(tab::focusEditor);
        return tab;
    }

    @Override
    public void openEntryAtLine(Entry entry, int line) {
        if (navigating) { // Back/Forward: history is already positioned
            EditorTab t = openEntryInternal(entry);
            if (t != null && line > 0) {
                t.goToLine(line);
            }
            return;
        }
        markNavigation(); // remember where the jump started
        EditorTab t = openQuietly(entry);
        if (t != null && line > 0) {
            t.goToLine(line);
        }
        SwingUtilities.invokeLater(this::markNavigation);
    }

    @Override
    public void openClassAtOriginalLine(String internalName, Archive context, int originalLine) {
        openClassHighlighted(internalName, context, originalLine, null);
    }

    @Override
    public void openClassHighlighted(String internalName, Archive context, int originalLine, java.util.regex.Pattern highlight) {
        markNavigation(); // remember where the jump started
        Archive ctx = context != null ? context : currentArchive().orElse(null);
        lens.scheduler().submit(TaskScheduler.Priority.NAVIGATE, () -> lens.workspace().findClass(internalName, ctx))
                .thenAccept(e -> SwingUtilities.invokeLater(() -> {
                    if (e.isEmpty()) {
                        log("Class not found in the workspace: " + Signatures.javaName(internalName));
                        return;
                    }
                    EditorTab t = openQuietly(e.get());
                    if (t instanceof ClassEditor ce && originalLine > 0) {
                        ce.goToOriginalLine(originalLine);
                    }
                    if (t instanceof ClassEditor ce && highlight != null) {
                        ce.highlightAll(highlight);
                    }
                    SwingUtilities.invokeLater(this::markNavigation);
                }));
    }

    @Override
    public void openNextInSplit() {
        splitNext = true;
    }

    /** Opens the same file in the other editor group at the same line (Split Right, Ctrl+\). */
    private void splitRight(EditorTab t) {
        if (t == null) {
            return;
        }
        int line = t.caretLine();
        splitNext = true;
        openEntryAtLine(t.entry(), line);
    }

    /** Reopens the most recently closed tab whose archive is still open (Ctrl+Shift+T). */
    private void reopenClosedTab() {
        EditorArea.ClosedTab c = editors.popClosed(e -> {
            Archive a = e.archive();
            while (a.parent() != null) {
                a = a.parent();
            }
            return lens.workspace().roots().contains(a);
        });
        if (c == null) {
            status.setBreadcrumb("No closed tab to reopen");
            return;
        }
        openEntryAtLine(c.entry(), c.line());
        if (c.pinned() && editors.current() != null) {
            editors.setPinned(editors.current(), true);
        }
    }

    @Override
    public void openSym(Sym sym) {
        markNavigation(); // in-file jumps are history too, not only tab switches
        if (sym.kind().isResource()) {
            sym.archive().archive().find(sym.entryPath()).ifPresent(e -> openEntryAtLine(e, sym.line()));
            return;
        }
        if (sym.kind().isLiteral()) {
            Sym t = sym.enclosingType();
            if (t != null) {
                openClassAtOriginalLine(t.outerClass(), sym.archive().archive(), sym.line());
            }
            return;
        }
        sym.archive().archive().find(sym.entryPath()).ifPresent(e -> {
            EditorTab t = openQuietly(e);
            if (t instanceof ClassEditor ce) {
                ce.goToTarget(Target.of(sym));
            }
            SwingUtilities.invokeLater(this::markNavigation);
        });
    }

    @Override
    public void openTargets(List<Target> targets, Component anchor) {
        if (targets.isEmpty()) {
            return;
        }
        if (targets.size() == 1) {
            openTarget(targets.get(0));
            return;
        }
        List<Popups.Item<Target>> items = new ArrayList<>();
        for (Target t : targets) {
            items.add(new Popups.Item<>(t.sym() != null ? Icons.kind(t.sym().kind(), t.sym().flags()) : Icons.kind(t.kind()),
                    t.sym() != null ? Signatures.qualified(t.sym()) : t.label(),
                    t.sym() != null ? t.sym().archive().name() : null, t));
        }
        Popups.choose(this, "Choose declaration", items, this::openTarget);
    }

    private void openTarget(Target t) {
        if (t.sym() != null) {
            openSym(t.sym());
            return;
        }
        markNavigation();
        Archive ctx = currentArchive().orElse(null);
        lens.scheduler().submit(TaskScheduler.Priority.NAVIGATE, () -> lens.workspace().findClass(t.internalName(), ctx))
                .thenAccept(e -> SwingUtilities.invokeLater(() -> {
                    if (e.isEmpty()) {
                        log("Not found: " + t.label());
                        return;
                    }
                    EditorTab tab = openQuietly(e.get());
                    if (tab instanceof ClassEditor ce) {
                        ce.goToTarget(t);
                    }
                    SwingUtilities.invokeLater(this::markNavigation);
                }));
    }

    @Override
    public void findUsages(Sym sym) {
        tools.show("find");
        find.showUsages(sym);
    }

    @Override
    public void findInFiles(String text, Archive scope) {
        tools.show("find");
        find.findInFiles(text, scope);
    }

    /**
     * From a .java source to its decompiled class, or from a class to its original source when
     * one is open (a sources jar, src/ in a WAR) or was downloaded.
     */
    void toggleOriginalSource() {
        if (editors.current() instanceof ResourceEditor re && re.javaDocument() != null) {
            re.showDecompiled();
        } else if (editors.current() instanceof ClassEditor ce) {
            ce.showOriginalSource();
        }
    }

    /**
     * Turns JD-GUI style realignment on or off for an engine: code is padded so that it sits on
     * its original line numbers. Open editors of that engine reload in place.
     */
    void toggleRealign(String engine) {
        java.util.List<String> on = lens.settings().realignEngines;
        boolean enable = !on.contains(engine);
        if (enable) {
            on.add(engine);
        } else {
            on.remove(engine);
        }
        lens.saveSettings();
        lens.usages().clear();
        for (EditorTab t : editors.tabs()) {
            if (t instanceof ClassEditor ce && ce.engineId().equals(engine)) {
                ce.reload();
            }
        }
        notify(enable ? "Code aligned to original line numbers (" + engine + ")" : "Original line alignment off (" + engine + ")");
    }

    @Override
    public void highlightInCurrentEditor(java.util.regex.Pattern p) {
        if (editors.current() instanceof ClassEditor ce) {
            ce.highlightAll(p);
        } else if (editors.current() instanceof ResourceEditor re) {
            re.whenLoaded(() -> {
                if (re.textView() != null) {
                    re.textView().markAll(p);
                }
            });
        }
    }

    @Override
    public void searchPool(String text) {
        tools.show("find");
        find.searchPool(text);
    }

    @Override
    public void showTypeHierarchy(String internalName) {
        tools.show("typeHierarchy");
        typeHierarchy.showType(internalName);
    }

    @Override
    public void showCallHierarchy(Sym method) {
        tools.show("callHierarchy");
        callHierarchy.showCalls(method);
    }

    @Override
    public void searchEverywhere(String tab, String text) {
        searchEverywhere.open(tab, text);
    }

    @Override
    public void compare(SourceDocument doc, int sourceLine) {
        CompareView v = new CompareView(this, doc, sourceLine, () -> {
            rootCards.show(rootPanel, "main");
            compareHolder.removeAll();
            EditorTab t = editors.current();
            if (t != null) {
                t.focusEditor();
            }
        });
        compareHolder.removeAll();
        compareHolder.add(v, BorderLayout.CENTER);
        rootCards.show(rootPanel, "compare");
        compareHolder.revalidate();
    }

    @Override
    public void log(String text) {
        logView.append(text, false);
    }

    @Override
    public void notify(String text) {
        log(text);
        com.javalens.ui.shell.Toast.show(getRootPane(), text);
    }

    /**
     * Opens or selects a tab for a jump without recording the tab's own caret line (usually line 1)
     * as a history stop; the caller records the jump target once the caret has moved there.
     */
    private EditorTab openQuietly(Entry e) {
        boolean was = navigating;
        navigating = true;
        try {
            return openEntryInternal(e);
        } finally {
            navigating = was;
        }
    }

    @Override
    public void markNavigation() {
        EditorTab t = editors.current();
        if (t == null) {
            return;
        }
        history.visit(new Location(t.entry(), t.caretLine()));
    }

    private void goBack() {
        EditorTab t = editors.current();
        if (t != null && history.current() != null) {
            history.moved(new Location(history.current().entry(), t.caretLine()));
        }
        go(history.back());
    }

    private void goForward() {
        go(history.forward());
    }

    private void go(Location l) {
        if (l == null) {
            return;
        }
        navigating = true;
        try {
            openEntryAtLine(l.entry(), l.line());
        } finally {
            navigating = false;
        }
    }

    // ------------------------------------------------------------------ commands

    /** Runs a registered action by id (menus, keymap and the demo script use the same ids). */
    @Override
    public void runAction(String id) {
        Runnable r = actions.get(id);
        if (r != null) {
            r.run();
        } else {
            log("Unknown action: " + id);
        }
    }

    /** Every registered action id (demo script). */
    public java.util.Set<String> actionIds() {
        return java.util.Collections.unmodifiableSet(actions.keySet());
    }

    /** Selected Project tree path, for diagnostics. */
    public String projectSelection() {
        var p = project.tree().getSelectionPath();
        return p == null ? "(none)" : p.toString();
    }

    public void closeSearchEverywhere() {
        searchEverywhere.setVisible(false);
    }

    /** The Search Everywhere popup (demo script). */
    SearchEverywhere searchEverywhereDialog() {
        return searchEverywhere;
    }

    /** The Find tool window (demo script). */
    FindView findView() {
        return find;
    }

    /** The selected editor tab, or null. */
    public EditorTab currentEditor() {
        return editors.current();
    }

    private Optional<Archive> currentArchive() {
        EditorTab t = editors.current();
        return t == null ? Optional.empty() : Optional.of(t.entry().archive());
    }

    private void withClassEditor(java.util.function.Consumer<ClassEditor> c) {
        if (editors.current() instanceof ClassEditor ce) {
            c.accept(ce);
        }
    }

    private static final String NO_SYMBOL = Symbols.NO_SYMBOL;

    private void findUsagesAtCaret() {
        if (!(editors.current() instanceof ClassEditor)) {
            notify("Find Usages works in a decompiled class");
            return;
        }
        withClassEditor(ce -> {
            Sym s = ce.symbolAtCaret();
            if (s != null) {
                findUsages(s);
            } else {
                notify(NO_SYMBOL);
            }
        });
    }

    private String typeOf(Sym s) {
        return Symbols.typeOf(lens.workspace().index(), s);
    }

    /** Implementations of a method, or sub types of a type (or of a field's type). */
    private void implementationsOf(Sym s, Component anchor) {
        List<Target> targets = Symbols.implementations(lens.workspace().index(), s);
        if (targets.isEmpty()) {
            notify("No implementations of " + Signatures.qualified(s));
            return;
        }
        openTargets(targets, anchor);
    }

    /** Help › About: product, developer, engines and runtime. */
    private javax.swing.JComponent aboutPanel() {
        javax.swing.JPanel p = new javax.swing.JPanel();
        p.setLayout(new javax.swing.BoxLayout(p, javax.swing.BoxLayout.Y_AXIS));
        p.setOpaque(false);
        // Generous right inset: text measured at the screen's scale must never clip at the dialog edge.
        p.setBorder(Ui.pad(0, Theme.SPACE_2, 0, Theme.SPACE_6));
        String engines = String.join(", ", lens.engines().all().stream().map(e -> e.displayName() + " " + e.version()).toList());
        p.add(Ui.label("JavaLens 0.1.0", Theme.uiSemibold(Theme.FONT_HERO), () -> Theme.p().text()));
        p.add(javax.swing.Box.createVerticalStrut(Theme.SPACE_1));
        p.add(Ui.label("Java decompiler and code browser", Theme.uiFont(java.awt.Font.PLAIN, Theme.FONT_BODY), () -> Theme.p().text()));
        p.add(javax.swing.Box.createVerticalStrut(Theme.SPACE_3));
        p.add(Ui.label("Developed by Rahul Raj", Theme.uiSemibold(Theme.FONT_BODY), () -> Theme.p().text()));
        p.add(javax.swing.Box.createVerticalStrut(Theme.SPACE_3));
        p.add(Ui.muted("Engines: " + engines));
        p.add(javax.swing.Box.createVerticalStrut(Theme.SPACE_1));
        p.add(Ui.muted("Java " + System.getProperty("java.version") + " · " + System.getProperty("java.vm.vendor", "")));
        return p;
    }

    /** Help › Memory Report: live heap, index structures, archive data and cache folders. */
    private void memoryReport() {
        status.setBreadcrumb("Measuring memory…");
        lens.scheduler().submit(TaskScheduler.Priority.NAVIGATE, () -> com.javalens.core.MemoryReport.build(lens, true))
                .whenComplete((text, err) -> SwingUtilities.invokeLater(() -> {
                    status.setBreadcrumb(" ");
                    javax.swing.JTextArea area = new javax.swing.JTextArea(err != null ? String.valueOf(err) : text);
                    area.setEditable(false);
                    area.setFont(com.javalens.ui.theme.Theme.codeFont());
                    area.setRows(28);
                    area.setColumns(100);
                    JOptionPane.showMessageDialog(this, new javax.swing.JScrollPane(area), "Memory Report",
                            JOptionPane.PLAIN_MESSAGE);
                }));
    }

    /** Ctrl+Alt+B: implementations of the method or sub types of the type at the caret. */
    private void implementationsAtCaret() {
        withClassEditor(ce -> {
            Sym s = ce.symbolAtCaret();
            if (s == null) {
                notify(NO_SYMBOL);
                return;
            }
            implementationsOf(s, ce);
        });
    }

    private void typeHierarchyAtCaret() {
        withClassEditor(ce -> {
            Sym s = ce.symbolAtCaret();
            String type = s == null ? (ce.document() == null ? null : ce.document().internalName()) : typeOf(s);
            if (type != null) {
                showTypeHierarchy(type);
            } else {
                notify("The class is still loading");
            }
        });
    }

    private void callHierarchyAtCaret() {
        withClassEditor(ce -> {
            Sym s = ce.symbolAtCaret();
            if (s != null && s.kind().isMethod()) {
                showCallHierarchy(s);
            } else {
                notify("Put the caret on a method name for the call hierarchy");
            }
        });
    }

    private void fileStructurePopup() {
        withClassEditor(ce -> {
            List<Popups.Item<Integer>> items = new ArrayList<>();
            for (Members.Line m : ce.members()) {
                Sym s = m.sym();
                items.add(new Popups.Item<>(Icons.kind(s.kind(), s.flags()),
                        s.kind().isType() ? s.name() : Signatures.nameWithParams(s), Signatures.typeSuffix(s), m.line()));
            }
            Popups.choose(this, "Structure of " + ce.title(), items, line -> {
                markNavigation();
                ce.goToLine(line);
                markNavigation();
            });
        });
    }

    private void recentPopup() {
        List<Popups.Item<Entry>> items = new ArrayList<>();
        for (Entry e : recentEntries) {
            items.add(new Popups.Item<>(Icons.forEntry(e), e.name().replace(".class", ""), e.archive().name(), e));
        }
        Popups.choose(this, "Recent Files", items, this::openEntry);
    }

    private void gotoLine() {
        EditorTab t = editors.current();
        if (t == null) {
            return;
        }
        if (t.activeView() != null) {
            com.javalens.ui.shell.GoToLinePopup.show(this, editors, t.activeView(), this::markNavigation);
            return;
        }
        String s = JOptionPane.showInputDialog(this, "Line:", "Go to Line", JOptionPane.PLAIN_MESSAGE);
        if (s != null) {
            try {
                markNavigation();
                t.goToLine(Integer.parseInt(s.strip().split(":")[0]));
                markNavigation();
            } catch (NumberFormatException ignored) {
                // not a number
            }
        }
    }

    private void toggleBookmark() {
        EditorTab t = editors.current();
        if (t == null || t.textArea() == null) {
            return;
        }
        toggleBookmarkAt(t, t.caretLine());
    }

    /** Adds or removes the bookmark on a source line of an editor (F11, gutter click). */
    private void toggleBookmarkAt(EditorTab t, int line) {
        String text = "";
        com.javalens.ui.editor.SourceView v = bookmarkView(t);
        if (v != null && line >= 1 && line <= v.sourceLineCount()) {
            int s = v.sourceLineStart(line);
            int e = line < v.sourceLineCount() ? v.sourceLineStart(line + 1) - 1 : v.source().length();
            text = v.source().substring(s, Math.max(s, e));
        }
        boolean added = bookmarkStore.toggle(EditorTab.key(t.entry()), t.title(), line, text);
        status.setBreadcrumb((added ? "Bookmark added: " : "Bookmark removed: ") + t.title() + ":" + line);
    }

    /** The view whose gutter shows an editor's bookmarks (the source, not the bytecode). */
    private static com.javalens.ui.editor.SourceView bookmarkView(EditorTab t) {
        if (t instanceof ClassEditor ce) {
            return ce.sourceView();
        }
        if (t instanceof com.javalens.ui.editor.ResourceEditor re) {
            return re.textView();
        }
        return null;
    }

    private void attachBookmarks(EditorTab t) {
        if (t instanceof ResourceEditor re && re.textView() == null) {
            re.whenLoaded(() -> {
                if (re.textView() != null) {
                    attachBookmarks(re);
                }
            });
            return;
        }
        com.javalens.ui.editor.SourceView v = bookmarkView(t);
        if (v != null) {
            String key = EditorTab.key(t.entry());
            v.setBookmarks(line -> bookmarkStore.contains(key, line), line -> toggleBookmarkAt(t, line));
        }
    }

    /** Opens a saved bookmark: finds its archive among the open ones, then the entry. */
    private void openBookmark(String key, int line) {
        int sep = key.lastIndexOf("!/");
        if (sep < 0) {
            return;
        }
        String location = key.substring(0, sep);
        String path = key.substring(sep + 2);
        for (com.javalens.index.IndexedArchive ia : lens.workspace().index().archives()) {
            if (ia.archive().location().equals(location)) {
                Optional<Entry> e = ia.archive().find(path);
                if (e.isPresent()) {
                    openEntryAtLine(e.get(), line);
                    return;
                }
            }
        }
        status.setBreadcrumb("Open " + location.substring(location.lastIndexOf(java.io.File.separatorChar) + 1)
                + " to use this bookmark");
    }

    private void openDialog() {
        JFileChooser fc = new JFileChooser(com.javalens.ui.common.platform.OpenFilters.startFolder(lens.settings().recentFiles));
        fc.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
        fc.setMultiSelectionEnabled(true);
        fc.setDialogTitle("Open archive, class, source, log or folder");
        OpenFilters.install(fc);
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            for (File f : fc.getSelectedFiles()) {
                openPath(f.toPath());
            }
        }
    }

    /** Opens a file or folder in the workspace. */
    public void openPath(Path p) {
        lens.workspace().open(p).whenComplete((a, err) -> Ui.edt(() -> {
            if (err != null) {
                Throwable c = err.getCause() != null ? err.getCause() : err;
                log("Cannot open " + p + ": " + c.getMessage());
                JOptionPane.showMessageDialog(this, "Cannot open " + p.getFileName() + ":\n" + c.getMessage(), "Open",
                        JOptionPane.ERROR_MESSAGE);
            } else if (a.format() == com.javalens.api.vfs.ArchiveFormat.FILE) {
                // A .java source, a log, an XML file…: show it straight away, as JD-GUI does.
                a.allEntries().stream().filter(e -> !e.isDirectory()).findFirst().ifPresent(this::openEntry);
                status.setBreadcrumb(a.name() + " opened");
            } else {
                tools.show("project");
                status.setBreadcrumb(a.name() + " opened (" + a.format().label() + ")");
            }
        }));
    }

    private void browseJdk() {
        lens.settings().showJdkRuntime = true;
        if (lens.workspace().roots().isEmpty()) {
            Path home = Path.of(System.getProperty("java.home"));
            openPath(home);
        } else {
            project.reload();
            tools.show("project");
        }
    }

    private void saveSource() {
        EditorTab t = editors.current();
        if (!(t instanceof ClassEditor ce) || ce.document() == null) {
            return;
        }
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File(ce.document().simpleName() + ".java"));
        if (fc.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            try {
                java.nio.file.Files.writeString(fc.getSelectedFile().toPath(),
                        ExportService.format(ce.document(), lens.export().savedOptions()));
                status.setBreadcrumb("Saved " + fc.getSelectedFile());
            } catch (java.io.IOException ex) {
                JOptionPane.showMessageDialog(this, ex.getMessage(), "Save", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    /** Save Sources of a package or folder from the Project tree: a ZIP or a folder, in the background. */
    void saveFolderSources(Archive archive, Entry folder) {
        String name = folder.path().isEmpty() ? archive.name() : folder.path().substring(folder.path().lastIndexOf('/') + 1);
        exportDialog(archive, folder, name);
    }

    private void exportDialog(Archive archive) {
        exportDialog(archive, null, archive.name());
    }

    private void exportDialog(Archive archive, Entry folder, String what) {
        JComboBox<ExportService.Layout> layout = new JComboBox<>(ExportService.Layout.values());
        layout.setSelectedItem(folder == null ? ExportService.Layout.GRADLE : ExportService.Layout.SOURCES_ONLY);
        JPanel p = new JPanel(new BorderLayout(8, 8));
        p.add(new JLabel("<html>Save decompiled sources of <b>" + Ui.html(what) + "</b>"
                + (folder == null ? "" : " <font color='" + Ui.hex(Theme.p().textMuted()) + "'>(" + Ui.html(folder.path()) + ")</font>")
                + ".<br>Choose a folder, or type a name ending in .zip.</html>"), BorderLayout.NORTH);
        JPanel row = new JPanel(new BorderLayout(8, 0));
        row.add(new JLabel("Layout"), BorderLayout.WEST);
        row.add(layout, BorderLayout.CENTER);
        javax.swing.JCheckBox lines = new javax.swing.JCheckBox("Write original line numbers  /* 42 */",
                lens.settings().saveOriginalLineNumbers);
        javax.swing.JCheckBox meta = new javax.swing.JCheckBox("Write a header: location, Java version, engine",
                lens.settings().saveMetadataHeader);
        JPanel opts = new JPanel();
        opts.setLayout(new javax.swing.BoxLayout(opts, javax.swing.BoxLayout.Y_AXIS));
        opts.add(lines);
        opts.add(meta);
        JPanel center = new JPanel(new BorderLayout(0, 8));
        center.add(row, BorderLayout.NORTH);
        center.add(opts, BorderLayout.CENTER);
        p.add(center, BorderLayout.CENTER);
        if (JOptionPane.showConfirmDialog(this, p, folder == null ? "Export Sources" : "Save Sources", JOptionPane.OK_CANCEL_OPTION)
                != JOptionPane.OK_OPTION) {
            return;
        }
        lens.settings().saveOriginalLineNumbers = lines.isSelected();
        lens.settings().saveMetadataHeader = meta.isSelected();
        lens.saveSettings();
        ExportService.SourceOptions options = lens.export().savedOptions();
        JFileChooser fc = new JFileChooser();
        fc.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
        fc.setSelectedFile(new File(what.replaceAll("\\.[a-z]+$", "") + "-sources.zip"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path target = fc.getSelectedFile().toPath();
        ProgressMonitor pm = new ProgressMonitor(this, "Saving sources of " + what, "", 0, 100);
        pm.setMillisToDecideToPopup(200);
        lens.scheduler().submit(TaskScheduler.Priority.NAVIGATE, () -> lens.export().exportArchive(archive, target,
                        (ExportService.Layout) layout.getSelectedItem(), folder, options, (d, t, c) -> SwingUtilities.invokeLater(() -> {
                            pm.setMaximum(t);
                            pm.setProgress(d);
                            pm.setNote(c);
                        }), pm::isCanceled))
                .whenComplete((r, err) -> SwingUtilities.invokeLater(() -> {
                    pm.close();
                    if (err != null) {
                        log("Export failed: " + err.getMessage());
                    } else {
                        log("Exported " + r.classes() + " classes and " + r.resources() + " resources to " + target + " in "
                                + r.millis() + " ms" + (r.failures() > 0 ? " (" + r.failures() + " problems)" : ""));
                        tools.show("log");
                    }
                }));
    }

    private void openSettings() {
        openSettings(null);
    }

    /** Opens the editor context menu at the caret (demo script). */
    void editorMenuAtCaret() {
        EditorTab t = editors.current();
        if (t != null && t.textArea() != null) {
            try {
                java.awt.Rectangle r = t.textArea().modelToView2D(t.textArea().getCaretPosition()).getBounds();
                showEditorMenu(t.textArea(), r.x, r.y + r.height, null);
            } catch (javax.swing.text.BadLocationException ignored) {
                // no caret
            }
        }
    }

    /** Scrolls the active editor by {@code lines} (demo script). */
    void scrollEditor(int lines) {
        EditorTab t = editors.current();
        com.javalens.ui.editor.SourceView v = t == null ? null : t.activeView();
        if (v != null) {
            java.awt.Point p = v.scrollPane().getViewport().getViewPosition();
            v.scrollPane().getViewport().setViewPosition(new java.awt.Point(p.x, Math.max(0, p.y + lines * v.area().getLineHeight())));
        }
    }

    /** Collapses or expands all folds in the active editor (demo script and View menu). */
    void foldAll(boolean collapse) {
        EditorTab t = editors.current();
        com.javalens.ui.editor.SourceView v = t == null ? null : t.activeView();
        if (v != null) {
            v.foldAll(collapse);
        }
    }

    private void copyReference(boolean reference) {
        EditorTab t = editors.current();
        String text = t instanceof ClassEditor ce ? ce.referenceAtCaret(reference) : t == null ? null : EditorTab.key(t.entry());
        if (text != null) {
            java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(text), null);
            status.setBreadcrumb("Copied " + text);
        }
    }

    @Override
    public void showEditorMenu(java.awt.Component invoker, int x, int y, com.javalens.ui.editor.SourceView.Hint hint) {
        JPopupMenu m = editorMenu(invoker, hint);
        if (m != null) {
            lastEditorMenu = m;
            m.show(invoker, x, y);
        }
    }

    /** The last editor menu shown (demo script). */
    private JPopupMenu lastEditorMenu;

    JPopupMenu lastEditorMenu() {
        return lastEditorMenu;
    }

    /**
     * The right-click menu for the editor holding {@code invoker}: that editor becomes the active
     * one, the symbol under the caret is resolved once, and items that cannot apply are disabled.
     */
    JPopupMenu editorMenu(java.awt.Component invoker, com.javalens.ui.editor.SourceView.Hint hint) {
        EditorTab tab = null;
        com.javalens.ui.editor.SourceView view = null;
        for (java.awt.Component c = invoker; c != null; c = c.getParent()) {
            if (view == null && c instanceof com.javalens.ui.editor.SourceView sv) {
                view = sv;
            }
            if (c instanceof EditorTab et) {
                tab = et;
                break;
            }
        }
        if (tab == null) {
            tab = editors.current();
        }
        if (tab == null) {
            return null;
        }
        if (tab != editors.current()) {
            editors.select(tab);
        }
        if (view != null) {
            view.area().requestFocusInWindow();
        }
        JPopupMenu m = new JPopupMenu();
        if (tab instanceof ClassEditor ce && (view == null || view == ce.sourceView())) {
            sourceMenu(m, ce, hint);
        } else if (tab instanceof ClassEditor ce) {
            bytecodeMenu(m, ce, view);
        } else if (view != null) {
            resourceMenu(m, tab, view);
        }
        return m;
    }

    private static JMenuItem menuItem(String text, String icon, Runnable r, boolean enabled, String whyNot) {
        JMenuItem i = com.javalens.ui.util.ContextMenus.item(text, r, enabled, whyNot);
        if (icon != null) {
            i.setIcon(Icons.get(icon));
        }
        return i;
    }

    private static String shortName(Sym s) {
        return Symbols.shortName(s);
    }

    private static String clip(String s) {
        return s.length() > 40 ? s.substring(0, 39) + "…" : s;
    }

    private void sourceMenu(JPopupMenu m, ClassEditor ce, com.javalens.ui.editor.SourceView.Hint hint) {
        com.javalens.ui.editor.SourceView view = ce.sourceView();
        Sym hintSym = hint != null && hint.payload() instanceof Sym hs ? hs : null;
        com.javalens.core.nav.SymbolResolver.UsageTarget ut = hintSym != null
                ? new com.javalens.core.nav.SymbolResolver.UsageTarget(hintSym, null) : ce.usageTargetAtCaret();
        Sym s = ut == null ? null : ut.sym();
        SourceDocument doc = ce.document();
        List<Target> decl = hintSym != null ? List.of(Target.of(hintSym))
                : doc == null ? List.of() : lens.resolver().resolve(doc, view.caretSourceOffset());
        String why = doc == null ? "The class is still loading" : NO_SYMBOL;

        m.add(menuItem("Go to Declaration", "link", () -> openTargets(decl, view.area()), !decl.isEmpty(), why));
        String usagesLabel = s == null ? "Find Usages" : "Find Usages of " + clip(shortName(s))
                + (ut.note() == null ? "" : "  (" + ut.note() + ")");
        m.add(menuItem(usagesLabel, "usages", () -> findUsages(s), s != null, why));
        boolean implOk = s != null && (s.kind().isMethod() || s.kind().isType() || s.kind() == SymbolKind.FIELD);
        m.add(menuItem("Go to Implementation", "hierarchy", () -> implementationsOf(s, view.area()), implOk,
                s == null ? why : "Implementations exist for methods and types"));
        String hierType = s != null ? typeOf(s) : doc != null ? doc.internalName() : null;
        m.add(menuItem(hierType == null ? "Type Hierarchy" : "Type Hierarchy of " + clip(Signatures.simpleTypeName(hierType)),
                "hierarchy", () -> showTypeHierarchy(hierType), hierType != null, why));
        boolean method = s != null && s.kind().isMethod();
        m.add(menuItem(method ? "Call Hierarchy of " + clip(shortName(s)) : "Call Hierarchy", "calls", () -> showCallHierarchy(s),
                method, "Put the caret on a method name"));
        m.addSeparator();
        textItems(m, view);
        m.add(menuItem("Copy Reference", null, () -> copyText(ce.referenceFor(s, true)), true, null));
        m.add(menuItem("Copy Qualified Name", null, () -> copyText(ce.referenceFor(s, false)), s != null, why));
        m.addSeparator();
        searchItems(m, view, ce.entry().archive());
        m.add(menuItem("Toggle Bookmark", "bookmark", this::toggleBookmark, true, null));
        m.add(menuItem("Select in Project", "project", () -> runAction("selectInProject"), true, null));
        m.addSeparator();
        m.add(menuItem("Show Bytecode", "bytecode", ce::toggleSourceBytecode, true, null));
        m.add(menuItem("Compare Engines", "compare", () -> compare(doc, ce.caretLine()), doc != null, "The class is still loading"));
    }

    /** Copy, Copy Line and Select All for any text view. */
    private void textItems(JPopupMenu m, com.javalens.ui.editor.SourceView view) {
        javax.swing.text.JTextComponent a = view.area();
        boolean sel = a.getSelectionStart() != a.getSelectionEnd();
        m.add(menuItem("Copy", "copy", a::copy, sel, "Select some text first"));
        m.add(menuItem("Copy Line", null, () -> copyText(currentLine(a).strip()), true, null));
        m.add(menuItem("Select All", null, a::selectAll, true, null));
    }

    /** Find in Editor, Find in Files and Search Everywhere for the selection or the word at the caret. */
    private void searchItems(JPopupMenu m, com.javalens.ui.editor.SourceView view, Archive archive) {
        String word = wordAt(view.area());
        m.add(menuItem("Find in Editor", "search", () -> findBar.open(view.area().getSelectedText()), true, null));
        String w = word == null ? "" : "\u201c" + clip(word) + "\u201d ";
        m.add(menuItem("Find " + w + "in Files…", "search", () -> findInFiles(word, null), true, null));
        m.add(menuItem("Search Everywhere for " + (word == null ? "…" : w.strip()), "search",
                () -> searchEverywhere("All", word), true, null));
        m.add(menuItem("Search " + w + "Declarations and References…", "search", () -> searchPool(word), true, null));
    }

    private static String currentLine(javax.swing.text.JTextComponent a) {
        try {
            javax.swing.text.Element root = a.getDocument().getDefaultRootElement();
            javax.swing.text.Element line = root.getElement(root.getElementIndex(a.getCaretPosition()));
            return a.getDocument().getText(line.getStartOffset(), line.getEndOffset() - line.getStartOffset()).replace("\n", "");
        } catch (javax.swing.text.BadLocationException e) {
            return "";
        }
    }

    /** The single-line selection, or the identifier at the caret, or null. */
    private static String wordAt(javax.swing.text.JTextComponent a) {
        String sel = a.getSelectedText();
        if (sel != null && !sel.isBlank() && !sel.contains("\n")) {
            return sel.strip();
        }
        String text = a.getText();
        int[] id = com.javalens.core.nav.JavaText.identifierAt(text, a.getCaretPosition());
        return id == null ? null : text.substring(id[0], id[1]);
    }

    private void copyText(String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(text), null);
        status.setBreadcrumb("Copied " + (text.length() > 80 ? text.substring(0, 80) + "…" : text));
    }

    private void bytecodeMenu(JPopupMenu m, ClassEditor ce, com.javalens.ui.editor.SourceView view) {
        String line = view == null ? "" : currentLine(view.area());
        Target t = Symbols.inInstruction(lens.workspace().index(), line).map(Target::of).orElse(null);
        String label = t == null || t.sym() == null ? null : clip(shortName(t.sym()));
        m.add(menuItem(label == null ? "Go to Declaration" : "Go to Declaration of " + label, "link",
                () -> openTargets(List.of(t), view.area()), t != null, "Put the caret on an instruction that names a class or member"));
        m.add(menuItem(label == null ? "Find Usages" : "Find Usages of " + label, "usages", () -> findUsages(t.sym()),
                t != null && t.sym() != null, "Put the caret on an instruction that names a class or member"));
        m.addSeparator();
        if (view != null) {
            textItems(m, view);
            m.addSeparator();
            searchItems(m, view, ce.entry().archive());
        }
        m.addSeparator();
        m.add(menuItem("Show Source", "code", ce::toggleSourceBytecode, true, null));
    }

    private void resourceMenu(JPopupMenu m, EditorTab tab, com.javalens.ui.editor.SourceView view) {
        textItems(m, view);
        m.addSeparator();
        searchItems(m, view, tab.entry().archive());
        m.addSeparator();
        m.add(menuItem("Copy Path", null, () -> copyText(EditorTab.key(tab.entry())), true, null));
        m.add(menuItem("Toggle Bookmark", "bookmark", this::toggleBookmark, true, null));
        m.add(menuItem("Select in Project", "project", () -> runAction("selectInProject"), true, null));
    }

    /** Opens the find bar with {@code text} (demo script and tests). */
    void openFind(String text) {
        findBar.open(text);
    }

    /** Opens Settings, on {@code page} when given. */
    void openSettings(String page) {
        SettingsDialog d = new SettingsDialog(this, lens, () -> {
            setTheme(Palette.byName(lens.settings().theme));
            editors.setWrapTabs(lens.settings().wrapTabs);
            updateEngineLabel();
            project.reload();
        });
        if (page != null) {
            d.showPage(page);
        }
        d.setVisible(true);
    }

    private void setTheme(Palette p) {
        lens.settings().theme = p.id();
        lens.saveSettings();
        Theme.apply(p);
        toolbar.theme.setIcon(Icons.get(p.dark() ? "sun" : "moon"));
    }

    private void updateEngineLabel() {
        String id = lens.settings().engine;
        String name = lens.engines().byId(id).map(DecompilerEngine::displayName).orElse(id);
        toolbar.setEngineName(name);
        status.setEngine(name);
    }

    private void exit() {
        Map<String, Integer> layout = lens.settings().layout;
        boolean max = (getExtendedState() & MAXIMIZED_BOTH) == MAXIMIZED_BOTH;
        layout.put("window.maximized", max ? 1 : 0);
        if (!max) {
            layout.put("window.width", getWidth());
            layout.put("window.height", getHeight());
        }
        lens.saveSettings();
        setVisible(false);
        dispose();
        // Exit promptly no matter what: a close that throws or waits on a busy task must not leave
        // an invisible process behind (with Windows' "Close" tooltip of the title bar still showing).
        Thread exit = new Thread(() -> {
            long t0 = System.nanoTime();
            Thread closer = new Thread(() -> {
                try {
                    lens.close();
                } catch (Throwable ignored) {
                    // exiting anyway: settings are saved and caches are written as they are filled
                }
            }, "javalens-close");
            closer.setDaemon(true);
            closer.start();
            try {
                closer.join(1500);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            if (System.getProperty("javalens.demo") != null) {
                System.out.println("DEMO shutdown lens.close " + (System.nanoTime() - t0) / 1_000_000 + " ms"
                        + (closer.isAlive() ? " (still running, not waited for)" : ""));
            }
            Thread watchdog = new Thread(() -> {
                try {
                    Thread.sleep(4000);
                } catch (InterruptedException ignored) {
                    // fall through
                }
                Runtime.getRuntime().halt(0); // a shutdown hook hangs: end the process regardless
            }, "javalens-exit-watchdog");
            watchdog.setDaemon(true);
            watchdog.start();
            System.exit(0);
        }, "javalens-exit");
        exit.setDaemon(true);
        exit.start();
    }

    static SymbolKind unusedKind() {
        return SymbolKind.CLASS;
    }
}

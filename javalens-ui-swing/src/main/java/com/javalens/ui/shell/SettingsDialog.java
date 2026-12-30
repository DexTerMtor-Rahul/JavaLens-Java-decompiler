package com.javalens.ui.shell;

import com.formdev.flatlaf.FlatClientProperties;
import com.javalens.api.decompile.DecompilerEngine;
import com.javalens.core.CacheJanitor;
import com.javalens.core.JavaLens;
import com.javalens.core.PluginLoader;
import com.javalens.core.Settings;
import com.javalens.ui.Ui;
import com.javalens.ui.icons.Icons;
import com.javalens.ui.theme.Theme;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Settings in a searchable list of pages: appearance, editor, engines, search, storage, keymap, plugins. */
public final class SettingsDialog extends JDialog {
    private final JavaLens lens;
    private final Settings s;
    private final Runnable onApply;
    private final Map<String, JComponent> pages = new LinkedHashMap<>();
    private final Map<String, List<String>> keywords = new LinkedHashMap<>();
    private final CardLayout cards = new CardLayout();
    private final JPanel content = new JPanel(cards);
    private final DefaultListModel<String> nav = new DefaultListModel<>();
    private final List<Runnable> commits = new ArrayList<>();
    private JList<String> navList;

    public SettingsDialog(JFrame owner, JavaLens lens, Runnable onApply) {
        super(owner, "Settings", true);
        this.lens = lens;
        this.s = lens.settings();
        this.onApply = onApply;
        buildPages();

        JTextField search = new JTextField();
        search.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Search settings");
        search.putClientProperty(FlatClientProperties.TEXT_FIELD_LEADING_ICON, Icons.get("search"));
        JList<String> list = new JList<>(nav);
        navList = list;
        list.setFixedCellHeight(32);
        list.setFont(Theme.uiFont(Font.PLAIN, 14));
        list.addListSelectionListener(e -> {
            if (list.getSelectedValue() != null) {
                cards.show(content, list.getSelectedValue());
            }
        });
        search.getDocument().addDocumentListener(new DocumentListener() {
            void apply() {
                String q = search.getText().toLowerCase(Locale.ROOT);
                nav.clear();
                for (String p : pages.keySet()) {
                    if (q.isEmpty() || p.toLowerCase(Locale.ROOT).contains(q)
                            || keywords.get(p).stream().anyMatch(k -> k.toLowerCase(Locale.ROOT).contains(q))) {
                        nav.addElement(p);
                    }
                }
                if (!nav.isEmpty()) {
                    list.setSelectedIndex(0);
                }
            }

            @Override
            public void insertUpdate(DocumentEvent e) {
                apply();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                apply();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                apply();
            }
        });
        pages.keySet().forEach(nav::addElement);
        JPanel left = new JPanel(new BorderLayout(0, 8));
        left.setBorder(Ui.pad(12, 12, 12, 0));
        left.add(search, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(list);
        sp.setBorder(null);
        left.add(sp, BorderLayout.CENTER);
        left.setPreferredSize(new Dimension(230, 400));

        content.setBorder(Ui.pad(16, 20, 16, 20));
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 10));
        buttons.setBorder(Ui.topLine());
        JButton ok = new JButton("OK");
        JButton cancel = new JButton("Cancel");
        JButton apply = new JButton("Apply");
        ok.addActionListener(e -> {
            commit();
            dispose();
        });
        apply.addActionListener(e -> commit());
        cancel.addActionListener(e -> dispose());
        buttons.add(cancel);
        buttons.add(apply);
        buttons.add(ok);
        getRootPane().setDefaultButton(ok);

        JPanel root = new JPanel(new BorderLayout());
        root.add(left, BorderLayout.WEST);
        root.add(content, BorderLayout.CENTER);
        root.add(buttons, BorderLayout.SOUTH);
        setContentPane(root);
        setSize(860, 560);
        setLocationRelativeTo(owner);
        list.setSelectedIndex(0);
    }

    /** Shows the page called {@code name}, if there is one. */
    public void showPage(String name) {
        if (pages.containsKey(name)) {
            navList.setSelectedValue(name, true);
        }
    }

    private void commit() {
        commits.forEach(Runnable::run);
        lens.saveSettings();
        com.javalens.ui.editor.EditorPrefs.update(s);
        lens.decompiler().setBudgetMillis(s.decompileBudgetMillis);
        onApply.run();
    }

    private void page(String name, List<String> kw, JComponent... rows) {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        JLabel title = new JLabel(name);
        title.setFont(Theme.uiFont(Font.BOLD, 17));
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(title);
        p.add(Box.createVerticalStrut(14));
        for (JComponent r : rows) {
            r.setAlignmentX(Component.LEFT_ALIGNMENT);
            p.add(r);
            p.add(Box.createVerticalStrut(10));
        }
        JPanel wrap = new JPanel(new BorderLayout());
        wrap.add(p, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(wrap);
        sp.setBorder(null);
        pages.put(name, sp);
        keywords.put(name, kw);
        content.add(sp, name);
    }

    private static JComponent row(String label, JComponent field) {
        JPanel r = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        JLabel l = new JLabel(label);
        l.setPreferredSize(new Dimension(220, 28));
        l.setFont(Theme.uiFont(Font.PLAIN, 14));
        r.add(l);
        r.add(field);
        r.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        return r;
    }

    private JCheckBox check(String text, boolean value, java.util.function.Consumer<Boolean> set) {
        JCheckBox c = new JCheckBox(text, value);
        c.setFont(Theme.uiFont(Font.PLAIN, 14));
        commits.add(() -> set.accept(c.isSelected()));
        return c;
    }

    private void buildPages() {
        // Theme picker: one live preview per theme.
        JPanel themes = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
        themes.setOpaque(false);
        javax.swing.ButtonGroup themeGroup = new javax.swing.ButtonGroup();
        Map<String, javax.swing.JToggleButton> swatches = new LinkedHashMap<>();
        for (com.javalens.ui.theme.Palette p : List.of(com.javalens.ui.theme.Palette.DARK, com.javalens.ui.theme.Palette.LIGHT,
                com.javalens.ui.theme.Palette.HIGH_CONTRAST)) {
            javax.swing.JToggleButton sw = themeSwatch(p);
            sw.setSelected(p.id().equals(com.javalens.ui.theme.Palette.byName(s.theme).id()));
            themeGroup.add(sw);
            swatches.put(p.id(), sw);
            themes.add(sw);
        }
        themes.setMaximumSize(new Dimension(Integer.MAX_VALUE, 130));
        commits.add(() -> swatches.forEach((id, sw) -> {
            if (sw.isSelected()) {
                s.theme = id;
            }
        }));
        page("Appearance", List.of("theme", "dark", "light", "contrast", "black", "jdk runtime"),
                themes,
                check("Show JDK runtime in the Project tree", s.showJdkRuntime, v -> s.showJdkRuntime = v));

        JSpinner font = new JSpinner(new SpinnerNumberModel(s.editorFontSize, 8, 40, 1));
        commits.add(() -> {
            s.editorFontSize = (Integer) font.getValue();
            Theme.setEditorFontSize(s.editorFontSize);
        });
        page("Editor", List.of("font", "size", "prewarm", "fold", "folding", "indent", "guides", "bracket", "sticky", "scroll",
                        "minimap", "hover", "quick info", "tabs", "wrap", "rows"),
                row("Code font size (JetBrains Mono)", font),
                check("Code folding: fold arrows for members, imports and comments", s.codeFolding, v -> s.codeFolding = v),
                check("Fold the imports when a class opens", s.foldImports, v -> s.foldImports = v),
                check("Indent guides", s.indentGuides, v -> s.indentGuides = v),
                check("Highlight matching bracket pairs", s.bracketPairs, v -> s.bracketPairs = v),
                check("Sticky scroll: keep the enclosing class and method visible at the top", s.stickyScroll,
                        v -> s.stickyScroll = v),
                check("Minimap on the right edge", s.showMinimap, v -> s.showMinimap = v),
                check("Quick info when the mouse rests on a symbol", s.hoverInfo, v -> s.hoverInfo = v),
                check("Pre-warm: decompile neighbouring classes in the background", s.prewarmNeighbours, v -> s.prewarmNeighbours = v),
                check("Wrap editor tabs onto several rows (off: one scrolling row)", s.wrapTabs, v -> s.wrapTabs = v));

        JComboBox<String> engine = new JComboBox<>();
        for (DecompilerEngine e : lens.engines().javaEngines()) {
            engine.addItem(e.id());
        }
        engine.setSelectedItem(s.engine);
        JSpinner budget = new JSpinner(new SpinnerNumberModel((int) s.decompileBudgetMillis, 500, 120_000, 500));
        commits.add(() -> {
            s.engine = (String) engine.getSelectedItem();
            s.decompileBudgetMillis = ((Integer) budget.getValue()).longValue();
        });
        List<JComponent> engineRows = new ArrayList<>();
        engineRows.add(row("Default engine", engine));
        engineRows.add(row("Time budget per class (ms)", budget));
        for (DecompilerEngine e : lens.engines().all()) {
            if (e.options().isEmpty()) {
                continue;
            }
            JLabel h = new JLabel(e.displayName() + " " + e.version());
            h.setFont(Theme.uiFont(Font.BOLD, 14));
            h.setBorder(Ui.pad(10, 0, 0, 0));
            engineRows.add(h);
            for (DecompilerEngine.EngineOption o : e.options()) {
                String current = s.optionsFor(e.id()).getOrDefault(o.key(), o.defaultValue());
                boolean on = current.equals("1") || current.equals("true");
                JCheckBox c = new JCheckBox(o.label(), on);
                c.setFont(Theme.uiFont(Font.PLAIN, 14));
                boolean trueFalse = o.defaultValue().equals("true") || o.defaultValue().equals("false");
                commits.add(() -> {
                    Map<String, String> m = new LinkedHashMap<>(s.optionsFor(e.id()));
                    String v = c.isSelected() ? (trueFalse ? "true" : "1") : (trueFalse ? "false" : "0");
                    if (v.equals(o.defaultValue())) {
                        m.remove(o.key());
                    } else {
                        m.put(o.key(), v);
                    }
                    s.engineOptions.put(e.id(), m);
                });
                engineRows.add(c);
            }
        }
        page("Decompiler engines", List.of("vineflower", "cfr", "bytecode", "engine", "timeout", "lambda", "generics", "options"),
                engineRows.toArray(JComponent[]::new));

        JButton rebuild = new JButton("Rebuild all indexes", Icons.get("refresh"));
        rebuild.addActionListener(e -> {
            try {
                lens.workspace().rebuildIndexes();
            } catch (java.io.IOException ex) {
                javax.swing.JOptionPane.showMessageDialog(this, ex.getMessage());
            }
        });
        JLabel cacheInfo = Ui.muted(String.format("Index cache: %s (%.1f MB)", lens.home().indexDir(),
                lens.indexer().cache().sizeOnDisk() / 1e6));
        page("Search & index", List.of("search", "libraries", "index", "cache", "rebuild"),
                check("Include libraries in search by default", s.includeLibrariesInSearch, v -> s.includeLibrariesInSearch = v),
                cacheInfo, rebuild);

        filesPage();
        sourcesPage();
        storagePage();

        JComboBox<String> keymap = new JComboBox<>(new String[]{"intellij", "eclipse", "jdgui"});
        keymap.setSelectedItem(s.keymap);
        commits.add(() -> s.keymap = (String) keymap.getSelectedItem());
        JPanel km = new JPanel(new java.awt.GridBagLayout());
        km.setOpaque(false);
        fillKeymap(km, s.keymap);
        keymap.addActionListener(e -> fillKeymap(km, (String) keymap.getSelectedItem()));
        page("Keymap", List.of("shortcut", "keys", "eclipse", "jd-gui", "intellij"), row("Keymap preset", keymap), km);

        List<JComponent> pluginRows = new ArrayList<>();
        pluginRows.add(Ui.muted("Folder: " + lens.home().pluginsDir()));
        List<PluginLoader.Plugin> plugins = lens.plugins().plugins();
        if (plugins.isEmpty()) {
            pluginRows.add(Ui.muted("No plugins installed. Drop plugin jars into the folder above and restart."));
        }
        for (PluginLoader.Plugin p : plugins) {
            JLabel l = new JLabel((p.manifest() == null ? p.jar().getFileName().toString() : p.manifest().name() + " "
                    + p.manifest().version()) + (p.loaded() ? " — loaded" : " — " + p.problem()));
            l.setFont(Theme.uiFont(Font.PLAIN, 14));
            pluginRows.add(l);
        }
        page("Plugins", List.of("plugin", "extension", "spi"), pluginRows.toArray(JComponent[]::new));
    }

    /** Original sources from a Maven repository (JD-GUI's Maven.org loader); off by default. */
    private void sourcesPage() {
        JTextField repo = new JTextField(s.mavenRepository, 28);
        JTextField search = new JTextField(s.mavenSearch, 28);
        javax.swing.JTextArea filters = new javax.swing.JTextArea(s.mavenFilters, 3, 34);
        filters.setLineWrap(true);
        filters.setWrapStyleWord(true);
        filters.setFont(Theme.codeFont().deriveFont(13f));
        JScrollPane fs = new JScrollPane(filters);
        commits.add(() -> {
            s.mavenRepository = repo.getText().strip().isEmpty() ? new com.javalens.core.Settings().mavenRepository : repo.getText().strip();
            s.mavenSearch = search.getText().strip().isEmpty() ? new com.javalens.core.Settings().mavenSearch : search.getText().strip();
            s.mavenFilters = filters.getText().strip().replaceAll("\\s+", " ");
        });
        JButton defaults = new JButton("Default filters");
        defaults.addActionListener(e -> filters.setText(new com.javalens.core.Settings().mavenFilters));
        page("Sources", List.of("maven", "sources", "download", "repository", "nexus", "artifactory", "original", "filter", "network"),
                check("Download original sources of libraries", s.mavenSources, v -> s.mavenSources = v),
                Ui.muted("<html>Library classes then offer <b>Original source</b>.<br>"
                        + "Only the library's Maven coordinates, or the jar's SHA-1, are sent.<br>"
                        + "Nothing is sent while this is off. Downloads are kept in<br>" + Ui.html(lens.home().sourcesDir().toString()) + "</html>"),
                row("Repository", repo), row("Search (by SHA-1)", search),
                row("Packages", fs),
                Ui.muted("<html>+include and -exclude package prefixes. The longest match decides;<br>"
                        + "packages with no match are never looked up. The default excludes com.*<br>"
                        + "except known open-source groups, so in-house code stays private.</html>"),
                defaults);
    }

    /** Which files open as archives; extra extensions apply to archives opened from now on. */
    private void filesPage() {
        JTextField extra = new JTextField(String.join(", ", s.extraArchiveExtensions), 24);
        extra.putClientProperty("JTextField.placeholderText", "e.g. bar, osgi, plugin");
        commits.add(() -> {
            List<String> list = new ArrayList<>();
            for (String x : extra.getText().split("[,;\\s]+")) {
                String v = x.strip().replaceFirst("^[*.]+", "").toLowerCase(java.util.Locale.ROOT);
                if (!v.isEmpty() && !list.contains(v)) {
                    list.add(v);
                }
            }
            s.extraArchiveExtensions = list;
            com.javalens.api.vfs.ArchiveExtensions.setExtra(list);
        });
        javax.swing.JSpinner depth = new javax.swing.JSpinner(new javax.swing.SpinnerNumberModel(
                Math.max(1, Math.min(s.directoryDepth, 256)), 1, 256, 1));
        commits.add(() -> {
            s.directoryDepth = (Integer) depth.getValue();
            lens.vfs().setDirectoryDepth(s.directoryDepth);
        });
        List<String> exts = com.javalens.api.vfs.ArchiveExtensions.BUILT_IN.stream().map(x -> "." + x).toList();
        int half = (exts.size() + 1) / 2;
        JLabel builtIn = Ui.muted("<html>Built in: " + String.join(", ", exts.subList(0, half)) + ",<br>"
                + String.join(", ", exts.subList(half, exts.size()))
                + "<br>Any other file opens on its own: .java sources, logs, XML, images…</html>");
        page("Files", List.of("archive", "extension", "file", "type", "sar", "hpi", "nested", "open", "folder", "directory", "depth"),
                row("Extra archive extensions", extra), builtIn,
                Ui.muted("Entries with these extensions expand like JARs. Reopen archives to apply."),
                row("Folder scan depth", depth),
                Ui.muted("<html>Levels indexed below an opened folder.<br>Deeper files still appear when you expand the tree.</html>"));
    }

    /** Cache location, size limit, usage per folder and Clear caches. */
    private void storagePage() {
        String defaultDir = lens.home().root().resolve("cache").toString();
        JTextField location = new JTextField(s.cacheDir == null || s.cacheDir.isBlank() ? defaultDir : s.cacheDir, 18);
        location.setEditable(false);
        JButton browse = new JButton("Browse\u2026", Icons.get("folder"));
        browse.addActionListener(e -> {
            javax.swing.JFileChooser fc = new javax.swing.JFileChooser(location.getText());
            fc.setFileSelectionMode(javax.swing.JFileChooser.DIRECTORIES_ONLY);
            fc.setDialogTitle("Cache location");
            if (fc.showOpenDialog(this) == javax.swing.JFileChooser.APPROVE_OPTION) {
                location.setText(fc.getSelectedFile().getAbsolutePath());
            }
        });
        JButton reset = new JButton("Default");
        reset.addActionListener(e -> location.setText(defaultDir));
        commits.add(() -> {
            String v = location.getText().trim();
            s.cacheDir = v.isEmpty() || v.equals(defaultDir) ? "" : v;
        });
        // Field stretches, buttons stay visible: the path can be long.
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        buttons.add(browse);
        buttons.add(reset);
        JPanel loc = new JPanel(new BorderLayout(4, 0));
        loc.add(location, BorderLayout.CENTER);
        loc.add(buttons, BorderLayout.EAST);
        loc.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
        loc.setBorder(Ui.pad(0, 10, 0, 0));
        JLabel locLabel = new JLabel("Cache location");
        locLabel.setFont(Theme.uiFont(Font.PLAIN, 14));
        locLabel.setBorder(Ui.pad(0, 10, 0, 0)); // aligned with the row labels below

        JSpinner limit = new JSpinner(new SpinnerNumberModel(Math.max(256, s.cacheLimitMb), 256, 1_048_576, 256));
        commits.add(() -> {
            s.cacheLimitMb = (Integer) limit.getValue();
            lens.trimCachesInBackground();
        });

        CacheJanitor janitor = lens.cacheJanitor();
        JLabel usage = note(janitor == null ? "Caches are not stored on disk in this session." : "Calculating\u2026");
        JButton clear = new JButton("Clear caches", Icons.get("refresh"));
        clear.setEnabled(janitor != null);
        clear.addActionListener(e -> {
            clear.setEnabled(false);
            usage.setText(wrap("Clearing\u2026"));
            new javax.swing.SwingWorker<CacheJanitor.Result, Void>() {
                @Override
                protected CacheJanitor.Result doInBackground() {
                    return janitor.clear();
                }

                @Override
                protected void done() {
                    clear.setEnabled(true);
                    try {
                        CacheJanitor.Result r = get();
                        String kept = r.filesKept() == 0 ? ""
                                : String.format(Locale.ROOT, " %d files used by open archives were kept; they are removed later.",
                                r.filesKept());
                        javax.swing.JOptionPane.showMessageDialog(SettingsDialog.this,
                                String.format(Locale.ROOT, "Freed %.1f MB.%s", r.bytesFreed() / 1e6, kept), "Clear caches",
                                javax.swing.JOptionPane.INFORMATION_MESSAGE);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    } catch (java.util.concurrent.ExecutionException ex) {
                        javax.swing.JOptionPane.showMessageDialog(SettingsDialog.this, ex.getCause().getMessage());
                    }
                    refreshUsage(janitor, usage);
                }
            }.execute();
        });
        if (janitor != null) {
            refreshUsage(janitor, usage);
        }
        page("Storage", List.of("cache", "disk", "storage", "location", "folder", "size", "limit", "clear", "nested", "decompiled"),
                note("Index segments, extracted nested archives and decompiled sources are kept on disk, so a"
                        + " large EAR costs little memory and reopens quickly."),
                locLabel, loc,
                note("A new location takes effect after restarting JavaLens; caches are rebuilt there as needed."),
                row("Size limit (MB)", limit),
                note("When the caches grow past the limit, the least recently used files are removed first."),
                usage, clear);
    }

    /** A muted hint that wraps to the page width instead of running off the right edge. */
    private static JLabel note(String text) {
        JLabel l = Ui.muted(wrap(text));
        l.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
        return l;
    }

    private static String wrap(String text) {
        return "<html><div style='width:430px'>" + text.replace("&", "&amp;").replace("<", "&lt;") + "</div></html>";
    }

    private void refreshUsage(CacheJanitor janitor, JLabel label) {
        new javax.swing.SwingWorker<CacheJanitor.Usage, Void>() {
            @Override
            protected CacheJanitor.Usage doInBackground() {
                return janitor.usage();
            }

            @Override
            protected void done() {
                try {
                    CacheJanitor.Usage u = get();
                    label.setText(wrap(String.format(Locale.ROOT,
                            "In use: index %.1f MB \u00b7 nested archives %.1f MB \u00b7 decompiled sources %.1f MB \u2014 total %.1f MB"
                                    + " of %,d MB", u.index() / 1e6, u.nested() / 1e6, u.decompiled() / 1e6, u.total() / 1e6,
                            s.cacheLimitMb)));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (java.util.concurrent.ExecutionException e) {
                    label.setText(wrap("Cannot read cache folders: " + e.getCause().getMessage()));
                }
            }
        }.execute();
    }

    /** A selectable mini preview of a theme: editor background, code lines, a selection and the accent. */
    private static javax.swing.JToggleButton themeSwatch(com.javalens.ui.theme.Palette p) {
        javax.swing.JToggleButton b = new javax.swing.JToggleButton() {
            @Override
            protected void paintComponent(java.awt.Graphics g) {
                java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
                g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                int w = getWidth();
                int h = getHeight() - 22;
                int arc = Theme.RADIUS_CONTROL * 2;
                g2.setColor(p.editorBg());
                g2.fillRoundRect(1, 1, w - 2, h - 2, arc, arc);
                g2.setColor(p.synSelection());
                g2.fillRoundRect(12, 30, 64, 9, 4, 4);
                int[][] lines = {{12, 14, 40, 0}, {56, 14, 44, 1}, {24, 30, 50, 2}, {12, 46, 30, 3}, {46, 46, 60, 1}, {12, 62, 52, 4}};
                java.awt.Color[] cols = {p.synKeyword(), p.synDefault(), p.synMethodDecl(), p.synString(), p.synComment()};
                for (int[] l : lines) {
                    g2.setColor(cols[l[3]]);
                    g2.fillRoundRect(l[0], l[1], l[2], 5, 4, 4);
                }
                g2.setColor(isSelected() ? Theme.p().accent() : Theme.p().borderStrong());
                g2.setStroke(new java.awt.BasicStroke(isSelected() ? 2f : 1f));
                g2.drawRoundRect(1, 1, w - 3, h - 3, arc, arc);
                g2.setColor(isSelected() ? Theme.p().text() : Theme.p().textMuted());
                g2.setFont(Theme.uiFont(Font.PLAIN, Theme.FONT_CAPTION));
                String label = p == com.javalens.ui.theme.Palette.DARK ? "Dark (pure black)" : p.name();
                java.awt.FontMetrics fm = g2.getFontMetrics();
                g2.drawString(label, (w - fm.stringWidth(label)) / 2, getHeight() - 5);
                g2.dispose();
            }
        };
        b.setPreferredSize(new Dimension(150, 112));
        b.setFocusable(false);
        b.setContentAreaFilled(false);
        b.setBorderPainted(false);
        b.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        b.addActionListener(e -> b.getParent().repaint());
        return b;
    }

    /** Fills the keymap table: readable action name and key caps per shortcut. */
    private static void fillKeymap(JPanel km, String preset) {
        km.removeAll();
        java.awt.GridBagConstraints gc = new java.awt.GridBagConstraints();
        gc.anchor = java.awt.GridBagConstraints.WEST;
        gc.insets = new java.awt.Insets(3, 0, 3, 24);
        int row = 0;
        java.util.Map<String, List<javax.swing.KeyStroke>> keys = new java.util.TreeMap<>(com.javalens.ui.Keymap.forPreset(preset));
        gc.gridy = row++;
        gc.gridx = 0;
        km.add(Ui.label("Search Everywhere", Theme.uiFont(Font.PLAIN, Theme.FONT_BODY), () -> Theme.p().text()), gc);
        gc.gridx = 1;
        km.add(Ui.keycaps("Shift Shift"), gc);
        for (Map.Entry<String, List<javax.swing.KeyStroke>> e : keys.entrySet()) {
            gc.gridy = row++;
            gc.gridx = 0;
            km.add(Ui.label(actionTitle(e.getKey()), Theme.uiFont(Font.PLAIN, Theme.FONT_BODY), () -> Theme.p().text()), gc);
            gc.gridx = 1;
            JPanel caps = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
            caps.setOpaque(false);
            for (javax.swing.KeyStroke k : e.getValue()) {
                caps.add(Ui.keycaps(com.javalens.ui.Keymap.text(k)));
            }
            km.add(caps, gc);
        }
        gc.gridy = row;
        gc.weightx = 1;
        km.add(javax.swing.Box.createHorizontalGlue(), gc);
        km.revalidate();
        km.repaint();
    }

    /** "gotoClass" → "Goto class", "tw.project" → "Tool window: project". */
    private static String actionTitle(String id) {
        String prefix = "";
        if (id.startsWith("tw.")) {
            prefix = "Tool window: ";
            id = id.substring(3);
        }
        String words = id.replaceAll("([a-z])([A-Z])", " ").toLowerCase(Locale.ROOT);
        return prefix + (prefix.isEmpty() ? Character.toUpperCase(words.charAt(0)) + words.substring(1) : words);
    }

    @Override
    public void setVisible(boolean b) {
        getRootPane().setBorder(BorderFactory.createEmptyBorder());
        super.setVisible(b);
    }
}

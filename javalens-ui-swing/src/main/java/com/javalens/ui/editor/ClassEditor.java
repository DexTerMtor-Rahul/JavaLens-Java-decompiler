package com.javalens.ui.editor;

import com.formdev.flatlaf.FlatClientProperties;
import com.javalens.api.decompile.DecompilerEngine;
import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.Entry;
import com.javalens.core.JavaLens;
import com.javalens.core.SourceDocument;
import com.javalens.core.TaskScheduler;
import com.javalens.core.nav.DeclarationFinder;
import com.javalens.core.nav.Target;
import com.javalens.index.Signatures;
import com.javalens.index.Sym;
import com.javalens.index.SymbolKind;
import com.javalens.index.WorkspaceIndex;
import com.javalens.ui.App;
import com.javalens.ui.common.editor.Members;
import com.javalens.ui.common.editor.UsageHints;
import com.javalens.ui.Ui;
import com.javalens.ui.icons.Icons;
import com.javalens.ui.theme.Theme;

import javax.swing.ButtonGroup;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Editor tab for a class: breadcrumbs, a Source | Bytecode | Hex | Compare switch, an info
 * banner (engine, time, class version) and the decompiled source with code-vision hints.
 */
public final class ClassEditor extends JPanel implements EditorTab {

    /** A member and the source line that declares it. */

    /** Notified on the EDT. */
    public interface Listener {
        void caretMoved(ClassEditor editor, int sourceLine);

        void loaded(ClassEditor editor);

        /** The view in front changed (Source / Bytecode / Hex). */
        default void viewChanged(ClassEditor editor) {
        }
    }

    private final App app;
    private final Entry entry;
    private String engineId;
    private final SourceView source = new SourceView(CodeArea.STYLE_JAVA);
    private final SourceView bytecode = new SourceView(CodeArea.STYLE_BYTECODE);
    private final HexView hex = new HexView();
    private final CardLayout cards = new CardLayout();
    private final JPanel content = new JPanel(cards);
    private final JLabel crumbs = new JLabel();
    private final JLabel bannerText = new JLabel();
    private final JPanel bannerLinks = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 0));
    private final JPanel banner = new BannerPanel();
    private final List<JToggleButton> modeButtons = new ArrayList<>();
    private volatile SourceDocument doc;
    private volatile SourceDocument bytecodeDoc;
    private volatile Members members = Members.NONE;
    private volatile byte[] classBytes;
    private String mode = "Source";
    private final Listener listener;
    private int pendingOriginalLine;
    private int pendingSourceLine;
    private Target pendingTarget;
    private Pattern pendingHighlight;

    public ClassEditor(App app, Entry entry, String engineId, Listener listener) {
        super(new BorderLayout());
        this.app = app;
        appRef = app;
        this.entry = app.lens().sources().outerEntry(entry);
        this.engineId = engineId;
        this.listener = listener;

        JPanel header = new JPanel(new BorderLayout());
        header.setBorder(javax.swing.BorderFactory.createCompoundBorder(Ui.bottomLine(), Ui.pad(6, 18, 6, 10)));
        crumbs.setFont(Theme.uiFont(Font.PLAIN, 13));
        crumbs.setForeground(Theme.p().textMuted());
        header.add(crumbs, BorderLayout.CENTER);
        header.add(segmented(), BorderLayout.EAST);

        banner.setLayout(new BorderLayout());
        banner.setBorder(Ui.pad(9, 18, 9, 18));
        // Links stay on the right and always visible; the text gives way (with "…" and a tooltip) when narrow.
        JPanel bannerLeft = new JPanel(new BorderLayout(10, 0));
        bannerLeft.setOpaque(false);
        JLabel info = new JLabel(Icons.get("info", Icons.Tone.LINK));
        bannerLeft.add(info, BorderLayout.WEST);
        bannerText.setFont(Theme.uiFont(Font.PLAIN, 13));
        bannerText.setMinimumSize(new java.awt.Dimension(0, 0));
        bannerLeft.add(bannerText, BorderLayout.CENTER);
        bannerLinks.setOpaque(false);
        bannerLeft.add(bannerLinks, BorderLayout.EAST);
        banner.add(bannerLeft, BorderLayout.CENTER);

        JPanel top = new JPanel(new BorderLayout());
        top.add(header, BorderLayout.NORTH);
        top.add(banner, BorderLayout.SOUTH);
        add(top, BorderLayout.NORTH);

        content.add(source, "Source");
        content.add(bytecode, "Bytecode");
        content.add(HexView.scrollable(hex), "Hex");
        add(content, BorderLayout.CENTER);

        source.setContent("// Decompiling " + entry.name() + " …", List.of());
        source.onCaretLine(line -> {
            updateCrumbs(line);
            listener.caretMoved(this, line);
        });
        source.setLinks(new SourceView.Links() {
            @Override
            public int[] linkAt(int off) {
                SourceDocument d = doc;
                if (d == null || !d.java()) {
                    return null;
                }
                int[] id = com.javalens.core.nav.JavaText.identifierAt(d.text(), off);
                if (id == null) {
                    return null;
                }
                List<Target> t = app.lens().resolver().resolve(d, off);
                return t.isEmpty() ? null : id;
            }

            @Override
            public void open(int off) {
                goToDeclarationAt(off);
            }
        });
        source.onHintClick(h -> {
            if (h.payload() instanceof Sym s) {
                app.findUsages(s);
            }
        });
        source.onContextMenu((e, off, hint) -> app.showEditorMenu(e.getComponent(), e.getX(), e.getY(), hint));
        source.onLineModeChange(ClassEditor::setLineNumberMode);
        bytecode.onContextMenu((e, off, hint) -> app.showEditorMenu(e.getComponent(), e.getX(), e.getY(), null));
        quickInfoPopup = new QuickInfo(source, this::quickInfo);
        bytecode.area().setToolTipSupplier((ta, e) -> frameTooltip(ta.viewToModel2D(e.getPoint())));
        Theme.bind(this, this::restyle);
        restyle();
        load();
    }

    /** Shows decompiled, original or both line numbers in every editor and remembers the choice. */
    public static void setLineNumberMode(String mode) {
        com.javalens.core.Settings st = appRef == null ? null : appRef.lens().settings();
        if (st == null) {
            return;
        }
        st.lineNumbers = mode;
        appRef.lens().saveSettings();
        EditorPrefs.update(st);
        appRef.notify(switch (mode) {
            case "original" -> "Line numbers: original (as in stack traces)";
            case "decompiled" -> "Line numbers: decompiled";
            default -> "Line numbers: original (dim) and decompiled";
        });
    }

    private static volatile App appRef;

    private void restyle() {
        crumbs.setForeground(Theme.p().textMuted());
        bannerText.setForeground(Theme.p().text());
        banner.repaint();
    }

    // ------------------------------------------------------------------ loading

    /** (Re)decompiles with the current engine. */
    public void load() {
        String engine = engineId;
        CompletableFuture<SourceDocument> f = app.lens().sources().decompileAsync(entry, engine);
        f.whenComplete((d, err) -> SwingUtilities.invokeLater(() -> {
            if (err != null) {
                Throwable c = err.getCause() != null ? err.getCause() : err;
                source.setContent("// Could not decompile " + entry.path() + "\n// " + c, List.of());
                bannerText.setText("Decompilation failed: " + c.getMessage());
                return;
            }
            this.doc = d;
            source.setContent(d.text(), List.of());
            source.setOriginalLines(d.lineMap());
            updateBanner();
            updateCrumbs(1);
            listener.loaded(this);
            applyPending();
            refreshHints();
        }));
        app.lens().scheduler().submit(TaskScheduler.Priority.DECOMPILE, () -> entry.open().readAll())
                .thenAccept(b -> SwingUtilities.invokeLater(() -> {
                    classBytes = b;
                    hex.setData(b);
                }));
    }

    private void loadBytecode() {
        if (bytecodeDoc != null) {
            return;
        }
        bytecode.setContent("// Disassembling …", List.of());
        app.lens().scheduler().submit(TaskScheduler.Priority.DECOMPILE, () -> app.lens().sources().decompileWith(entry, "bytecode"))
                .whenComplete((d, err) -> SwingUtilities.invokeLater(() -> {
                    if (d != null) {
                        bytecodeDoc = d;
                        bytecode.setContent(d.text(), List.of());
                        syncBytecodeToSource();
                    } else if (err != null) {
                        bytecode.setContent("// " + err, List.of());
                    }
                }));
    }

    /** Recomputes code-vision hints and member lines (after load and when the index changes). */
    public void refreshHints() {
        SourceDocument d = doc;
        if (d == null || !d.java()) {
            return;
        }
        WorkspaceIndex index = app.lens().workspace().index();
        app.lens().scheduler().submit(TaskScheduler.Priority.NAVIGATE, () -> {
            Members lines = Members.find(index, d);
            List<SourceView.Hint> hints = UsageHints.find(index, d, lines, () -> doc != d).stream()
                    .map(h -> new SourceView.Hint(h.line(), h.text(), h.sym())).toList();
            return new Object[]{lines, hints};
        }).thenAccept(r -> SwingUtilities.invokeLater(() -> {
            if (doc != d) {
                return;
            }
            @SuppressWarnings("unchecked") List<SourceView.Hint> hs = (List<SourceView.Hint>) r[1];
            members = (Members) r[0];
            source.setContent(d.text(), hs);
            source.setOriginalLines(d.lineMap());
            listener.loaded(this);
            applyPending();
        }));
    }

    private void updateBanner() {
        SourceDocument d = doc;
        if (d == null) {
            return;
        }
        String text = com.javalens.ui.common.editor.ClassFacts.line(d) + (d.failures().isEmpty() ? "." : "");
        bannerText.setText(text);
        bannerText.setToolTipText(text);
        bannerLinks.removeAll();
        bannerLinks.add(link("Switch engine", this::chooseEngine));
        bannerLinks.add(link("Compare engines", () -> app.compare(doc, source.caretSourceLine())));
        if (d.java() && !d.lineMap().isEmpty()) {
            boolean aligned = app.lens().settings().realignEngines.contains(d.engineId());
            JLabel align = link(aligned ? "Undo line alignment" : "Align to original lines", () -> app.runAction("realign"));
            align.setToolTipText(aligned ? "Show the code compactly again (Ctrl+Alt+L)"
                    : "Pad the code so each line sits on its original line number, as in stack traces (Ctrl+Alt+L)");
            bannerLinks.add(align);
        }
        bannerLinks.revalidate();
        banner.repaint();
        offerOriginalSource(d);
    }

    // ------------------------------------------------------------------ original source

    private com.javalens.core.OriginalSources.Found originalSource;

    /** Adds "Original source" when one is open or downloaded, or "Find original source" for a library. */
    private void offerOriginalSource(SourceDocument d) {
        String internal = d.internalName();
        Entry e = entry;
        com.javalens.core.OriginalSources os = app.lens().originalSources();
        app.lens().scheduler().submit(com.javalens.core.TaskScheduler.Priority.SEARCH, () -> {
            var local = os.findLocal(internal, e);
            return new Object[]{local.orElse(null), local.isEmpty() && os.mayDownload(internal, e)};
        }).thenAccept(r -> SwingUtilities.invokeLater(() -> {
            if (doc != d) {
                return;
            }
            originalSource = (com.javalens.core.OriginalSources.Found) r[0];
            if (originalSource != null) {
                JLabel l = link("Original source", this::showOriginalSource);
                l.setToolTipText("Open the .java file from " + originalSource.origin() + " (Ctrl+Alt+J)");
                bannerLinks.add(l);
            } else if ((Boolean) r[1]) {
                JLabel l = link("Find original source", this::downloadOriginalSource);
                l.setToolTipText("Download this library's sources jar from "
                        + com.javalens.ui.common.editor.ClassFacts.host(app.lens().settings()));
                bannerLinks.add(l);
            }
            bannerLinks.revalidate();
            banner.repaint();
        }));
    }

    /** Opens the original .java at the caret's original line; offers a download when there is none yet. */
    public void showOriginalSource() {
        SourceDocument d = doc;
        if (d == null) {
            return;
        }
        if (originalSource == null) {
            if (app.lens().originalSources().mayDownload(d.internalName(), entry)) {
                downloadOriginalSource();
            } else {
                app.notify("No original source for " + d.simpleName()
                        + ". Open its sources jar, or allow downloads in Settings \u203a Sources.");
            }
            return;
        }
        int orig = d.lineMap().originalLineOf(source.caretSourceLine());
        app.markNavigation();
        app.openEntryAtLine(originalSource.entry(), orig > 0 ? orig : 1);
    }

    private void downloadOriginalSource() {
        SourceDocument d = doc;
        com.javalens.core.Settings st = app.lens().settings();
        if (d == null) {
            return;
        }
        if (!st.mavenSources) {
            String host = com.javalens.ui.common.editor.ClassFacts.host(st);
            if (!app.confirm("Download original sources", "<html>Download the sources of this library from <b>" + host
                    + "</b>?<br><br>Only the library's Maven coordinates (or, without them, the jar's SHA-1) are sent."
                    + "<br>Packages are filtered: in-house code (com.* apart from known open-source groups) is never looked up."
                    + "<br>You can change this in Settings \u203a Sources.</html>")) {
                return;
            }
            st.mavenSources = true;
            app.lens().saveSettings();
        }
        app.notify("Looking for the sources of " + d.simpleName() + " …");
        Entry e = entry;
        app.lens().scheduler().submit(com.javalens.core.TaskScheduler.Priority.SEARCH,
                () -> app.lens().originalSources().download(d.internalName(), e))
                .whenComplete((found, err) -> SwingUtilities.invokeLater(() -> {
                    if (err != null) {
                        Throwable c = err.getCause() != null ? err.getCause() : err;
                        app.notify("Could not download sources: " + c.getMessage());
                    } else if (found.isEmpty()) {
                        app.notify("No sources jar was found for " + d.simpleName());
                    } else {
                        originalSource = found.get();
                        updateBanner();
                        showOriginalSource();
                    }
                }));
    }

    private JLabel link(String text, Runnable action) {
        JLabel l = new JLabel("<html><u>" + text + "</u></html>");
        l.setForeground(Theme.p().link());
        l.setFont(Theme.uiFont(Font.PLAIN, 13));
        l.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        l.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                action.run();
            }
        });
        return l;
    }

    private JComponent segmented() {
        JPanel seg = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0)) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int arc = Theme.RADIUS_CONTROL * 2;
                g2.setColor(Theme.p().elevated());
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
                g2.setColor(Theme.p().border());
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
                g2.dispose();
            }
        };
        seg.setOpaque(false);
        seg.setBorder(Ui.pad(3, 3, 3, 3));
        ButtonGroup group = new ButtonGroup();
        for (String m : List.of("Source", "Bytecode", "Hex", "Compare")) {
            JToggleButton b = new JToggleButton(m);
            b.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
            // The selected mode is a filled pill; $-references follow theme switches.
            b.putClientProperty(FlatClientProperties.STYLE, "toolbar.selectedBackground: $List.selectionBackground; arc: 12");
            b.setFont(Theme.uiFont(Font.PLAIN, Theme.FONT_BODY));
            b.setFocusable(false);
            b.setMargin(new java.awt.Insets(3, 12, 3, 12));
            b.setSelected(m.equals("Source"));
            b.addActionListener(e -> setMode(m));
            group.add(b);
            seg.add(b);
            modeButtons.add(b);
        }
        return seg;
    }

    public void setMode(String m) {
        if (m.equals("Compare")) {
            SourceDocument d = doc;
            if (d != null) {
                app.compare(d, source.caretSourceLine());
            }
            selectModeButton(mode);
            return;
        }
        mode = m;
        selectModeButton(m);
        cards.show(content, m);
        if (m.equals("Bytecode")) {
            loadBytecode();
            syncBytecodeToSource();
        }
        listener.viewChanged(this);
    }

    private void selectModeButton(String m) {
        for (JToggleButton b : modeButtons) {
            b.setSelected(b.getText().equals(m));
        }
    }

    public String mode() {
        return mode;
    }

    /** Ctrl+Shift+B. */
    public void toggleSourceBytecode() {
        setMode(mode.equals("Source") ? "Bytecode" : "Source");
    }

    private void syncBytecodeToSource() {
        SourceDocument d = doc;
        SourceDocument b = bytecodeDoc;
        if (d == null || b == null) {
            return;
        }
        int orig = d.lineMap().originalLineOf(source.caretSourceLine());
        if (orig > 0) {
            int bl = b.lineMap().outputLineOf(orig);
            if (bl > 0) {
                bytecode.setCaretSourceLine(bl, true);
            }
        }
    }

    // ------------------------------------------------------------------ engine

    /** Alt+E: pick an engine for this class. */
    public void chooseEngine() {
        JPopupMenu menu = new JPopupMenu();
        for (DecompilerEngine e : app.lens().engines().all()) {
            if (!e.producesJava()) {
                continue;
            }
            JMenuItem it = new javax.swing.JRadioButtonMenuItem(e.displayName(), e.id().equals(engineId));
            it.addActionListener(a -> setEngine(e.id()));
            menu.add(it);
        }
        menu.show(bannerText, 0, bannerText.getHeight());
    }

    public void setEngine(String id) {
        if (id.equals(engineId)) {
            return;
        }
        engineId = id;
        pendingSourceLine = source.caretSourceLine();
        source.setContent("// Decompiling with " + id + " …", List.of());
        load();
    }

    public String engineId() {
        return engineId;
    }

    /** Decompiles again (after a setting such as realign changed), keeping the caret on the same original line. */
    public void reload() {
        SourceDocument d = doc;
        int caret = source.caretSourceLine();
        int orig = d == null ? 0 : d.lineMap().originalLineOf(caret);
        if (orig > 0) {
            pendingOriginalLine = orig;
        } else {
            pendingSourceLine = caret;
        }
        load();
    }

    // ------------------------------------------------------------------ navigation

    public SourceDocument document() {
        return doc;
    }

    public List<Members.Line> members() {
        return members.lines();
    }

    public SourceView sourceView() {
        return source;
    }

    /** Moves the caret to an original line once the source is loaded. */
    public void goToOriginalLine(int originalLine) {
        SourceDocument d = doc;
        if (d == null) {
            pendingOriginalLine = originalLine;
            return;
        }
        int out = d.lineMap().outputLineOf(originalLine);
        if (out > 0) {
            source.setCaretSourceLine(out, true);
        }
    }

    /** Moves the caret to a type or member declaration once the source is loaded. */
    public void goToTarget(Target t) {
        SourceDocument d = doc;
        if (d == null) {
            pendingTarget = t;
            return;
        }
        int origLine = t.sym() != null ? t.sym().line() : 0;
        int line = DeclarationFinder.find(d, t.internalName(), t.memberName(), t.memberDesc(), origLine);
        if (line <= 0 && t.memberName() != null && !t.internalName().equals(d.internalName())) {
            line = DeclarationFinder.find(d, t.internalName(), null, null, 0);
        }
        if (line > 0) {
            String name = t.memberName() == null ? Signatures.simpleTypeName(t.internalName())
                    : "<init>".equals(t.memberName()) ? Signatures.simpleTypeName(t.internalName()) : t.memberName();
            name = name.substring(name.lastIndexOf('.') + 1);
            selectNameOnLine(line, name);
        }
    }

    private void selectNameOnLine(int line, String name) {
        String[] lines = doc.lines();
        int off = 0;
        for (int i = 0; i < line - 1 && i < lines.length; i++) {
            off += lines[i].length() + 1;
        }
        String l = lines[Math.min(line, lines.length) - 1];
        Matcher m = Pattern.compile("\\b" + Pattern.quote(name) + "\\b").matcher(l);
        if (m.find()) {
            source.select(off + m.start(), off + m.end());
        } else {
            source.setCaretSourceLine(line, true);
        }
    }

    /** Highlights every match of {@code p} in the source view, once the class has loaded (Search results). */
    public void highlightAll(Pattern p) {
        if (doc == null) {
            pendingHighlight = p;
        } else {
            source.markAll(p);
        }
    }

    private void applyPending() {
        if (pendingHighlight != null) {
            Pattern p = pendingHighlight;
            pendingHighlight = null;
            source.markAll(p);
        }
        if (pendingTarget != null) {
            Target t = pendingTarget;
            pendingTarget = null;
            goToTarget(t);
        } else if (pendingOriginalLine > 0) {
            int l = pendingOriginalLine;
            pendingOriginalLine = 0;
            goToOriginalLine(l);
        } else if (pendingSourceLine > 0) {
            int l = pendingSourceLine;
            pendingSourceLine = 0;
            source.setCaretSourceLine(l, true);
        }
    }

    /** Ctrl+B / Ctrl+Click: go to the declaration at a source offset. */
    public void goToDeclarationAt(int sourceOffset) {
        SourceDocument d = doc;
        if (d == null) {
            return;
        }
        List<Target> targets = app.lens().resolver().resolve(d, sourceOffset);
        if (targets.isEmpty()) {
            app.notify("No declaration found here. Put the caret on a class, method or field name.");
            return;
        }
        app.openTargets(targets, source.area());
    }

    public void goToDeclarationAtCaret() {
        goToDeclarationAt(source.caretSourceOffset());
    }

    private QuickInfo quickInfoPopup;

    /** Shows the quick-info card for the symbol at the caret. */
    public void showQuickInfoAtCaret() {
        if (quickInfoPopup != null) {
            // With a selection (e.g. a find match) use its start: the caret sits after the identifier.
            CodeArea a = source.area();
            int off = a.getSelectionStart() < a.getSelectionEnd() ? source.toSourceOffset(a.getSelectionStart())
                    : source.caretSourceOffset();
            quickInfoPopup.showAt(Math.max(0, off));
        }
    }

    /** Usage counts by symbol, computed once per editor for the hover card. */
    private final java.util.Map<Sym, java.util.concurrent.CompletableFuture<String>> usageCounts =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** The hover card for the symbol at a source offset, or null. */
    private QuickInfo.Card quickInfo(int off) {
        SourceDocument d = doc;
        if (d == null || !d.java()) {
            return null;
        }
        int[] id = com.javalens.core.nav.JavaText.identifierAt(d.text(), off);
        if (id == null) {
            return null;
        }
        List<Target> targets = app.lens().resolver().resolve(d, off);
        if (targets.isEmpty()) {
            return null;
        }
        Target t = targets.get(0);
        Sym s = t.sym();
        String more = targets.size() > 1 ? targets.size() + " candidates" : null;
        if (s == null) {
            String kind = t.kind().name().toLowerCase(java.util.Locale.ROOT);
            return new QuickInfo.Card(id[0], id[1], com.javalens.ui.icons.Icons.kind(t.kind()), t.label(),
                    kind + " · not in the index (JDK or a missing library)", more, null);
        }
        boolean type = s.kind().isType();
        String suffix = Signatures.typeSuffix(s);
        String title = type ? Signatures.javaName(s.owner())
                : Signatures.nameWithParams(s) + (suffix.isEmpty() ? "" : " : " + suffix);
        String subtitle = type ? s.kind().name().toLowerCase(java.util.Locale.ROOT)
                : "in " + Signatures.javaName(s.owner());
        String detail = s.archive().name() + (s.line() > 0 ? " · line " + s.line() : "") + (more == null ? "" : " · " + more);
        java.util.concurrent.CompletableFuture<String> count = usageCounts.computeIfAbsent(s, sym ->
                java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                    int n = app.lens().workspace().index().usages(sym, () -> false).size();
                    return n == 1 ? "1 usage" : n + " usages";
                }));
        return new QuickInfo.Card(id[0], id[1], com.javalens.ui.icons.Icons.kind(s.kind(), s.flags()), title, subtitle, detail, count);
    }

    /**
     * Reference to the symbol at the caret: {@code pkg.Type#member} (or the qualified name when
     * {@code qualified} is false), or {@code pkg.Type:line} when there is no symbol.
     */
    public String referenceAtCaret(boolean qualified) {
        return referenceFor(symbolAtCaret(), qualified);
    }

    /** {@link #referenceAtCaret} for a given symbol (null gives {@code pkg.Type:line}). */
    public String referenceFor(Sym s, boolean qualified) {
        if (s != null) {
            return qualified ? com.javalens.ui.common.editor.Symbols.reference(s) : Signatures.qualified(s);
        }
        String self = entry.path().replace('/', '.');
        self = self.endsWith(".class") ? self.substring(0, self.length() - 6) : self;
        return self + ":" + source.caretSourceLine();
    }

    /** The indexed symbol at the caret (for Alt+F7, Ctrl+H, Ctrl+Alt+H), or null when there is none. */
    public Sym symbolAtCaret() {
        com.javalens.core.nav.SymbolResolver.UsageTarget t = usageTargetAtCaret();
        return t == null ? null : t.sym();
    }

    /**
     * What Find Usages acts on at the caret: a declaration on this line gives exactly that member
     * (the right overload); otherwise the resolver decides (fields stay fields, locals give their type).
     */
    public com.javalens.core.nav.SymbolResolver.UsageTarget usageTargetAtCaret() {
        return usageTargetAt(source.caretSourceOffset());
    }

    /** {@link #usageTargetAtCaret()} at a source offset. */
    public com.javalens.core.nav.SymbolResolver.UsageTarget usageTargetAt(int off) {
        SourceDocument d = doc;
        if (d == null || !d.java()) {
            return null;
        }
        int[] id = com.javalens.core.nav.JavaText.identifierAt(d.text(), off);
        if (id == null) {
            return null;
        }
        String word = d.text().substring(id[0], id[1]);
        int line = lineOfOffset(d.text(), id[0]);
        Sym declared = members.declared(line, word);
        if (declared != null) {
            return new com.javalens.core.nav.SymbolResolver.UsageTarget(declared, null);
        }
        return app.lens().resolver().usageTarget(d, off);
    }

    private static int lineOfOffset(String text, int off) {
        int line = 1;
        for (int i = 0; i < off && i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                line++;
            }
        }
        return line;
    }

    /** The declared member whose declaration is nearest above the line. */
    public Members.Line memberAt(int line) {
        return members.at(line);
    }

    private void updateCrumbs(int line) {
        Archive a = entry.archive();
        String pkg = doc != null ? doc.packageName() : "";
        String cls = doc != null ? doc.simpleName() : entry.name();
        Members.Line m = memberAt(line);
        String member = m != null && m.sym().kind().isMember() ? m.sym().name() : null;
        String sep = " <font color='" + Ui.hex(Theme.p().textFaint()) + "'>›</font> ";
        StringBuilder sb = new StringBuilder("<html><nobr>").append(Ui.html(a.name()));
        if (!pkg.isEmpty()) {
            sb.append(sep).append(Ui.html(pkg));
        }
        sb.append(sep).append(Ui.html(cls));
        if (member != null) {
            sb.append(sep).append("<font color='").append(Ui.hex(Theme.p().text())).append("'>").append(Ui.html(member)).append("</font>");
        }
        crumbs.setText(sb.append("</nobr></html>").toString());
    }

    private String frameTooltip(int displayOffset) {
        SourceDocument b = bytecodeDoc;
        byte[] bytes = classBytes;
        if (b == null || bytes == null) {
            return null;
        }
        int off = bytecode.toSourceOffset(displayOffset);
        if (off < 0) {
            return null;
        }
        String text = b.text();
        int ls = text.lastIndexOf('\n', Math.max(0, off - 1)) + 1;
        int le = text.indexOf('\n', off);
        String line = text.substring(ls, le < 0 ? text.length() : le);
        if (!line.startsWith("    ") || line.isBlank()) {
            return null;
        }
        com.javalens.ui.common.editor.Frames.FrameInfo fi = com.javalens.ui.common.editor.Frames.frameAt(text, bytes, ls, line.strip());
        if (fi == null) {
            return null;
        }
        return "<html><b>Frame at " + Ui.html(fi.insn()) + "</b><br>Locals: " + Ui.html(fi.locals()) + "<br>Stack: "
                + Ui.html(fi.stack()) + "</html>";
    }

    // ------------------------------------------------------------------ EditorTab

    @Override
    public Entry entry() {
        return entry;
    }

    @Override
    public String title() {
        String n = entry.name();
        return n.endsWith(".class") ? n.substring(0, n.length() - 6) : n;
    }

    @Override
    public Icon icon() {
        WorkspaceIndex idx = app.lens().workspace().index();
        String internal = entry.archive().internalNameOf(entry);
        if (internal != null) {
            var t = idx.findType(internal);
            if (t.isPresent()) {
                return Icons.kind(t.get().kind(), t.get().flags());
            }
        }
        return Icons.kind(SymbolKind.CLASS);
    }

    @Override
    public JComponent component() {
        return this;
    }

    @Override
    public int caretLine() {
        return source.caretSourceLine();
    }

    @Override
    public void goToLine(int line) {
        if (doc == null) {
            pendingSourceLine = line;
        } else {
            source.setCaretSourceLine(line, true);
        }
    }

    @Override
    public String breadcrumb() {
        StringBuilder sb = new StringBuilder();
        for (Archive a = entry.archive(); a != null; a = a.parent()) {
            sb.insert(0, a.name() + " › ");
        }
        return sb + title();
    }

    @Override
    public void focusEditor() {
        if (mode.equals("Bytecode")) {
            bytecode.area().requestFocusInWindow();
        } else {
            source.area().requestFocusInWindow();
        }
    }

    @Override
    public CodeArea textArea() {
        return mode.equals("Bytecode") ? bytecode.area() : source.area();
    }

    @Override
    public SourceView activeView() {
        return mode.equals("Bytecode") ? bytecode : mode.equals("Hex") ? null : source;
    }

    public JavaLens lens() {
        return app.lens();
    }

    /** Light-blue info strip under the breadcrumbs. */
    private static final class BannerPanel extends JPanel {
        BannerPanel() {
            setOpaque(true);
        }

        @Override
        protected void paintComponent(Graphics g) {
            g.setColor(Theme.p().infoBg());
            g.fillRect(0, 0, getWidth(), getHeight());
        }

        @Override
        public Dimension getPreferredSize() {
            Dimension d = super.getPreferredSize();
            return new Dimension(d.width, Math.max(d.height, 38));
        }
    }

    /** For status: whether the document is loaded. */
    public boolean isLoaded() {
        return doc != null;
    }

    static String safe(IOException e) {
        return e.getMessage() == null ? e.toString() : e.getMessage();
    }
}

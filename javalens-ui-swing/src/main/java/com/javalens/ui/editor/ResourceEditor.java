package com.javalens.ui.editor;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.Entry;
import com.javalens.core.TaskScheduler;
import com.javalens.ui.App;
import com.javalens.ui.Ui;
import com.javalens.ui.common.editor.TextLinks;
import com.javalens.ui.icons.Icons;
import com.javalens.ui.theme.Theme;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;

import javax.imageio.ImageIO;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

/** Viewer for non-class entries: XML, properties, manifests, JSON, SQL, …, images, or hex. */
public final class ResourceEditor extends JPanel implements EditorTab {
    private final App app;
    private final Entry entry;
    private SourceView text;
    private int pendingLine;
    private boolean loaded;
    private final List<Runnable> onLoad = new java.util.ArrayList<>();

    public ResourceEditor(App app, Entry entry) {
        super(new BorderLayout());
        this.app = app;
        this.entry = entry;
        JLabel loading = Ui.muted("Loading " + entry.name() + " …");
        loading.setHorizontalAlignment(SwingConstants.CENTER);
        add(loading, BorderLayout.CENTER);
        app.lens().scheduler().submit(TaskScheduler.Priority.DECOMPILE, () -> entry.open().readAll())
                .whenComplete((bytes, err) -> SwingUtilities.invokeLater(() -> {
                    removeAll();
                    if (err != null) {
                        add(Ui.muted("Cannot read " + entry.path() + ": " + err.getMessage()), BorderLayout.CENTER);
                    } else {
                        add(viewFor(bytes), BorderLayout.CENTER);
                    }
                    revalidate();
                    repaint();
                    loaded = true;
                    if (text != null && pendingLine > 0) {
                        text.setCaretSourceLine(pendingLine, true);
                    }
                    pendingLine = 0;
                    onLoad.forEach(Runnable::run);
                    onLoad.clear();
                }));
    }

    /** Runs {@code r} once the content is shown (now, if it already is). */
    public void whenLoaded(Runnable r) {
        if (loaded) {
            r.run();
        } else {
            onLoad.add(r);
        }
    }

    private JComponent viewFor(byte[] bytes) {
        String n = entry.name().toLowerCase(Locale.ROOT);
        if (n.endsWith(".png") || n.endsWith(".gif") || n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".bmp")) {
            try {
                BufferedImage img = ImageIO.read(new ByteArrayInputStream(bytes));
                if (img != null) {
                    JLabel l = new JLabel(new ImageIcon(img));
                    l.setHorizontalAlignment(SwingConstants.CENTER);
                    JScrollPane sp = new JScrollPane(l);
                    sp.setBorder(null);
                    return sp;
                }
            } catch (java.io.IOException ignored) {
                // fall through to hex
            }
        }
        if (looksBinary(bytes)) {
            HexView h = new HexView();
            h.setData(bytes);
            return HexView.scrollable(h);
        }
        text = new SourceView(styleFor(n));
        String content = new String(bytes, StandardCharsets.UTF_8).replace("\r\n", "\n");
        text.setContent(content, List.of());
        text.area().setBackground(Theme.p().editorBg());
        text.onContextMenu((e, off, hint) -> app.showEditorMenu(e.getComponent(), e.getX(), e.getY(), null));
        if (n.endsWith(".java")) {
            installJavaNavigation(content);
            return text;
        }
        installLinks(content);
        return text;
    }

    // ------------------------------------------------------------------ .java sources

    private com.javalens.core.SourceDocument javaDoc;

    /**
     * A {@code .java} source navigates like decompiled code: Ctrl+click (or Go to Declaration)
     * resolves names through its imports, its package and the index. When the class is also open
     * as bytecode, a bar offers the decompiled view.
     */
    private void installJavaNavigation(String content) {
        javaDoc = com.javalens.ui.common.editor.JavaSource.document(entry, content);
        String internal = javaDoc.internalName();
        text.setLinks(new SourceView.Links() {
            @Override
            public int[] linkAt(int off) {
                int[] id = com.javalens.core.nav.JavaText.identifierAt(content, off);
                if (id == null) {
                    return null;
                }
                return app.lens().resolver().resolve(javaDoc, off).isEmpty() ? null : id;
            }

            @Override
            public void open(int off) {
                List<com.javalens.core.nav.Target> t = app.lens().resolver().resolve(javaDoc, off);
                if (!t.isEmpty()) {
                    app.markNavigation();
                    app.openTargets(t, text.area());
                }
            }
        });
        app.lens().scheduler().submit(TaskScheduler.Priority.SEARCH, () -> app.lens().workspace().index().findTypes(internal))
                .thenAccept(types -> SwingUtilities.invokeLater(() -> {
                    if (types.isEmpty()) {
                        return;
                    }
                    InfoBar bar = new InfoBar("file-code").text("Original source of " + internal.replace('/', '.') + ".")
                            .link("Show decompiled", "Open the class file's decompiled code (Ctrl+Alt+J)", this::showDecompiled);
                    add(bar, BorderLayout.NORTH);
                    revalidate();
                }));
    }

    /** For .java sources: the document used for navigation, or null. */
    public com.javalens.core.SourceDocument javaDocument() {
        return javaDoc;
    }

    /** Opens the decompiled class of this source at the same line. */
    public void showDecompiled() {
        if (javaDoc != null) {
            app.openClassAtOriginalLine(javaDoc.internalName(), entry.archive(), caretLine());
        }
    }

    // ------------------------------------------------------------------ links

    private volatile TextLinks links = TextLinks.NONE;

    /**
     * Class names in web.xml, ejb-jar.xml, Spring XML, MANIFEST and services files, and stack
     * frames in logs, become Ctrl+click links (as in JD-GUI). Found off the UI thread; only
     * classes and files that exist are linked. Hovering shows where a link goes.
     */
    private void installLinks(String content) {
        app.lens().scheduler().submit(TaskScheduler.Priority.SEARCH, () -> TextLinks.find(app.lens(), entry, content))
                .thenAccept(found -> SwingUtilities.invokeLater(() -> {
                    if (found.all().isEmpty() || text == null) {
                        return;
                    }
                    links = found;
                    text.setLinks(new SourceView.Links() {
                        @Override
                        public int[] linkAt(int off) {
                            TextLinks.Link l = links.at(off);
                            return l == null ? null : new int[]{l.start(), l.end()};
                        }

                        @Override
                        public void open(int off) {
                            TextLinks.Link l = links.at(off);
                            if (l != null) {
                                app.markNavigation();
                                follow(l.goal());
                            }
                        }
                    });
                    text.area().setToolTipSupplier((ta, e) -> {
                        TextLinks.Link l = links.at(ta.viewToModel2D(e.getPoint()));
                        return l == null ? null : "<html>" + Ui.html(l.tip()) + "<br><font color='"
                                + Ui.hex(Theme.p().textMuted()) + "'>Ctrl+Click to open</font></html>";
                    });
                }));
    }

    private void follow(TextLinks.Goal goal) {
        if (goal instanceof TextLinks.ToSymbol t) {
            app.openSym(t.sym());
        } else if (goal instanceof TextLinks.ToFile f) {
            app.openEntry(f.entry());
        } else if (goal instanceof TextLinks.ToLine l) {
            app.openClassAtOriginalLine(l.internalName(), entry.archive(), l.line());
        }
    }

    private static final java.util.Map<String, String> STYLES = styles();

    private static java.util.Map<String, String> styles() {
        java.util.Map<String, String> m = new java.util.HashMap<>();
        for (String x : List.of("xml", "xsd", "wsdl", "tld", "xhtml", "fxml", "jspx", "tagx", "xsl", "xslt", "xmi",
                "jrxml", "wsdd", "svg", "jnlp", "pom", "classpath", "project")) {
            m.put(x, SyntaxConstants.SYNTAX_STYLE_XML);
        }
        for (String x : List.of("properties", "mf", "list", "factories", "imports", "sf", "policy")) {
            m.put(x, SyntaxConstants.SYNTAX_STYLE_PROPERTIES_FILE);
        }
        for (String x : List.of("jsp", "jspf", "tag")) {
            m.put(x, SyntaxConstants.SYNTAX_STYLE_JSP);
        }
        for (String x : List.of("html", "htm", "vm", "ftl", "mustache")) {
            m.put(x, SyntaxConstants.SYNTAX_STYLE_HTML);
        }
        m.put("json", SyntaxConstants.SYNTAX_STYLE_JSON_WITH_COMMENTS);
        m.put("sql", SyntaxConstants.SYNTAX_STYLE_SQL);
        m.put("dtd", SyntaxConstants.SYNTAX_STYLE_DTD);
        m.put("css", SyntaxConstants.SYNTAX_STYLE_CSS);
        m.put("less", SyntaxConstants.SYNTAX_STYLE_LESS);
        m.put("scss", SyntaxConstants.SYNTAX_STYLE_CSS);
        m.put("js", SyntaxConstants.SYNTAX_STYLE_JAVASCRIPT);
        m.put("ts", SyntaxConstants.SYNTAX_STYLE_TYPESCRIPT);
        m.put("yml", SyntaxConstants.SYNTAX_STYLE_YAML);
        m.put("yaml", SyntaxConstants.SYNTAX_STYLE_YAML);
        m.put("java", CodeArea.STYLE_JAVA);
        m.put("groovy", SyntaxConstants.SYNTAX_STYLE_GROOVY);
        m.put("gradle", SyntaxConstants.SYNTAX_STYLE_GROOVY);
        m.put("kt", SyntaxConstants.SYNTAX_STYLE_KOTLIN);
        m.put("scala", SyntaxConstants.SYNTAX_STYLE_SCALA);
        m.put("sh", SyntaxConstants.SYNTAX_STYLE_UNIX_SHELL);
        m.put("bat", SyntaxConstants.SYNTAX_STYLE_WINDOWS_BATCH);
        m.put("cmd", SyntaxConstants.SYNTAX_STYLE_WINDOWS_BATCH);
        m.put("ps1", SyntaxConstants.SYNTAX_STYLE_POWERSHELL);
        m.put("py", SyntaxConstants.SYNTAX_STYLE_PYTHON);
        m.put("md", SyntaxConstants.SYNTAX_STYLE_MARKDOWN);
        m.put("ini", SyntaxConstants.SYNTAX_STYLE_INI);
        m.put("conf", SyntaxConstants.SYNTAX_STYLE_INI);
        m.put("cfg", SyntaxConstants.SYNTAX_STYLE_INI);
        m.put("toml", SyntaxConstants.SYNTAX_STYLE_INI);
        m.put("csv", SyntaxConstants.SYNTAX_STYLE_CSV);
        m.put("proto", SyntaxConstants.SYNTAX_STYLE_PROTO);
        return m;
    }

    static String styleFor(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.contains("meta-inf/services/") || n.equals("dockerfile")) {
            return n.equals("dockerfile") ? SyntaxConstants.SYNTAX_STYLE_DOCKERFILE : SyntaxConstants.SYNTAX_STYLE_NONE;
        }
        int dot = n.lastIndexOf('.');
        return dot < 0 ? SyntaxConstants.SYNTAX_STYLE_NONE
                : STYLES.getOrDefault(n.substring(dot + 1), SyntaxConstants.SYNTAX_STYLE_NONE);
    }

    private static boolean looksBinary(byte[] b) {
        int n = Math.min(b.length, 4096);
        int ctrl = 0;
        for (int i = 0; i < n; i++) {
            int c = b[i] & 0xFF;
            if (c == 0) {
                return true;
            }
            if (c < 9 || (c > 13 && c < 32)) {
                ctrl++;
            }
        }
        return n > 0 && ctrl * 10 > n;
    }

    @Override
    public Entry entry() {
        return entry;
    }

    @Override
    public String title() {
        return entry.name();
    }

    @Override
    public Icon icon() {
        return Icons.forEntry(entry);
    }

    @Override
    public JComponent component() {
        return this;
    }

    @Override
    public int caretLine() {
        return text == null ? 1 : text.caretSourceLine();
    }

    @Override
    public void goToLine(int line) {
        if (text != null) {
            text.setCaretSourceLine(line, true);
        } else if (!loaded) {
            pendingLine = line;
        }
    }

    @Override
    public String breadcrumb() {
        StringBuilder sb = new StringBuilder();
        for (Archive a = entry.archive(); a != null; a = a.parent()) {
            sb.insert(0, a.name() + " › ");
        }
        return sb + entry.path();
    }

    @Override
    public void focusEditor() {
        if (text != null) {
            text.area().requestFocusInWindow();
        }
    }

    @Override
    public CodeArea textArea() {
        return text == null ? null : text.area();
    }

    public SourceView textView() {
        return text;
    }

    @Override
    public SourceView activeView() {
        return text;
    }
}

package com.javalens.index.query;

import com.javalens.index.Segment;
import com.javalens.index.SymbolKind;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Class and file references in configuration files, as JD-GUI links them: Spring XML
 * {@code class="…"}, web.xml servlet/filter/listener classes and JSP pages, ejb-jar.xml bean
 * classes and interfaces, faces-config and persistence.xml classes, MANIFEST {@code Main-Class},
 * {@code META-INF/services} providers, {@code spring.factories} and auto-configuration imports.
 *
 * <p>One scanner serves the editor (exact columns in the full text) and the index. The index
 * needs no extra data: descriptor lines are already stored as {@link SymbolKind#TEXT} symbols, so
 * {@link #table(Segment)} derives an archive's references from them on first use and keeps them
 * as long as the segment lives. Indexing does no extra work.
 */
public final class ConfigRefs {
    /** What a reference points to. */
    public enum Target {
        CLASS,
        /** A file in the same module, e.g. a JSP page or a tag library descriptor. */
        FILE
    }

    /**
     * A reference inside one line.
     *
     * @param start column of the value's first character
     * @param end   column after the value
     * @param key   the element, attribute or header naming it, e.g. {@code servlet-class}
     * @param value class name in Java form ({@code com.acme.Foo}) or a file path
     */
    public record Span(int start, int end, String key, String value, Target target) {
        /** The JVM internal name of a class target. */
        public String internalName() {
            return value.replace('.', '/');
        }
    }

    /** A span placed in a whole text: offset of the value and its 1-based line. */
    public record TextSpan(int offset, int line, Span span) {
        public int length() {
            return span.end() - span.start();
        }
    }

    /**
     * A reference found through the index.
     *
     * @param sym      the TEXT symbol of the line (the RESOURCE symbol for a services file's own name)
     * @param line     1-based line in the file
     */
    public record Ref(int sym, String entryPath, int line, String key, String value, Target target) {
        public String internalName() {
            return value.replace('.', '/');
        }

        public String simpleName() {
            String v = value;
            return v.substring(Math.max(v.lastIndexOf('.'), v.lastIndexOf('$')) + 1);
        }

        /** Short file name, e.g. {@code web.xml}. */
        public String fileName() {
            return entryPath.substring(entryPath.lastIndexOf('/') + 1);
        }
    }

    /** All references of one archive. */
    public static final class Table {
        private final List<Ref> refs;
        private final Map<String, List<Ref>> byClass = new HashMap<>();

        Table(List<Ref> refs) {
            this.refs = List.copyOf(refs);
            for (Ref r : this.refs) {
                if (r.target() == Target.CLASS) {
                    byClass.computeIfAbsent(r.internalName(), k -> new ArrayList<>(2)).add(r);
                }
            }
        }

        public List<Ref> all() {
            return refs;
        }

        /** References to a class by internal name ({@code com/acme/Foo}, {@code com/acme/Foo$Inner}). */
        public List<Ref> toClass(String internalName) {
            return byClass.getOrDefault(internalName, List.of());
        }

        public int size() {
            return refs.size();
        }
    }

    /** Kinds of files the scanner understands. */
    public enum FileKind {
        XML, MANIFEST, SERVICES, PROPERTIES, CLASS_LIST, NONE
    }

    private static final Pattern FQCN = Pattern.compile("[A-Za-z_$][\\w$]*(?:\\.[A-Za-z_$][\\w$]*)+");
    private static final Pattern ATTR = Pattern.compile(
            "(?<![\\w.:-])(class|classname|class-name|implementation-class|interface-class)\\s*=\\s*([\"'])\\s*([^\"'<>]*?)\\s*\\2",
            Pattern.CASE_INSENSITIVE);
    /** {@code <name attrs>value</name>} on one line. */
    private static final Pattern ELEMENT = Pattern.compile("<([A-Za-z][\\w.:-]*)(?:\\s[^<>]*)?>([^<]*)</\\1\\s*>");
    /** A line holding only an opening tag: the value is on the next line. */
    private static final Pattern OPEN_ONLY = Pattern.compile("^\\s*<([A-Za-z][\\w.:-]*)(?:\\s[^<>]*)?>\\s*$");
    private static final Pattern MANIFEST_CLASS = Pattern.compile(
            "^(Main-Class|Start-Class|Premain-Class|Agent-Class|Launcher-Agent-Class)\\s*:\\s*(\\S+)\\s*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern TOKEN = Pattern.compile("[^\\s,;=:\\\\]+");

    /** Elements whose text is a class name (besides every {@code *-class} and {@code *-interface} element). */
    private static final Set<String> CLASS_ELEMENTS = Set.of(
            "home", "remote", "local", "local-home", "business-local", "business-remote", "messaging-type", "provider",
            "class", "service-endpoint", "service-interface", "phase-listener", "action-listener", "navigation-handler",
            "view-handler", "state-manager", "el-resolver", "property-resolver", "variable-resolver", "resource-handler",
            "exception-handler-factory", "faces-context-factory", "render-kit-factory", "lifecycle-factory",
            "application-factory", "param-value", "value", "env-entry-type", "res-type", "message-destination-type",
            "provider-class");
    /** Elements whose text is a file in the module. */
    private static final Set<String> FILE_ELEMENTS = Set.of(
            "jsp-file", "welcome-file", "taglib-location", "form-login-page", "form-error-page", "location",
            "include-prelude", "include-coda");

    private static final Map<Segment, Table> CACHE = Collections.synchronizedMap(new WeakHashMap<>());

    private ConfigRefs() {
    }

    /** Which scanner applies to an entry path. */
    public static FileKind kindOf(String entryPath) {
        String p = entryPath.toLowerCase(Locale.ROOT);
        String name = p.substring(p.lastIndexOf('/') + 1);
        if (p.startsWith("meta-inf/services/") || p.contains("/meta-inf/services/")) {
            return name.isEmpty() || name.contains(".") && !FQCN.matcher(name).matches() ? FileKind.NONE : FileKind.SERVICES;
        }
        if (name.equals("manifest.mf")) {
            return FileKind.MANIFEST;
        }
        if (name.endsWith(".xml") || name.endsWith(".xmi") || name.endsWith(".tld") || name.endsWith(".jsp")
                || name.endsWith(".jspx") || name.endsWith(".xhtml") || name.endsWith(".wsdd")) {
            return FileKind.XML;
        }
        if (name.endsWith(".imports")) {
            return FileKind.CLASS_LIST;
        }
        if (name.endsWith(".factories") || name.endsWith(".properties")) {
            return FileKind.PROPERTIES;
        }
        return FileKind.NONE;
    }

    /** True for files that can hold references. */
    public static boolean isConfigFile(String entryPath) {
        return kindOf(entryPath) != FileKind.NONE;
    }

    /** Stateful line scanner: XML values may sit on the line after their opening tag. */
    public static final class Scanner {
        private final FileKind kind;
        private String pending;

        public Scanner(String entryPath) {
            this.kind = kindOf(entryPath);
        }

        public FileKind kind() {
            return kind;
        }

        /** References in one line (columns relative to {@code line}). */
        public List<Span> scan(String line) {
            return switch (kind) {
                case XML -> xml(line);
                case MANIFEST -> manifest(line);
                case SERVICES, CLASS_LIST -> classPerLine(line, kind == FileKind.SERVICES ? "service provider" : "auto-configuration");
                case PROPERTIES -> properties(line);
                case NONE -> List.of();
            };
        }

        private List<Span> xml(String line) {
            String expect = pending;
            pending = null;
            if (line.indexOf('<') < 0) {
                if (expect != null) {
                    int s = firstNonSpace(line);
                    int e = lastNonSpace(line);
                    if (s < e) {
                        Span sp = element(expect, line.substring(s, e), s);
                        return sp == null ? List.of() : List.of(sp);
                    }
                }
                return List.of();
            }
            List<Span> out = new ArrayList<>(1);
            if (line.indexOf('=') >= 0 && line.indexOf("lass") >= 0) {
                Matcher m = ATTR.matcher(line);
                while (m.find()) {
                    String v = m.group(3);
                    if (FQCN.matcher(v).matches()) {
                        out.add(new Span(m.start(3), m.end(3), m.group(1).toLowerCase(Locale.ROOT), v, Target.CLASS));
                    }
                }
            }
            if (line.indexOf("</") >= 0) {
                if (!hasInterestingTag(line)) {
                    return out; // most lines of UI and data XML: no regex at all
                }
                Matcher m = ELEMENT.matcher(line);
                while (m.find()) {
                    String raw = m.group(2);
                    int s = firstNonSpace(raw);
                    int e = lastNonSpace(raw);
                    if (s < e) {
                        Span sp = element(m.group(1), raw.substring(s, e), m.start(2) + s);
                        if (sp != null) {
                            out.add(sp);
                        }
                    }
                }
            } else {
                Matcher m = OPEN_ONLY.matcher(line);
                if (m.matches()) {
                    pending = m.group(1);
                }
            }
            return out;
        }

        /** Cheap pre-check: does any closing tag name an element that can hold a class or file? */
        private static boolean hasInterestingTag(String line) {
            int i = line.indexOf("</");
            while (i >= 0) {
                int s = i + 2;
                int e = s;
                while (e < line.length() && line.charAt(e) != '>' && !Character.isWhitespace(line.charAt(e))) {
                    e++;
                }
                if (e > s) {
                    String tag = line.substring(s, e);
                    if (interesting(tag.substring(tag.indexOf(':') + 1).toLowerCase(Locale.ROOT))) {
                        return true;
                    }
                }
                i = line.indexOf("</", e);
            }
            return false;
        }

        private static boolean interesting(String local) {
            return FILE_ELEMENTS.contains(local) || local.endsWith("-class") || local.endsWith("-interface")
                    || local.endsWith("-type") || CLASS_ELEMENTS.contains(local);
        }

        private static Span element(String tag, String value, int start) {
            String local = tag.substring(tag.indexOf(':') + 1).toLowerCase(Locale.ROOT);
            if (FILE_ELEMENTS.contains(local)) {
                if (value.indexOf(' ') < 0 && !value.contains("${") && !value.startsWith("http")) {
                    return new Span(start, start + value.length(), local, value, Target.FILE);
                }
                return null;
            }
            boolean classy = local.endsWith("-class") || local.endsWith("-interface") || local.endsWith("-type")
                    && !local.equals("ejb-ref-type") || CLASS_ELEMENTS.contains(local);
            if (classy && FQCN.matcher(value).matches()) {
                return new Span(start, start + value.length(), local, value, Target.CLASS);
            }
            return null;
        }

        private static List<Span> manifest(String line) {
            Matcher m = MANIFEST_CLASS.matcher(line);
            if (m.find() && FQCN.matcher(m.group(2)).matches()) {
                return List.of(new Span(m.start(2), m.end(2), m.group(1), m.group(2), Target.CLASS));
            }
            return List.of();
        }

        private static List<Span> classPerLine(String line, String key) {
            int hash = line.indexOf('#');
            String body = hash >= 0 ? line.substring(0, hash) : line;
            int s = firstNonSpace(body);
            int e = lastNonSpace(body);
            if (s < e && FQCN.matcher(body.substring(s, e)).matches()) {
                return List.of(new Span(s, e, key, body.substring(s, e), Target.CLASS));
            }
            return List.of();
        }

        private static List<Span> properties(String line) {
            int s = firstNonSpace(line);
            if (s < 0 || line.charAt(s) == '#' || line.charAt(s) == '!') {
                return List.of();
            }
            int sep = -1;
            for (int i = s; i < line.length(); i++) {
                char c = line.charAt(i);
                if (c == '=' || c == ':') {
                    sep = i;
                    break;
                }
            }
            List<Span> out = new ArrayList<>(1);
            String key = sep < 0 ? "value" : line.substring(s, sep).strip();
            // spring.factories keys are interface names; ordinary properties keys are not classes.
            if (sep > 0 && FQCN.matcher(key).matches() && key.chars().filter(c -> c == '.').count() >= 2
                    && Character.isUpperCase(key.charAt(key.lastIndexOf('.') + 1))) {
                int ks = line.indexOf(key, s);
                out.add(new Span(ks, ks + key.length(), "factory", key, Target.CLASS));
            }
            Matcher m = TOKEN.matcher(line);
            m.region(sep < 0 ? s : sep + 1, line.length());
            while (m.find()) {
                String v = m.group();
                // A class: at least one package and an upper-case simple name (com.acme.Foo, not com.acme).
                if (FQCN.matcher(v).matches() && Character.isUpperCase(v.charAt(Math.max(v.lastIndexOf('.'), v.lastIndexOf('$')) + 1))) {
                    out.add(new Span(m.start(), m.end(), key, v, Target.CLASS));
                }
            }
            return out;
        }
    }

    /** References in a whole file, with offsets into {@code text} (the editor's links). */
    public static List<TextSpan> scanText(String entryPath, String text) {
        Scanner sc = new Scanner(entryPath);
        if (sc.kind() == FileKind.NONE) {
            return List.of();
        }
        List<TextSpan> out = new ArrayList<>();
        int start = 0;
        int lineNo = 0;
        int len = text.length();
        while (start <= len) {
            int end = text.indexOf('\n', start);
            if (end < 0) {
                end = len;
            }
            lineNo++;
            int lineEnd = end > start && text.charAt(end - 1) == '\r' ? end - 1 : end;
            for (Span s : sc.scan(text.substring(start, lineEnd))) {
                out.add(new TextSpan(start + s.start(), lineNo, s));
            }
            if (end == len) {
                break;
            }
            start = end + 1;
        }
        return out;
    }

    /** The archive's references, derived from its indexed text lines on first use and then cached. */
    public static Table table(Segment seg) {
        Table t = CACHE.get(seg);
        if (t == null) {
            t = build(seg);
            CACHE.put(seg, t);
        }
        return t;
    }

    static Table build(Segment seg) {
        List<Integer> files = new ArrayList<>();
        int n = seg.symbolCount();
        for (int sym = 0; sym < n; sym++) {
            if (seg.kind(sym) == SymbolKind.RESOURCE) {
                files.add(sym);
            }
        }
        // Side by side: a web application can have hundreds of thousands of files with millions of lines.
        return new Table(files.parallelStream().flatMap(file -> refsIn(seg, file).stream()).toList());
    }

    /** The lines of a file follow it in the symbol table. */
    private static List<Ref> refsIn(Segment seg, int file) {
        String path = seg.entryPath(file);
        Scanner sc = new Scanner(path);
        if (sc.kind() == FileKind.NONE) {
            return List.of();
        }
        List<Ref> refs = new ArrayList<>();
        if (sc.kind() == FileKind.SERVICES) {
            refs.add(new Ref(file, path, 1, "service interface", path.substring(path.lastIndexOf('/') + 1), Target.CLASS));
        }
        for (int sym = file + 1, n = seg.symbolCount(); sym < n && seg.kind(sym) == SymbolKind.TEXT && seg.parent(sym) == file; sym++) {
            for (Span s : sc.scan(seg.name(sym))) {
                refs.add(new Ref(sym, path, seg.line(sym), s.key(), s.value(), s.target()));
            }
        }
        return refs;
    }

    private static int firstNonSpace(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (!Character.isWhitespace(s.charAt(i))) {
                return i;
            }
        }
        return -1;
    }

    private static int lastNonSpace(String s) {
        for (int i = s.length(); i > 0; i--) {
            if (!Character.isWhitespace(s.charAt(i - 1))) {
                return i;
            }
        }
        return -1;
    }
}

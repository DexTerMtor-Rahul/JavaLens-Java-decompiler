package com.javalens.core;

import com.javalens.api.vfs.Entry;
import com.javalens.core.nav.DeclarationFinder;
import com.javalens.core.nav.Target;
import com.javalens.index.RefKind;
import com.javalens.index.Sym;
import com.javalens.index.Usage;

import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/** Find usages with source snippets taken from the decompiled line of each call site. */
public final class UsageService {
    /** Classes whose text is at hand. The decompiler has the others in its cache on disk. */
    private static final int DOCS = 16;
    /** A statement that spans more lines than this is rare. */
    private static final int SPAN = 6;

    private final JavaLens lens;
    private final Map<String, SourceDocument> docs = Collections.synchronizedMap(new LinkedHashMap<>(DOCS * 2, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, SourceDocument> eldest) {
            return size() > DOCS;
        }
    });

    UsageService(JavaLens lens) {
        this.lens = lens;
    }

    /** A usage plus the decompiled line it maps to. */
    public record UsageLine(Usage usage, int outputLine, String snippet) {
    }

    public List<Usage> usages(Sym target, BooleanSupplier cancelled) {
        return lens.workspace().index().usages(target, cancelled);
    }

    /** Decompiles the usage's class (cached) and returns the mapped line text. */
    public UsageLine withSnippet(Usage u) {
        Sym from = u.from();
        Optional<Entry> e = from.archive().archive().find(from.entryPath());
        if (e.isEmpty()) {
            return new UsageLine(u, 0, "");
        }
        if (from.kind().isResource()) {
            try {
                String[] lines = new String(e.get().open().readAll(), java.nio.charset.StandardCharsets.UTF_8).split("\n", -1);
                int ln = from.line();
                return new UsageLine(u, ln, ln > 0 && ln <= lines.length ? lines[ln - 1].strip() : "");
            } catch (IOException ex) {
                return new UsageLine(u, 0, "");
            }
        }
        try {
            Entry outer = lens.sources().outerEntry(e.get());
            String key = outer.archive().location() + "!/" + outer.path() + "#" + lens.settings().engine;
            SourceDocument doc = docs.get(key);
            if (doc == null) {
                doc = lens.sources().decompile(outer, lens.settings().engine); // not in the map's lock: it can take seconds
                docs.put(key, doc);
            }
            int out = u.line() <= 0 ? 0 : doc.lineMap().outputLineOf(u.line());
            String[] lines = doc.lines();
            int head = doc.java() && (out <= 0 || inHead(u)) ? declaration(doc, from) : 0;
            if (head > 0 && inHead(u)) {
                out = naming(lines, head, u);
                return new UsageLine(u, out, lines[out - 1].strip());
            }
            out = head > 0 ? head : out;
            out = from.kind().isLiteral() ? nearestText(lines, out, from.name()) : doc.java() ? nearestNaming(lines, out, u) : instruction(lines, out, u.detail());
            String line = out > 0 && out <= lines.length ? lines[out - 1].strip() : "";
            return new UsageLine(u, out, line.startsWith("LINENUMBER ") ? "" : line);
        } catch (IOException | RuntimeException ex) {
            return new UsageLine(u, 0, "");
        }
    }

    /**
     * The line that shows a string or number. A statement can go over several lines, and in
     * bytecode the line number stands before the instructions.
     */
    static int nearestText(String[] lines, int out, String text) {
        String part = plainPart(text);
        if (out <= 0 || part.isEmpty()) {
            return out;
        }
        for (int i = out; i <= Math.min(lines.length, out + SPAN * 4) && (i == out || !lines[i - 1].stripLeading().startsWith("LINENUMBER ")); i++) {
            if (lines[i - 1].contains(part)) {
                return i;
            }
        }
        for (int i = Math.min(out, lines.length); i >= Math.max(1, out - SPAN); i--) {
            if (lines[i - 1].contains(part)) {
                return i;
            }
        }
        return out;
    }

    /** The longest part of a text that is written in source as it is: without quotes, line ends and other things that are escaped. */
    private static String plainPart(String text) {
        String best = "";
        for (String p : text.split("[^\\x20-\\x7e]|[\"\\\\]")) {
            best = p.length() > best.length() ? p : best;
        }
        return best;
    }

    /** The instruction after a line number that names something. */
    private static int instruction(String[] lines, int out, String detail) {
        String name = detail == null ? "" : detail.substring(Math.max(detail.lastIndexOf('/'), detail.lastIndexOf('.')) + 1);
        for (int i = out + 1; out > 0 && !name.isEmpty() && i <= lines.length && !lines[i - 1].stripLeading().startsWith("LINENUMBER "); i++) {
            if (names(lines[i - 1], name)) {
                return i;
            }
        }
        return out;
    }

    /** Used in a declaration, also of a variable, and not in a statement: a class file has no line for that. */
    private static boolean inHead(Usage u) {
        return u.kind() == RefKind.TYPE_REF || u.kind() == RefKind.ANNOTATION;
    }

    /** The line that declares a member or type, or the field or method a text is in; 0 when it isn't found. */
    private static int declaration(SourceDocument doc, Sym s) {
        Sym d = s.kind().isLiteral() ? s.parent() : s;
        if (d == null) {
            return 0;
        }
        Target t = Target.of(d);
        int line = DeclarationFinder.find(doc, t.internalName(), t.memberName(), t.memberDesc(), d.line());
        return line <= doc.lines().length ? line : 0;
    }

    /**
     * The line of a declaration that names the type: annotations stand above, parameters can have lines
     * of their own, and the type of a variable stands in the body, which ends with a brace as far in as its head.
     */
    static int naming(String[] lines, int head, Usage u) {
        String simple = simpleName(u);
        if (simple.isEmpty() || names(lines[head - 1], simple)) {
            return head;
        }
        if (u.kind() == RefKind.ANNOTATION) {
            for (int i = head - 1; i >= Math.max(1, head - SPAN) && !lines[i - 1].isBlank(); i--) {
                if (names(lines[i - 1], simple)) {
                    return i;
                }
            }
            return head;
        }
        String first = lines[head - 1];
        String end = first.substring(0, first.length() - first.stripLeading().length()) + "}";
        for (int i = head; !first.stripTrailing().endsWith(";") && i < lines.length && !lines[i].startsWith(end); i++) {
            if (names(lines[i], simple)) {
                return i + 1;
            }
        }
        return head;
    }

    private static String simpleName(Usage u) {
        String d = u.detail() == null ? "" : u.detail().startsWith("@") ? u.detail().substring(1) : u.detail();
        return d.substring(Math.max(d.lastIndexOf('/'), Math.max(d.lastIndexOf('.'), d.lastIndexOf('$'))) + 1);
    }

    /**
     * Declared types (parameters, return types, throws, fields) and annotations carry the line of
     * the member's first statement, as bytecode has no line for a declaration. When the declaration
     * isn't found, this moves such a usage to the nearest line above (or just below) that names the type.
     */
    static int nearestNaming(String[] lines, int out, Usage u) {
        if (out <= 0 || out > lines.length || !inHead(u)) {
            return out;
        }
        String simple = simpleName(u);
        if (simple.isEmpty() || names(lines[out - 1], simple)) {
            return out;
        }
        for (int i = out - 1; i >= Math.max(1, out - 8); i--) {
            if (names(lines[i - 1], simple)) {
                return i;
            }
        }
        for (int i = out + 1; i <= Math.min(lines.length, out + 2); i++) {
            if (names(lines[i - 1], simple)) {
                return i;
            }
        }
        return out;
    }

    private static boolean names(String line, String simple) {
        int i = line.indexOf(simple);
        while (i >= 0) {
            int end = i + simple.length();
            boolean before = i == 0 || !Character.isJavaIdentifierPart(line.charAt(i - 1));
            boolean after = end >= line.length() || !Character.isJavaIdentifierPart(line.charAt(end));
            if (before && after) {
                return true;
            }
            i = line.indexOf(simple, end);
        }
        return false;
    }

    public void clear() {
        docs.clear();
    }
}

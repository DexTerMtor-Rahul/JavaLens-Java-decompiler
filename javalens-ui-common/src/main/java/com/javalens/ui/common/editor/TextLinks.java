package com.javalens.ui.common.editor;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.ArchiveFormat;
import com.javalens.api.vfs.Entry;
import com.javalens.core.JavaLens;
import com.javalens.core.StackTraces;
import com.javalens.index.Sym;
import com.javalens.index.WorkspaceIndex;
import com.javalens.index.query.ConfigRefs;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Places in a text file that lead somewhere: class and file names in web.xml, ejb-jar.xml, Spring
 * XML, manifests and services files, and stack frames in logs. Only what exists is a link.
 */
public final class TextLinks {
    /** Where a link leads; exactly one of the parts is set. */
    public sealed interface Goal {
    }

    public record ToSymbol(Sym sym) implements Goal {
    }

    public record ToFile(Entry entry) implements Goal {
    }

    /** @param line original line, or 0 */
    public record ToLine(String internalName, int line) implements Goal {
    }

    /** @param tip where it leads, in words */
    public record Link(int start, int end, String tip, Goal goal) {
    }

    public static final TextLinks NONE = new TextLinks(List.of());

    private final List<Link> links;

    private TextLinks(List<Link> links) {
        this.links = links;
    }

    public List<Link> all() {
        return links;
    }

    /** The link at an offset, or null. */
    public Link at(int offset) {
        int lo = 0;
        int hi = links.size() - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            Link l = links.get(mid);
            if (offset < l.start()) {
                hi = mid - 1;
            } else if (offset >= l.end()) {
                lo = mid + 1;
            } else {
                return l;
            }
        }
        return null;
    }

    public static boolean isLogName(String path) {
        String n = path.toLowerCase(Locale.ROOT);
        return n.endsWith(".log") || n.endsWith(".out") || n.endsWith(".err") || n.endsWith(".trace") || n.endsWith(".txt")
                || n.matches(".*\\.log\\.\\d+$");
    }

    /** Looks every name up in the index; not for the UI thread. */
    public static TextLinks find(JavaLens lens, Entry entry, String content) {
        String path = entry.path();
        WorkspaceIndex index = lens.workspace().index();
        if (ConfigRefs.isConfigFile(path)) {
            return new TextLinks(inConfig(index, entry, content));
        }
        return isLogName(path) || entry.archive().format() == ArchiveFormat.FILE ? new TextLinks(frames(index, content)) : NONE;
    }

    private static List<Link> inConfig(WorkspaceIndex index, Entry entry, String content) {
        List<Link> out = new ArrayList<>();
        for (ConfigRefs.TextSpan t : ConfigRefs.scanText(entry.path(), content)) {
            ConfigRefs.Span span = t.span();
            int end = t.offset() + t.length();
            if (span.target() == ConfigRefs.Target.CLASS) {
                Sym type = classNamed(index, entry, span.value());
                if (type != null) {
                    String method = entryMethod(span.key());
                    Sym goal = method == null ? type : index.members(type).stream().filter(m -> m.jvmName().equals(method)).findFirst().orElse(type);
                    out.add(new Link(t.offset(), end, (goal == type ? "" : method + "() of ") + span.value() + "  (" + span.key() + ")", new ToSymbol(goal)));
                }
            } else {
                Entry file = fileNamed(entry, span.value());
                if (file != null) {
                    out.add(new Link(t.offset(), end, file.path() + "  (" + span.key() + ")", new ToFile(file)));
                }
            }
        }
        return out;
    }

    /** The method Java starts in the class that a manifest names. */
    private static String entryMethod(String key) {
        return switch (key.toLowerCase(Locale.ROOT)) {
            case "main-class", "start-class" -> "main";
            case "premain-class" -> "premain";
            case "agent-class", "launcher-agent-class" -> "agentmain";
            default -> null;
        };
    }

    private static List<Link> frames(WorkspaceIndex index, String content) {
        List<Link> out = new ArrayList<>();
        Map<String, Boolean> known = new HashMap<>();
        for (StackTraces.Frame f : StackTraces.parse(content)) {
            String outer = f.outerInternalName();
            // Classes of the JDK or of a server that isn't open are no links.
            if (known.computeIfAbsent(outer, o -> index.findType(o).isPresent())) {
                out.add(new Link(f.start(), f.end(), f.className() + "." + f.method() + (f.line() > 0 ? "  line " + f.line() : ""), new ToLine(outer, f.line())));
            }
        }
        return out;
    }

    /** The class, rather from this file's own application; {@code Outer.Inner} is also tried as {@code Outer$Inner}. */
    private static Sym classNamed(WorkspaceIndex index, Entry entry, String javaName) {
        String internal = javaName.replace('.', '/');
        for (int i = 0; i < 3 && internal != null; i++) {
            List<Sym> types = index.findTypes(internal);
            if (!types.isEmpty()) {
                Archive home = entry.archive().outermost();
                return types.stream().filter(t -> t.archive().within(home)).findFirst().orElse(types.get(0));
            }
            int slash = internal.lastIndexOf('/');
            internal = slash < 0 ? null : internal.substring(0, slash) + "$" + internal.substring(slash + 1);
        }
        return null;
    }

    /** A file named in a descriptor: from the root of the web application or module, or beside the descriptor. */
    private static Entry fileNamed(Entry entry, String value) {
        String v = value.startsWith("/") ? value.substring(1) : value;
        String dir = entry.path().contains("/") ? entry.path().substring(0, entry.path().lastIndexOf('/') + 1) : "";
        for (String candidate : List.of(v, dir + v, "WEB-INF/" + v)) {
            Optional<Entry> e = entry.archive().find(candidate);
            if (e.isPresent() && !e.get().isDirectory()) {
                return e.get();
            }
        }
        return null;
    }
}

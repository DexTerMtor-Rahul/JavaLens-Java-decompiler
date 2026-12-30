package com.javalens.fx.features.search;

import com.javalens.fx.components.RowContent;
import com.javalens.fx.components.RowContent.Range;
import com.javalens.api.vfs.Archive;
import com.javalens.index.Signatures;
import com.javalens.index.Sym;
import com.javalens.index.SymbolKind;
import com.javalens.ui.common.editor.Symbols;
import com.javalens.ui.common.icons.Glyph;
import com.javalens.ui.common.search.Found;
import com.javalens.ui.common.search.Overview;
import com.javalens.ui.common.search.ResultGroup;
import com.javalens.ui.common.search.ResultRow;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** How results look in a list: the same in the search panel, in quick search and under a line of code. */
final class ResultRows {
    /** More of a line than this is never on the screen; a line of a script can have a million letters. */
    static final int LONGEST = 400;
    private static final int BEFORE = 60;

    private ResultRows() {
    }

    /**
     * @param marks what to mark in lines of the source, or null
     * @param alone the row stands in no group, so it says itself which file it is from
     */
    static RowContent of(ResultRow r, Pattern marks, boolean alone) {
        if (r instanceof Found f) {
            return found(f, marks, alone);
        }
        if (r instanceof ResultGroup g) {
            return group(g);
        }
        if (r instanceof Overview.Section s) {
            RowContent c = RowContent.heading(s.kind().label());
            return s.count() == null ? c : c.detail(s.count());
        }
        Overview.Action a = (Overview.Action) r;
        return switch (a.does()) {
            case SHOW_ALL -> RowContent.of(Glyph.icon("list"), a.text());
            case SEARCH -> RowContent.of(Glyph.icon("search"), a.text()).detail(a.detail());
            case RUNNING -> RowContent.of(Glyph.icon("loader"), a.text());
            case FAILED -> RowContent.of(Glyph.icon("error", Glyph.Tone.DANGER), a.text()).detail("Enter tries again");
        };
    }

    private static RowContent group(ResultGroup g) {
        Glyph glyph = switch (g.kind()) {
            case RULE -> Glyph.icon("shield-alert", Glyph.Tone.WARNING);
            case ARCHIVE -> Glyph.of(g.archive().archive().format());
            default -> file(g.example());
        };
        String detail = g.kind() == ResultGroup.Kind.ARCHIVE && g.detail() != null ? "in " + g.detail() : g.detail();
        return RowContent.of(glyph, g.label()).detail(detail == null || detail.isEmpty() ? null : detail).count(g.hits());
    }

    /** The picture of the class or file a result is in. */
    static Glyph file(Found f) {
        if (f.outer() == null) {
            return Glyph.ofFile(f.path());
        }
        Sym t = f.sym() == null || f.sym().kind().isType() ? f.sym() : f.sym().enclosingType();
        return t == null ? Glyph.of(SymbolKind.CLASS) : Glyph.of(t.kind(), t.flags());
    }

    /** {@code OrderService}, {@code WEB-INF/web.xml}. */
    static String fileName(Found f) {
        return f.outer() == null ? f.path().substring(f.path().lastIndexOf('/') + 1) : Signatures.simpleTypeName(f.outer());
    }

    /** The package of a class, the folder of another file. */
    static String folder(Found f) {
        String p = f.outer() == null ? f.path() : f.outer();
        String folder = p.substring(0, Math.max(0, p.lastIndexOf('/')));
        return f.outer() == null ? folder : folder.replace('/', '.');
    }

    /** Its archive, and what that is in: the same library can be in several modules. */
    private static String archive(Found f) {
        Archive in = f.archive().archive().parent();
        return in == null || in.parent() == null ? f.archive().name() : f.archive().name() + " in " + in.name();
    }

    private static RowContent found(Found f, Pattern marks, boolean alone) {
        Sym s = f.sym();
        if (f.isSymbol() && s.kind() == SymbolKind.RESOURCE) {
            // The name of a file is its path; the part that matters stands first.
            String name = fileName(f);
            int cut = f.path().length() - name.length();
            boolean whole = f.text().equals(f.path());
            List<Range> in = whole ? moved(f.ranges(), -cut, name.length()) : f.text().equals(name) ? ranges(f.ranges()) : List.of();
            return RowContent.of(Glyph.ofFile(f.path()), name).marked(in).detail(join(folder(f), alone ? archive(f) : null)).tip(f.path() + "\n" + archive(f));
        }
        if (f.isSymbol()) {
            String where = s.kind().isType() ? folder(f) : Signatures.javaName(s.owner());
            return RowContent.of(Glyph.of(s.kind(), s.flags()), f.text()).marked(ranges(f.ranges()))
                    .detail(join(f.detail(), where, alone ? archive(f) : null)).tip(Symbols.qualified(s) + "\n" + archive(f));
        }
        if (f.isDeclaration() && s != null) {
            String name = Symbols.signature(s);
            return RowContent.of(Glyph.of(s.kind(), s.flags()), name).marked(find(marks, name)).detail(join(alone ? fileName(f) : null, "declaration")).tip(Symbols.qualified(s));
        }
        boolean own = f.text().equals(f.ownText());
        int line = f.isShownLine() || f.shownLine() > 0 ? Math.max(f.shownLine(), f.isShownLine() ? f.line() : 0) : f.line();
        Line l = Line.of(f.text(), own && f.ranges().length > 0 ? ranges(f.ranges()) : own && line == 0 ? List.of() : find(marks, f.text()));
        boolean text = s != null && s.kind() == SymbolKind.TEXT; // in no group of its own
        String where = alone ? fileName(f) : text ? f.path() : null;
        RowContent c = line > 0 ? RowContent.code(line, l.text(), l.marks()) : RowContent.of(alone || own ? glyph(f) : null, l.text()).marked(l.marks());
        // The file first: that is what must stay when the row is too short for all of it.
        return c.detail(join(where, l.text().equals(f.detail()) ? null : f.detail())).tip(f.note());
    }

    private static Glyph glyph(Found f) {
        return f.isLiteral() ? Glyph.of(f.sym().kind()) : null;
    }

    private static String join(String... parts) {
        List<String> said = new ArrayList<>();
        for (String p : parts) {
            if (p != null && !p.isEmpty()) {
                said.add(p);
            }
        }
        return said.isEmpty() ? null : String.join(" · ", said);
    }

    // ------------------------------------------------------------------ marks

    private static List<Range> ranges(int[] pairs) {
        return moved(pairs, 0, Integer.MAX_VALUE);
    }

    private static List<Range> moved(int[] pairs, int by, int length) {
        List<Range> out = new ArrayList<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            int from = Math.max(0, pairs[i] + by);
            int to = Math.min(length, pairs[i + 1] + by);
            if (to > from) {
                out.add(new Range(from, to));
            }
        }
        return out;
    }

    private static List<Range> find(Pattern marks, String text) {
        List<Range> out = new ArrayList<>();
        if (marks != null && text.length() < 10_000) {
            for (Matcher m = marks.matcher(text); m.find() && out.size() < 20; ) {
                if (m.end() > m.start()) {
                    out.add(new Range(m.start(), m.end()));
                }
            }
        }
        return out;
    }

    /** The part of a line that a row shows: around the first match when the line is very long. */
    record Line(String text, List<Range> marks) {
        static Line of(String text, List<Range> marks) {
            if (text.length() <= LONGEST) {
                return new Line(text, marks);
            }
            int first = marks.isEmpty() ? 0 : marks.get(0).start();
            int from = first < LONGEST - BEFORE ? 0 : first - BEFORE;
            int to = Math.min(text.length(), from + LONGEST);
            String before = from > 0 ? "…" : "";
            List<Range> in = new ArrayList<>();
            for (Range r : marks) {
                if (r.start() < to) {
                    in.add(new Range(r.start() - from + before.length(), Math.min(to, r.end()) - from + before.length()));
                }
            }
            return new Line(before + text.substring(from, to) + (to < text.length() ? "…" : ""), in);
        }
    }

    /** What Ctrl+C and "Copy Line" take. */
    static String copied(ResultRow r) {
        return r instanceof Found f ? f.text() : of(r, null, false).text();
    }
}

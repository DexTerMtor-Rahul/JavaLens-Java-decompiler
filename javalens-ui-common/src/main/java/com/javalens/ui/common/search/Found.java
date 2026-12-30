package com.javalens.ui.common.search;

import com.javalens.api.vfs.Entry;
import com.javalens.core.InstructionSearch;
import com.javalens.core.TextSearch;
import com.javalens.core.UsageService;
import com.javalens.index.IndexedArchive;
import com.javalens.index.RefKind;
import com.javalens.index.Segment;
import com.javalens.index.Signatures;
import com.javalens.index.Sym;
import com.javalens.index.SymbolKind;
import com.javalens.index.Usage;
import com.javalens.index.query.ConstantPoolSearch;
import com.javalens.index.query.SearchHit;
import com.javalens.ui.common.editor.Symbols;

import java.util.Optional;

/** One result, whichever search found it. */
public final class Found implements ResultRow {
    private static final int[] NONE = {};
    private static final int LONGEST = 300;

    private final IndexedArchive archive;
    private final String path;
    private final String outer;
    private final Sym sym;
    private final boolean itself;
    private final boolean declaration;
    private final int line;
    private final String text;
    private final int[] ranges;
    private final String detail;
    private final String note;
    private final String rule;
    /** How to find the line in the source, when the search only knows the class file. */
    private final Usage usage;
    private final UsageKind usageKind;
    /** What to select on the line, or null. */
    private final String mark;
    /** The line as the decompiler wrote it, once somebody asked for it. */
    private volatile UsageService.UsageLine source;

    private Found(IndexedArchive archive, String path, String outer, Sym sym, boolean itself, boolean declaration, int line, String text,
                  int[] ranges, String detail, String note, String rule, Usage usage, UsageKind usageKind, String mark, UsageService.UsageLine source) {
        this.archive = archive;
        this.path = path;
        this.outer = outer;
        this.sym = sym;
        this.itself = itself;
        this.declaration = declaration;
        this.line = line;
        this.text = text;
        this.ranges = ranges;
        this.detail = detail;
        this.note = note;
        this.rule = rule;
        this.usage = usage;
        this.usageKind = usageKind;
        this.mark = mark;
        this.source = source;
    }

    // ------------------------------------------------------------------ from the engine

    /** A type, member, file or text of the index. */
    static Found of(SearchHit h) {
        if (h.match() == SearchHit.MatchKind.REFERENCE || h.match() == SearchHit.MatchKind.ANNOTATED) {
            Sym s = h.sym();
            return new Found(s.archive(), s.entryPath(), s.outerClass(), s, true, true, s.line(), Symbols.signature(s), NONE, h.detail(), null, null, null, null, null, null);
        }
        return of(h.sym(), ranges(h.highlights()));
    }

    static Found of(Sym s) {
        return of(s, NONE);
    }

    private static Found of(Sym s, int[] marked) {
        String text = s.name();
        if (s.kind() == SymbolKind.STRING) {
            Quoted q = Quoted.of(text, marked);
            text = q.text();
            marked = q.ranges();
        } else if (s.kind().isMember()) {
            text = Symbols.signature(s);
        } else if (s.kind() == SymbolKind.TEXT) {
            String stripped = text.stripLeading();
            marked = moved(marked, stripped.length() - text.length());
            text = stripped;
        }
        String where = s.kind().isLiteral() && s.parent() != null && s.parent().kind().isMember() ? "in " + Symbols.shortName(s.parent()) : null;
        boolean literal = s.kind().isLiteral();
        // In the source a text stands where the index says; its class file line needs no guess.
        Usage u = literal ? new Usage(s, null, s.line(), null) : null;
        String mark = literal ? text.endsWith("…\"") ? null : text : null;
        return new Found(s.archive(), s.entryPath(), s.outerClass(), s, true, !literal && s.kind() != SymbolKind.TEXT, s.line(), text, marked, where, null, null, u, null, mark, null);
    }

    static Found of(TextSearch.Hit h) {
        String outer = h.source() ? h.entry().archive().internalNameOf(h.entry()) : null;
        Sym type = outer == null ? null : type(h.archive(), outer);
        UsageService.UsageLine at = h.line() > 0 ? new UsageService.UsageLine(null, h.line(), h.text()) : null;
        return new Found(h.archive(), h.entry().path(), outer, type, false, false, h.line(), h.text(), h.ranges(), null, h.note(), null, null, null, null, at);
    }

    static Found of(ConstantPoolSearch.Hit h) {
        if (h.declaration()) {
            Sym s = h.from();
            return new Found(s.archive(), s.entryPath(), h.outerClass(), s, false, true, h.line(), Symbols.signature(s), NONE, "declaration", null, null, null, null, h.name(), null);
        }
        RefKind kind = switch (h.kind()) {
            case METHOD -> RefKind.CALL;
            case FIELD -> RefKind.FIELD_READ;
            case CONSTRUCTOR -> RefKind.NEW;
            case TYPE -> RefKind.TYPE_REF;
            case STRING -> null;
        };
        Usage u = h.line() > 0 ? new Usage(h.from(), kind, h.line(), h.kind() == ConstantPoolSearch.Kind.TYPE ? h.owner() : h.name()) : null;
        Sym from = h.from();
        String text = h.kind() == ConstantPoolSearch.Kind.STRING ? Quoted.of(h.name(), NONE).text() : h.verb() + " " + h.name();
        return new Found(from.archive(), from.entryPath(), h.outerClass(), from, false, false, h.line(), text, NONE,
                in(from), null, null, u, null, h.kind() == ConstantPoolSearch.Kind.STRING ? text : h.name(), null);
    }

    static Found of(InstructionSearch.Hit h, String rule) {
        String outer = h.owner().indexOf('$', h.owner().lastIndexOf('/') + 1) < 0 ? h.owner()
                : h.owner().substring(0, h.owner().indexOf('$', h.owner().lastIndexOf('/') + 1));
        Sym method = member(h);
        Usage u = rule != null && method != null && h.line() > 0 ? new Usage(method, RefKind.CALL, h.line(), null) : null;
        String text = h.insn().length() > LONGEST ? h.insn().substring(0, LONGEST - 1) + "…" : h.insn();
        return new Found(h.archive(), h.entryPath(), outer, method, false, false, h.line(), text, NONE, "in " + name(h), h.insn(), rule, u, null, null, null);
    }

    /** @param used name of what is used, as it is written in the source */
    static Found of(Usage u, String used) {
        Sym from = u.from();
        UsageKind kind = UsageKind.of(u);
        // Only until the line of the source is known.
        String text = from.kind().isMember() ? kind.label() + " " + in(from) : from.kind().isResource() ? kind.label() : Symbols.shortName(from);
        return new Found(from.archive(), from.entryPath(), from.outerClass(), from, false, false, u.line(), text, NONE,
                kind.label() + in(from, " "), kind == UsageKind.CONFIG ? u.detail() : null, null, u, kind, used, null);
    }

    private static String in(Sym s) {
        return s.kind().isMember() ? "in " + Symbols.shortName(s) : null;
    }

    private static String in(Sym s, String before) {
        return s.kind().isMember() ? before + in(s) : "";
    }

    private static String name(InstructionSearch.Hit h) {
        return h.method().equals("<init>") ? Signatures.simpleTypeName(h.owner()) + "()" : h.method().equals("<clinit>") ? "static { }" : h.method() + "()";
    }

    private static Sym type(IndexedArchive a, String internalName) {
        int t = a.segment().findType(internalName);
        return t < 0 ? null : new Sym(a, t);
    }

    private static Sym member(InstructionSearch.Hit h) {
        Segment s = h.archive().segment();
        int type = s.findType(h.owner());
        if (type < 0) {
            return null;
        }
        for (int m : s.members(type)) {
            Sym x = new Sym(h.archive(), m);
            if (x.jvmName().equals(h.method()) && h.desc().equals(x.desc())) {
                return x;
            }
        }
        return new Sym(h.archive(), type);
    }

    /** Positions of letters as ranges: start, end, start, end. */
    private static int[] ranges(int[] letters) {
        int[] out = new int[letters.length * 2];
        int n = 0;
        for (int at : letters) {
            if (n > 0 && out[n - 1] == at) {
                out[n - 1]++;
            } else {
                out[n++] = at;
                out[n++] = at + 1;
            }
        }
        return java.util.Arrays.copyOf(out, n);
    }

    private static int[] moved(int[] ranges, int by) {
        int[] out = ranges.clone();
        for (int i = 0; i < out.length; i++) {
            out[i] = Math.max(0, out[i] + by);
        }
        return out;
    }

    /** A text as it reads in source: in quotes, with escapes, and not endless. */
    record Quoted(String text, int[] ranges) {
        static Quoted of(String value, int[] ranges) {
            StringBuilder b = new StringBuilder("\"");
            int[] at = new int[value.length() + 1];
            for (int i = 0; i < value.length() && b.length() < LONGEST; i++) {
                at[i] = b.length();
                char c = value.charAt(i);
                switch (c) {
                    case '\n' -> b.append("\\n");
                    case '\r' -> b.append("\\r");
                    case '\t' -> b.append("\\t");
                    case '"' -> b.append("\\\"");
                    case '\\' -> b.append("\\\\");
                    default -> b.append(c < ' ' ? String.format("\\u%04x", (int) c) : c);
                }
                at[i + 1] = b.length();
                if (b.length() >= LONGEST) {
                    b.append('…');
                }
            }
            int[] moved = new int[ranges.length];
            for (int i = 0; i < ranges.length; i++) {
                moved[i] = at[Math.min(ranges[i], value.length())];
            }
            // What is marked behind the end isn't shown.
            boolean shown = true;
            for (int i = 0; i + 1 < moved.length; i += 2) {
                shown &= moved[i] < moved[i + 1];
            }
            return new Quoted(b.append('"').toString(), shown ? moved : NONE);
        }
    }

    // ------------------------------------------------------------------ what it is

    public IndexedArchive archive() {
        return archive;
    }

    /** The class file or resource it is in, or empty when the archive was closed. */
    public Optional<Entry> entry() {
        return archive.archive().find(path);
    }

    public String path() {
        return path;
    }

    /** Internal name of the outer class it is in; null in a resource. */
    public String outer() {
        return outer;
    }

    /** What was found, or the member or class it was found in; null when the index doesn't know it. */
    public Sym sym() {
        return sym;
    }

    /** True when {@link #sym} is what was found and not only the place. */
    public boolean isSymbol() {
        return itself && sym != null && !sym.kind().isLiteral() && sym.kind() != SymbolKind.TEXT;
    }

    public boolean isDeclaration() {
        return declaration;
    }

    /** What was found is a string or number in a class. */
    public boolean isLiteral() {
        return sym != null && sym.kind().isLiteral() && itself;
    }

    /** The kind of usage, for the results of Find Usages only. */
    public UsageKind usageKind() {
        return usageKind;
    }

    String rule() {
        return rule;
    }

    /** What to select on the line of the source, or null when that isn't known. */
    String mark() {
        return mark;
    }

    /** What the row says: the line of the source when it is known, otherwise what was found. */
    public String text() {
        UsageService.UsageLine s = source;
        return s != null && !s.snippet().isEmpty() ? s.snippet() : text;
    }

    /** What was found, in the words of the search, also when the line of the source is known. */
    public String ownText() {
        return text;
    }

    /** Parts of {@link #ownText} that match: start, end, start, end. */
    public int[] ranges() {
        return ranges;
    }

    /** More about it, for example "in placeOrder()"; may be null. */
    public String detail() {
        return detail;
    }

    /** Something to know about it, for a tooltip; may be null. */
    public String note() {
        return note;
    }

    /** Line of the original source or of the resource; 0 when it isn't known. For matches in code, the line of the text shown. */
    public int line() {
        return line;
    }

    /** Line of the decompiled text, or 0 while it isn't known. */
    public int shownLine() {
        UsageService.UsageLine s = source;
        return s == null ? 0 : s.outputLine();
    }

    /** True when {@link #line} counts the lines of the text shown, as for matches in code and in resources. */
    public boolean isShownLine() {
        return outer == null || usage == null && !declaration && shownLine() > 0;
    }

    /** The class has to be decompiled to know the line of the source. */
    public boolean wantsSource() {
        return usage != null && source == null && outer != null;
    }

    /** Decompiles the class, or takes it from the cache. For the background. */
    public void findSource(UsageService usages) {
        if (wantsSource()) {
            source = usages.withSnippet(usage);
        }
    }

    /** Name of the class, method, field or file, as it is written in a text; null when there is none. */
    public String name() {
        if (sym == null) {
            return null;
        }
        return sym.kind() == SymbolKind.CONSTRUCTOR ? Signatures.simpleTypeName(sym.owner()) : sym.name();
    }

    @Override
    public String toString() {
        return text;
    }
}

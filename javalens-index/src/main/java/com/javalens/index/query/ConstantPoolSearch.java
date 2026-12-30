package com.javalens.index.query;

import com.javalens.api.vfs.ArchiveFormat;
import com.javalens.index.IndexedArchive;
import com.javalens.index.RefKind;
import com.javalens.index.Segment;
import com.javalens.index.Sym;
import com.javalens.index.SymbolKind;
import com.javalens.index.Flags;
import com.javalens.index.WorkspaceIndex;
import com.javalens.index.store.StringPool;
import org.roaringbitmap.IntIterator;
import org.roaringbitmap.buffer.ImmutableRoaringBitmap;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

/**
 * JD-GUI's "Search" (search in constant pools): every type, constructor, method, field or string
 * whose name matches a pattern with {@code *} and {@code ?}, as declarations and/or references,
 * across the workspace. References match by name, not by resolved owner, as in JD-GUI: searching
 * {@code processUpdate} lists every class calling any {@code processUpdate}. A dotted pattern
 * {@code Owner.member} also filters by the owner's simple name. String constants match when they
 * <em>contain</em> the pattern: {@code MESSAGE_GENERATE_Q} finds {@code "jms/MESSAGE_GENERATE_Q"}.
 *
 * <p>Hits stream to the sink one segment at a time, so a results view fills as the search runs.
 */
public final class ConstantPoolSearch {

    /** What to search for (JD-GUI's "Search For" boxes). */
    public enum Kind { TYPE, CONSTRUCTOR, METHOD, FIELD, STRING }

    /**
     * One match.
     *
     * @param from        the symbol that declares the name, or that makes the reference
     * @param outerClass  internal name of the top-level class whose file holds it (the result row's file)
     * @param kind        what matched
     * @param declaration true for a declaration, false for a reference
     * @param name        the matched name (simple type name for types and constructors)
     * @param owner       internal name of the type that owns the matched name
     * @param line        original source line, or 0
     * @param verb        "declares", "calls", "new", "reads", "writes", "uses", "extends", "string"…
     */
    public record Hit(Sym from, String outerClass, Kind kind, boolean declaration, String name, String owner, int line,
                      String verb) {
    }

    public interface Sink {
        /** Hits of one archive; called from worker threads. */
        void hits(IndexedArchive archive, List<Hit> hits);

        /** {@code done} of {@code total} archives searched. */
        default void progress(int done, int total) {
        }
    }

    public record Summary(int files, int declarations, int references, boolean truncated, boolean cancelled, long millis) {
    }

    /** Most hits returned in total. */
    public static final int MAX_HITS = 20_000;

    private ConstantPoolSearch() {
    }

    /**
     * Searches every archive accepted by {@code opts} (the JDK is skipped, as in JD-GUI).
     *
     * @throws IllegalArgumentException for a blank pattern or no kinds
     */
    public static Summary run(WorkspaceIndex index, String pattern, Set<Kind> kinds, boolean declarations, boolean references,
                              SearchOptions opts, BooleanSupplier cancelled, Sink sink) {
        if (pattern == null || pattern.isBlank() || kinds.isEmpty() || (!declarations && !references)) {
            throw new IllegalArgumentException("Type a name and pick at least one kind");
        }
        long t0 = System.nanoTime();
        Spec spec = Spec.of(pattern.strip(), EnumSet.copyOf(kinds), declarations, references);
        List<IndexedArchive> targets = new ArrayList<>();
        for (IndexedArchive ia : index.archives()) {
            if (opts.accepts(ia) && ia.archive().format() != ArchiveFormat.JRT) {
                targets.add(ia);
            }
        }
        AtomicInteger hitCount = new AtomicInteger();
        AtomicInteger decls = new AtomicInteger();
        AtomicInteger refs = new AtomicInteger();
        AtomicInteger done = new AtomicInteger();
        AtomicBoolean truncated = new AtomicBoolean();
        Set<String> files = ConcurrentHashMap.newKeySet();
        int limit = Math.min(MAX_HITS, opts.limit() <= 0 ? MAX_HITS : opts.limit());
        BooleanSupplier stop = () -> cancelled.getAsBoolean() || truncated.get();
        targets.parallelStream().forEach(ia -> {
            if (stop.getAsBoolean()) {
                return;
            }
            List<Hit> hits = new SegmentScan(ia, spec, opts, stop, t -> index.findType(t).isPresent()).run();
            List<Hit> kept = new ArrayList<>(hits.size());
            for (Hit h : hits) {
                if (hitCount.incrementAndGet() > limit) {
                    truncated.set(true);
                    break;
                }
                kept.add(h);
                (h.declaration() ? decls : refs).incrementAndGet();
                files.add(System.identityHashCode(ia.archive()) + "!" + (h.outerClass() != null ? h.outerClass() : h.from().entryPath()));
            }
            if (!kept.isEmpty()) {
                sink.hits(ia, kept);
            }
            sink.progress(done.incrementAndGet(), targets.size());
        });
        return new Summary(files.size(), decls.get(), refs.get(), truncated.get(), cancelled.getAsBoolean(),
                (System.nanoTime() - t0) / 1_000_000);
    }

    /** JD-GUI pattern: {@code *} any string, {@code ?} one character, case-insensitive, whole name. */
    public static Pattern toRegex(String wildcard) {
        return Pattern.compile(Query.wildcardToRegex(wildcard), Pattern.CASE_INSENSITIVE);
    }

    /** The parsed pattern. */
    record Spec(Pattern name, String nameText, Pattern owner, Pattern string, EnumSet<Kind> kinds, boolean declarations,
                boolean references) {
        static Spec of(String pattern, EnumSet<Kind> kinds, boolean declarations, boolean references) {
            String member = pattern;
            Pattern owner = null;
            // Owner.member, unless the pattern is a string constant (which may contain dots)
            int dot = pattern.lastIndexOf('.');
            if (dot > 0 && dot < pattern.length() - 1 && !kinds.equals(EnumSet.of(Kind.STRING)) && !pattern.contains(" ")) {
                String o = pattern.substring(0, dot);
                o = o.substring(o.lastIndexOf('.') + 1);
                owner = toRegex(o);
                member = pattern.substring(dot + 1);
            }
            // Strings: the whole pattern (strings may hold dots), anywhere in the constant.
            Pattern string = kinds.contains(Kind.STRING)
                    ? Pattern.compile(".*" + Query.wildcardToRegex(pattern) + ".*", Pattern.CASE_INSENSITIVE | Pattern.DOTALL)
                    : null;
            return new Spec(toRegex(member), member, owner, string, kinds, declarations, references);
        }

        boolean wants(Kind k) {
            return kinds.contains(k);
        }

        /** Longest run of literal characters, for the trigram pre-filter. */
        String literalHint() {
            String best = "";
            for (String part : nameText.split("[*?]")) {
                if (part.length() > best.length()) {
                    best = part;
                }
            }
            return best;
        }

        /** Leading literal characters before the first wildcard. */
        String prefix() {
            int i = 0;
            while (i < nameText.length() && nameText.charAt(i) != '*' && nameText.charAt(i) != '?') {
                i++;
            }
            return nameText.substring(0, i);
        }
    }

    /** Search of one segment. */
    private static final class SegmentScan {
        private final IndexedArchive ia;
        private final Segment seg;
        private final Spec spec;
        private final SearchOptions opts;
        private final BooleanSupplier stop;
        private final List<Hit> out = new ArrayList<>();
        private final Set<Long> seen = new HashSet<>();
        // per string id: tested / matched, for names and for owner simple names
        private final BitSet nameTested = new BitSet();
        private final BitSet nameMatched = new BitSet();
        private final BitSet ownerTested = new BitSet();
        private final BitSet ownerMatched = new BitSet();
        private final BitSet ownerFilterTested = new BitSet();
        private final BitSet ownerFilterMatched = new BitSet();
        private int counter;
        private final java.util.function.Predicate<String> classExists;

        SegmentScan(IndexedArchive ia, Spec spec, SearchOptions opts, BooleanSupplier stop, java.util.function.Predicate<String> classExists) {
            this.ia = ia;
            this.seg = ia.segment();
            this.spec = spec;
            this.opts = opts;
            this.stop = stop;
            this.classExists = classExists;
        }

        List<Hit> run() {
            if (spec.declarations() || spec.wants(Kind.STRING)) {
                declarations();
            }
            if (spec.references()) {
                references();
                if (spec.wants(Kind.TYPE)) {
                    supertypes();
                    configReferences();
                }
            }
            return out;
        }

        private boolean stopped() {
            return (++counter & 1023) == 0 && stop.getAsBoolean();
        }

        // -------------------------------------------------------------- declarations

        private void declarations() {
            StringPool.Cursor cur = seg.stringCursor();
            String hint = spec.literalHint();
            ImmutableRoaringBitmap cand = hint.length() >= 3 ? seg.trigramNameIds(hint) : null;
            if (cand != null) {
                IntIterator it = cand.getIntIterator();
                while (it.hasNext()) {
                    if (stopped()) {
                        return;
                    }
                    int nid = it.next();
                    int mask = matchMask(cur, nid);
                    if (mask != 0) {
                        int from = seg.nameStart(nid);
                        int to = seg.nameStart(nid + 1);
                        for (int i = from; i < to; i++) {
                            declared(seg.byNameAt(i), mask);
                        }
                    }
                }
                return;
            }
            int from = 0;
            int to = seg.byNameLength();
            String prefix = spec.prefix();
            // A prefix narrows whole-name matches only; strings match anywhere, so they need every name.
            if (!prefix.isEmpty() && spec.string() == null) {
                int[] r = seg.prefixRange(prefix);
                from = r[0];
                to = r[1];
            }
            int lastNid = -1;
            int lastMask = 0;
            for (int i = from; i < to; i++) {
                if (stopped()) {
                    return;
                }
                int s = seg.byNameAt(i);
                int nid = seg.nameId(s);
                if (nid != lastNid) {
                    lastNid = nid;
                    lastMask = nid >= 0 ? matchMask(cur, nid) : 0;
                }
                if (lastMask != 0) {
                    declared(s, lastMask);
                }
            }
        }

        private boolean nameMatches(StringPool.Cursor cur, int nid) {
            cur.seek(nid);
            return spec.name().matcher(cur).matches();
        }

        private static final int NAME = 1;
        private static final int STRING_TEXT = 2;

        /** {@link #NAME} when name {@code nid} matches the pattern as a whole name, {@link #STRING_TEXT} when it contains it. */
        private int matchMask(StringPool.Cursor cur, int nid) {
            cur.seek(nid);
            int mask = spec.name().matcher(cur).matches() ? NAME : 0;
            if (spec.string() != null) {
                cur.seek(nid);
                if (spec.string().matcher(cur).matches()) {
                    mask |= STRING_TEXT;
                }
            }
            return mask;
        }

        /** {@code s} is named like the pattern: report it if its kind is wanted. */
        private void declared(int s, int mask) {
            if ((seg.flags(s) & Flags.HIDDEN) != 0) {
                return;
            }
            SymbolKind k = seg.kind(s);
            if (k == SymbolKind.STRING ? (mask & STRING_TEXT) == 0 : (mask & NAME) == 0) {
                return;
            }
            if (k.isType()) {
                if (!ownerFilterOk(seg.owner(s), true)) {
                    return;
                }
                if (spec.wants(Kind.TYPE) && spec.declarations()) {
                    add(s, Kind.TYPE, true, seg.name(s), seg.owner(s), seg.line(s), "declares");
                }
                if (spec.wants(Kind.CONSTRUCTOR) && spec.declarations()) {
                    for (int m : seg.members(s)) {
                        if (seg.kind(m) == SymbolKind.CONSTRUCTOR && (seg.flags(m) & Flags.HIDDEN) == 0) {
                            add(m, Kind.CONSTRUCTOR, true, seg.name(s), seg.owner(s), seg.line(m), "declares");
                        }
                    }
                }
                return;
            }
            if (!spec.declarations() && k != SymbolKind.STRING) {
                return;
            }
            switch (k) {
                case METHOD -> {
                    if (spec.wants(Kind.METHOD) && ownerFilterOk(seg.owner(s), false)) {
                        add(s, Kind.METHOD, true, seg.name(s), seg.owner(s), seg.line(s), "declares");
                    }
                }
                case FIELD -> {
                    if (spec.wants(Kind.FIELD) && ownerFilterOk(seg.owner(s), false)) {
                        add(s, Kind.FIELD, true, seg.name(s), seg.owner(s), seg.line(s), "declares");
                    }
                }
                case CONSTRUCTOR -> {
                    if (spec.wants(Kind.CONSTRUCTOR)) {
                        add(s, Kind.CONSTRUCTOR, true, simple(seg.owner(s)), seg.owner(s), seg.line(s), "declares");
                    }
                }
                case STRING -> {
                    if (spec.wants(Kind.STRING)) {
                        add(s, Kind.STRING, false, seg.name(s), seg.owner(s), seg.line(s), "string");
                    }
                }
                default -> {
                }
            }
        }

        // -------------------------------------------------------------- references

        private void references() {
            boolean method = spec.wants(Kind.METHOD);
            boolean field = spec.wants(Kind.FIELD);
            boolean ctor = spec.wants(Kind.CONSTRUCTOR);
            boolean type = spec.wants(Kind.TYPE);
            if (!method && !field && !ctor && !type) {
                return;
            }
            StringPool.Cursor cur = seg.stringCursor();
            int n = seg.refCount();
            for (int r = 0; r < n; r++) {
                if (stopped()) {
                    return;
                }
                RefKind k = seg.refKind(r);
                switch (k) {
                    case CALL -> {
                        int nid = seg.refNameId(r);
                        if (nid < 0) {
                            continue;
                        }
                        if (isInit(cur, nid)) {
                            if (ctor && ownerSimpleMatches(seg.refOwnerId(r))) {
                                String owner = seg.refOwner(r);
                                addRef(r, Kind.CONSTRUCTOR, simple(owner), owner, "new");
                            }
                        } else {
                            if (method && cachedName(cur, nid) && ownerFilterOk(seg.refOwnerId(r))) {
                                addRef(r, Kind.METHOD, seg.string(nid), seg.refOwner(r), "calls");
                            }
                            // A call on the type is a reference to it (its class is in the caller's constant pool).
                            if (type && ownerSimpleMatches(seg.refOwnerId(r))) {
                                String owner = seg.refOwner(r);
                                addRef(r, Kind.TYPE, simple(owner), owner, "calls " + seg.string(nid) + "() on");
                            }
                        }
                    }
                    case FIELD_READ, FIELD_WRITE -> {
                        int nid = seg.refNameId(r);
                        if (field && nid >= 0 && cachedName(cur, nid) && ownerFilterOk(seg.refOwnerId(r))) {
                            addRef(r, Kind.FIELD, seg.string(nid), seg.refOwner(r), k == RefKind.FIELD_READ ? "reads" : "writes");
                        }
                        if (type && nid >= 0 && ownerSimpleMatches(seg.refOwnerId(r))) {
                            String owner = seg.refOwner(r);
                            addRef(r, Kind.TYPE, simple(owner), owner, (k == RefKind.FIELD_READ ? "reads " : "writes ") + seg.string(nid) + " of");
                        }
                    }
                    case NEW, TYPE_USE, TYPE_REF, ANNOTATION -> {
                        if (type && ownerSimpleMatches(seg.refOwnerId(r))) {
                            String owner = seg.refOwner(r);
                            String verb = switch (k) {
                                case NEW -> "new";
                                case TYPE_REF -> "declares type";
                                case ANNOTATION -> "annotation";
                                default -> "uses";
                            };
                            addRef(r, Kind.TYPE, simple(owner), owner, verb);
                        }
                    }
                    default -> {
                    }
                }
            }
        }

        /** Subclasses and implementors reference their supertypes. */
        private void supertypes() {
            for (int e = 0; e < seg.edgeCount(); e++) {
                String sup = seg.edgeSuper(e);
                if (!matchesSimple(sup)) {
                    continue;
                }
                int sub = seg.findType(seg.edgeSub(e));
                if (sub >= 0 && (seg.flags(sub) & Flags.HIDDEN) == 0) {
                    add(sub, Kind.TYPE, false, simple(sup), sup, seg.line(sub), seg.edgeKind(e) == 0 ? "extends" : "implements");
                }
            }
        }

        private boolean isInit(StringPool.Cursor cur, int nid) {
            cur.seek(nid);
            return cur.length() == 6 && cur.charAt(0) == '<' && "<init>".contentEquals(cur);
        }

        private boolean cachedName(StringPool.Cursor cur, int nid) {
            if (!nameTested.get(nid)) {
                nameTested.set(nid);
                if (nameMatches(cur, nid)) {
                    nameMatched.set(nid);
                }
            }
            return nameMatched.get(nid);
        }

        /** The simple name of owner string {@code oid} matches the (member) pattern: for type references. */
        private boolean ownerSimpleMatches(int oid) {
            if (oid < 0) {
                return false;
            }
            if (!ownerTested.get(oid)) {
                ownerTested.set(oid);
                if (matchesSimple(seg.string(oid)) && ownerFilterOk(seg.string(oid), true)) {
                    ownerMatched.set(oid);
                }
            }
            return ownerMatched.get(oid);
        }

        private boolean matchesSimple(String internal) {
            String s = simple(internal);
            if (spec.name().matcher(s).matches()) {
                return true;
            }
            int d = s.lastIndexOf('$');
            return d >= 0 && spec.name().matcher(s.substring(d + 1)).matches();
        }

        /** For {@code Owner.member} patterns: the owner's simple name matches {@code Owner}. */
        private boolean ownerFilterOk(int oid) {
            if (spec.owner() == null) {
                return true;
            }
            if (oid < 0) {
                return false;
            }
            if (!ownerFilterTested.get(oid)) {
                ownerFilterTested.set(oid);
                if (ownerFilterOk(seg.string(oid), false)) {
                    ownerFilterMatched.set(oid);
                }
            }
            return ownerFilterMatched.get(oid);
        }

        /**
         * @param type true when {@code internal} is the matched type itself: its package or outer
         *             class must match the owner part ({@code pkg.Type} or {@code Outer.Inner})
         */
        private boolean ownerFilterOk(String internal, boolean type) {
            if (spec.owner() == null) {
                return true;
            }
            if (internal == null) {
                return false;
            }
            if (type) {
                int slash = internal.lastIndexOf('/');
                String pkg = slash < 0 ? "" : internal.substring(0, slash);
                String pkgSimple = pkg.substring(pkg.lastIndexOf('/') + 1);
                String s = simple(internal);
                int d = s.lastIndexOf('$');
                return spec.owner().matcher(pkgSimple).matches() || d > 0 && spec.owner().matcher(s.substring(0, d)).matches();
            }
            String s = simple(internal);
            return spec.owner().matcher(s).matches() || spec.owner().matcher(s.substring(s.lastIndexOf('$') + 1)).matches();
        }

        /**
         * Classes named in configuration files (web.xml, ejb-jar.xml, Spring XML, MANIFEST,
         * services…). Values that are not a class in the workspace (a package name in a property)
         * are left out. Hits come from the file's line, so {@link Hit#outerClass()} is null.
         */
        private void configReferences() {
            Map<String, Boolean> exists = new HashMap<>();
            for (ConfigRefs.Ref r : ConfigRefs.table(seg).all()) {
                if (stopped()) {
                    return;
                }
                if (r.target() != ConfigRefs.Target.CLASS || !matchesSimple(r.internalName())
                        || !ownerFilterOk(r.internalName(), true)
                        || !exists.computeIfAbsent(r.internalName(), classExists::test)) {
                    continue;
                }
                long key = ((long) r.sym() << 32) | ((long) (r.line() & 0xFFFFF) << 8) | 0xFE;
                if (seen.add(key) && opts.accepts(ia, seg.entryPath(r.sym()))) {
                    out.add(new Hit(new Sym(ia, r.sym()), null, Kind.TYPE, false, r.simpleName(), r.internalName(), r.line(),
                            "named in " + r.fileName() + " (" + r.key() + ")"));
                }
            }
        }

        // -------------------------------------------------------------- results

        private void addRef(int r, Kind kind, String name, String owner, String verb) {
            int shown = shown(seg.refFrom(r));
            if (shown >= 0) {
                add(shown, kind, false, name, owner, seg.refLine(r), verb);
            }
        }

        /** Lambda bodies and other hidden symbols are shown as their enclosing symbol. */
        private int shown(int s) {
            while (s >= 0 && seg.isHidden(s) && seg.parent(s) >= 0) {
                s = seg.parent(s);
            }
            return s;
        }

        private void add(int s, Kind kind, boolean declaration, String name, String owner, int line, String verb) {
            long key = ((long) s << 32) | ((long) (line & 0xFFFFF) << 8) | (kind.ordinal() << 1) | (declaration ? 1 : 0);
            if (!seen.add(key)) {
                return;
            }
            Sym sym = new Sym(ia, s);
            String outer = sym.outerClass();
            if (outer == null || !opts.folders().isEmpty() && !opts.accepts(ia, sym.entryPath())) {
                return;
            }
            if (kind == Kind.TYPE && !declaration && owner != null) {
                int d = owner.indexOf('$', owner.lastIndexOf('/') + 1);
                if (outer.equals(d > 0 ? owner.substring(0, d) : owner)) {
                    return; // a class referring to itself (or its nested types) is not a usage
                }
            }
            out.add(new Hit(sym, outer, kind, declaration, name, owner, line, verb));
        }

        private static String simple(String internal) {
            return internal == null ? "" : internal.substring(internal.lastIndexOf('/') + 1);
        }
    }
}

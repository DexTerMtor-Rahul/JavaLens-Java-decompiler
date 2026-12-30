package com.javalens.index.query;

import com.javalens.index.Flags;
import com.javalens.index.IndexedArchive;
import com.javalens.index.RefKind;
import com.javalens.index.Segment;
import com.javalens.index.Signatures;
import com.javalens.index.Sym;
import com.javalens.index.SymbolKind;
import com.javalens.index.store.StringPool;
import org.roaringbitmap.IntIterator;
import org.roaringbitmap.buffer.BufferFastAggregation;
import org.roaringbitmap.buffer.ImmutableRoaringBitmap;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;

/**
 * Runs a {@link Query} against one segment. Matches are kept in a bounded top-K heap of packed
 * (score, symbol) longs, so a one-letter query over a million symbols allocates almost nothing;
 * highlights are computed only for the hits that are returned. A step is skipped when it cannot
 * beat the worst hit already kept.
 */
final class SegmentSearcher {
    private static final int MAX_SCAN = 250_000;
    // Upper bounds of each step's score (base + best kind bonus), for skipping.
    private static final int CAMEL_MAX = 650 + 40;
    private static final int SUBSTRING_MAX = 490 + 40;
    private static final int MID_CAMEL_MAX = 560 + 40;

    private final IndexedArchive ia;
    private final Segment seg;
    private final Query q;
    private final BooleanSupplier cancelled;
    private final int limit;
    private final SearchOptions opts;
    private final String scopePackage;
    private final String scopeArchive;
    private final int penalty;
    private int counter;
    /** Reads candidate names in place, without creating Strings. */
    private StringPool.Cursor cur;
    private final CamelMatcher.Scratch camel = new CamelMatcher.Scratch();

    // top-K state
    private long[] heap;
    private int size;
    private int total;
    private BitSet seen;
    // special queries (references, annotations) keep full hits
    private final List<SearchHit> special = new ArrayList<>();

    SegmentSearcher(IndexedArchive ia, Query q, BooleanSupplier cancelled, SearchOptions opts) {
        this.ia = ia;
        this.seg = ia.segment();
        this.q = q;
        this.cancelled = cancelled;
        this.opts = opts;
        this.limit = Math.max(1, opts.limit());
        String pkg = null;
        String arc = null;
        for (String s : q.scopes()) {
            if (looksLikeArchive(s)) {
                arc = s.toLowerCase(Locale.ROOT);
            } else {
                pkg = s.replace('.', '/');
            }
        }
        this.scopePackage = pkg;
        this.scopeArchive = arc;
        this.penalty = (ia.library() ? 120 : 0) + 5 * ia.archive().depth();
    }

    /** Matches found (may be a lower bound when steps were skipped). */
    int total() {
        return total;
    }

    private static boolean looksLikeArchive(String s) {
        String l = s.toLowerCase(Locale.ROOT);
        return com.javalens.api.vfs.ArchiveExtensions.isArchiveName(l) || l.contains("!") || l.contains("-");
    }

    boolean archiveInScope() {
        if (scopeArchive == null) {
            return true;
        }
        for (com.javalens.api.vfs.Archive a = ia.archive(); a != null; a = a.parent()) {
            if (a.name().toLowerCase(Locale.ROOT).contains(scopeArchive)) {
                return true;
            }
        }
        return false;
    }

    List<SearchHit> run() {
        if (!archiveInScope()) {
            return List.of();
        }
        switch (q.special()) {
            case ANNOTATED -> {
                annotated();
                return special;
            }
            case REFERENCES -> {
                references();
                return special;
            }
            case INSTRUCTIONS -> {
                return List.of();
            }
            default -> {
                heap = new long[limit];
                cur = seg.stringCursor();
                seen = new BitSet(seg.symbolCount());
                if (q.mode() == Query.Mode.TEXT) {
                    text();
                } else {
                    pattern();
                }
                return materialize();
            }
        }
    }

    private boolean stop() {
        return (++counter & 1023) == 0 && cancelled.getAsBoolean();
    }

    // ------------------------------------------------------------------ top-K heap

    private static long pack(int score, int sym) {
        return ((long) (score + 1_000_000) << 32) | (sym & 0xFFFFFFFFL);
    }

    private int minScore() {
        return size < limit ? Integer.MIN_VALUE : (int) (heap[0] >>> 32) - 1_000_000;
    }

    /** True when a step whose best possible score is {@code max} cannot enter the heap. */
    private boolean cannotImprove(int max) {
        return size == limit && max - penalty <= minScore();
    }

    private void offer(int sym, int base) {
        seen.set(sym);
        total++;
        int score = base + kindBonus(seg.kind(sym)) - penalty - ((seg.flags(sym) & Flags.NESTED) != 0 ? 10 : 0);
        long key = pack(score, sym);
        if (size < limit) {
            heap[size] = key;
            siftUp(size++);
        } else if (key > heap[0]) {
            heap[0] = key;
            siftDown(0);
        }
    }

    private void siftUp(int i) {
        long x = heap[i];
        while (i > 0) {
            int p = (i - 1) >>> 1;
            if (heap[p] <= x) {
                break;
            }
            heap[i] = heap[p];
            i = p;
        }
        heap[i] = x;
    }

    private void siftDown(int i) {
        long x = heap[i];
        int half = size >>> 1;
        while (i < half) {
            int c = 2 * i + 1;
            if (c + 1 < size && heap[c + 1] < heap[c]) {
                c++;
            }
            if (x <= heap[c]) {
                break;
            }
            heap[i] = heap[c];
            i = c;
        }
        heap[i] = x;
    }

    /** Builds hits (with match kind and highlights) for the kept symbols only. */
    private List<SearchHit> materialize() {
        List<SearchHit> out = new ArrayList<>(size);
        String t = q.text();
        for (int i = 0; i < size; i++) {
            int score = (int) (heap[i] >>> 32) - 1_000_000;
            int sym = (int) heap[i];
            String n = seg.name(sym);
            SearchHit.MatchKind mk;
            int[] hl;
            if (q.mode() != Query.Mode.TEXT) {
                mk = SearchHit.MatchKind.PATTERN;
                Matcher m = q.regex().matcher(n);
                hl = q.mode() == Query.Mode.REGEX && m.find() ? range(m.start(), m.end() - m.start()) : new int[0];
            } else if (n.equalsIgnoreCase(t)) {
                mk = SearchHit.MatchKind.EXACT;
                hl = range(0, t.length());
            } else if (n.regionMatches(true, 0, t, 0, t.length())) {
                mk = SearchHit.MatchKind.PREFIX;
                hl = range(0, t.length());
            } else {
                int idx = indexOfIgnoreCase(n, t);
                if (idx >= 0) {
                    mk = SearchHit.MatchKind.SUBSTRING;
                    hl = range(idx, t.length());
                } else {
                    int[] camel = CamelMatcher.match(t, n);
                    mk = SearchHit.MatchKind.CAMEL_CASE;
                    hl = camel == null ? new int[0] : camel;
                }
            }
            out.add(new SearchHit(new Sym(ia, sym), score, mk, hl, seg.line(sym), null));
        }
        return out;
    }

    // ------------------------------------------------------------------ filters and scoring

    private boolean accept(int s) {
        if (seen.get(s) || seg.isHidden(s)) {
            return false;
        }
        SymbolKind k = seg.kind(s);
        if (!q.kinds().contains(k)) {
            return false;
        }
        if (scopePackage != null) {
            String o = seg.owner(s);
            if (o == null || !o.startsWith(scopePackage)) {
                return false;
            }
        }
        if (q.ownerText() != null) {
            String o = seg.owner(s);
            if (o == null) {
                return false;
            }
            String simple = o.substring(o.lastIndexOf('/') + 1);
            String want = q.ownerText();
            String wantSimple = want.substring(want.lastIndexOf('.') + 1);
            if (!simple.regionMatches(true, 0, wantSimple, 0, wantSimple.length())
                    && CamelMatcher.match(wantSimple, simple) == null) {
                return false;
            }
        }
        return opts.folders().isEmpty() || opts.accepts(ia, seg.entryPath(s));
    }

    private static int kindBonus(SymbolKind k) {
        return switch (k) {
            case CLASS, INTERFACE, ENUM, RECORD, ANNOTATION -> 40;
            case METHOD -> 30;
            case FIELD -> 20;
            case RESOURCE -> 15;
            case STRING -> 10;
            case CONSTRUCTOR -> 5;
            default -> 0;
        };
    }

    private static int[] range(int from, int len) {
        int[] r = new int[Math.max(0, len)];
        for (int i = 0; i < r.length; i++) {
            r[i] = from + i;
        }
        return r;
    }

    // ------------------------------------------------------------------ plain text

    private void text() {
        String t = q.text();
        if (t.isEmpty()) {
            return;
        }
        // 1. exact and prefix: binary search on the name order
        int[] r = seg.prefixRange(t);
        if (!scanNames(r[0], r[1], MAX_SCAN, nid -> {
            cur.seek(nid);
            int len = cur.length();
            return len == t.length() ? 1000 + (t.contentEquals(cur) ? 20 : 0) : 850 - Math.min(60, len - t.length());
        })) {
            return;
        }
        boolean camelUseful = t.length() >= 2 && !t.contains(" ");
        // 2. CamelCase abbreviations among names with the same first letter
        if (camelUseful && !cannotImprove(CAMEL_MAX)) {
            int[] fr = seg.prefixRange(t.substring(0, 1));
            if (!scanNames(fr[0], fr[1], MAX_SCAN, nid -> camelBase(nid, t))) {
                return;
            }
        }
        // 3. substring: trigram postings give the candidate names; each is checked once, then
        //    expanded to the symbols that carry it.
        if (t.length() >= 3 && !cannotImprove(SUBSTRING_MAX)) {
            ImmutableRoaringBitmap cand = seg.trigramNameIds(t);
            if (cand != null) {
                IntIterator it = cand.getIntIterator();
                int scanned = 0;
                while (it.hasNext() && scanned < MAX_SCAN) {
                    int nid = it.next();
                    if (stop()) {
                        return;
                    }
                    scanned++;
                    cur.seek(nid);
                    int idx = cur.indexOfIgnoreCase(t);
                    if (idx >= 0) {
                        boolean ws = CamelMatcher.isWordStart(cur, idx);
                        scanned += offerNamed(nid, 450 + (ws ? 40 : 0) - Math.min(40, cur.length() / 4));
                    }
                }
            }
        }
        // 4. abbreviations that start mid-name ("OrdCmd" in "PlaceOrderCommand", "plcOrd" in
        //    "order.place-order.timeout"): candidates share the trigrams of a typed hump.
        if (camelUseful && !cannotImprove(MID_CAMEL_MAX)) {
            List<ImmutableRoaringBitmap> parts = new ArrayList<>();
            for (String hump : humps(t)) {
                ImmutableRoaringBitmap c = hump.length() >= 3 ? seg.trigramNameIds(hump) : null;
                if (c != null) {
                    parts.add(c);
                }
            }
            ImmutableRoaringBitmap c2 = parts.isEmpty() ? null
                    : parts.size() == 1 ? parts.get(0) : BufferFastAggregation.or(parts.toArray(new ImmutableRoaringBitmap[0]));
            if (c2 != null) {
                IntIterator it = c2.getIntIterator();
                int scanned = 0;
                while (it.hasNext() && scanned < MAX_SCAN) {
                    int nid = it.next();
                    if (stop()) {
                        return;
                    }
                    scanned++;
                    cur.seek(nid);
                    if (!cur.subsequenceIgnoreCase(t)) {
                        continue;
                    }
                    int[] pos = CamelMatcher.match(t, cur, camel);
                    if (pos != null) {
                        scanned += offerNamed(nid, 560 - gaps(pos) * 3);
                    }
                }
            }
        }
    }

    private static final int NO_MATCH = Integer.MIN_VALUE;

    /**
     * Visits the distinct names at positions [from, to) of the name order, in name-id order (so
     * the string cursor decodes sequentially). Each name is scored once by {@code scorer}; its
     * symbols are offered only when that score can still enter the top K, so a one-letter prefix
     * over a million symbols touches names, not symbols. Returns false when cancelled.
     */
    private boolean scanNames(int from, int to, int maxScan, java.util.function.IntUnaryOperator scorer) {
        if (from >= to) {
            return true;
        }
        int first = Math.max(0, seg.nameId(seg.byNameAt(from))); // unnamed symbols (id -1) sort first and never match
        int last = seg.nameId(seg.byNameAt(to - 1));
        int start = seg.nameStart(first);
        int scanned = 0;
        for (int nid = first; nid <= last && scanned < maxScan; nid++) {
            int end = seg.nameStart(nid + 1);
            int symFrom = start;
            start = end;
            if (end == symFrom) {
                continue; // a pool string that names no symbol (owner, descriptor, path)
            }
            if (stop()) {
                return false;
            }
            scanned++;
            int base = scorer.applyAsInt(nid);
            if (base == NO_MATCH || cannotImprove(base + 40)) {
                continue;
            }
            for (int p = symFrom; p < end; p++) {
                scanned++;
                int s = seg.byNameAt(p);
                if (accept(s)) {
                    offer(s, base);
                }
            }
        }
        return true;
    }

    /** Score base of a CamelCase match of {@code t} against name {@code nid}, or {@link #NO_MATCH}. */
    private int camelBase(int nid, String t) {
        cur.seek(nid);
        if (!cur.subsequenceIgnoreCase(t)) {
            return NO_MATCH;
        }
        int[] pos = CamelMatcher.match(t, cur, camel);
        return pos == null ? NO_MATCH : 650 - gaps(pos) * 3 - Math.min(40, cur.length() - t.length());
    }

    /** Offers every accepted symbol named {@code nid}; returns how many symbols carry the name. */
    private int offerNamed(int nid, int base) {
        int from = seg.nameStart(nid);
        int to = seg.nameStart(nid + 1);
        for (int p = from; p < to; p++) {
            int s = seg.byNameAt(p);
            if (accept(s)) {
                offer(s, base);
            }
        }
        return to - from;
    }

    /** Runs split before upper-case letters: "plcOrd" → [plc, Ord]. Typed humps are usually word prefixes. */
    static List<String> humps(String t) {
        List<String> out = new ArrayList<>();
        int start = 0;
        for (int i = 1; i <= t.length(); i++) {
            if (i == t.length() || Character.isUpperCase(t.charAt(i))) {
                out.add(t.substring(start, i));
                start = i;
            }
        }
        return out;
    }

    private static int gaps(int[] pos) {
        int g = pos[0];
        for (int i = 1; i < pos.length; i++) {
            if (pos[i] != pos[i - 1] + 1) {
                g++;
            }
        }
        return g;
    }

    static int indexOfIgnoreCase(String hay, String needle) {
        int n = needle.length();
        for (int i = 0; i + n <= hay.length(); i++) {
            if (hay.regionMatches(true, i, needle, 0, n)) {
                return i;
            }
        }
        return -1;
    }

    // ------------------------------------------------------------------ wildcard and regex

    private void pattern() {
        String hint = q.literalHint();
        boolean wildcard = q.mode() == Query.Mode.WILDCARD;
        ImmutableRoaringBitmap cand = hint.length() >= 3 ? seg.trigramNameIds(hint) : null;
        if (cand != null) {
            IntIterator it = cand.getIntIterator();
            while (it.hasNext()) {
                if (stop()) {
                    return;
                }
                int nid = it.next();
                int base = patternBase(nid, wildcard);
                if (base != NO_MATCH) {
                    offerNamed(nid, base);
                }
            }
            return;
        }
        String t = q.text();
        int cut = 0;
        while (wildcard && cut < t.length() && t.charAt(cut) != '*' && t.charAt(cut) != '?') {
            cut++;
        }
        int from = 0;
        int to = seg.byNameLength();
        if (cut > 0) {
            int[] r = seg.prefixRange(t.substring(0, cut));
            from = r[0];
            to = r[1];
        }
        scanNames(from, to, MAX_SCAN * 4, nid -> patternBase(nid, wildcard));
    }

    /** Score base of a wildcard or regex match against name {@code nid}, or {@link #NO_MATCH}. */
    private int patternBase(int nid, boolean wildcard) {
        cur.seek(nid);
        Matcher m = q.regex().matcher(cur);
        return (wildcard ? m.matches() : m.find()) ? 500 - Math.min(60, cur.length() / 2) : NO_MATCH;
    }

    // ------------------------------------------------------------------ special queries

    private boolean scopeOk(int s) {
        return (scopePackage == null || seg.owner(s) != null && seg.owner(s).startsWith(scopePackage))
                && (opts.folders().isEmpty() || opts.accepts(ia, seg.entryPath(s)));
    }

    private void annotated() {
        String want = q.text();
        String wantSimple = want.substring(want.lastIndexOf('.') + 1);
        BitSet done = new BitSet(seg.symbolCount());
        for (int r = 0; r < seg.refCount(); r++) {
            if (seg.refKind(r) != RefKind.ANNOTATION) {
                continue;
            }
            if (stop()) {
                return;
            }
            String owner = seg.refOwner(r);
            String simple = owner.substring(owner.lastIndexOf('/') + 1);
            if (!simple.equalsIgnoreCase(wantSimple) && !(want.contains(".") && Signatures.javaName(owner).equals(want))) {
                continue;
            }
            int from = seg.refFrom(r);
            if (from < 0 || seg.isHidden(from) || done.get(from) || !scopeOk(from)) {
                continue;
            }
            done.set(from);
            total++;
            if (special.size() < limit) {
                special.add(new SearchHit(new Sym(ia, from), 800 + kindBonus(seg.kind(from)) - penalty,
                        SearchHit.MatchKind.ANNOTATED, new int[0], seg.line(from), "@" + simple));
            }
        }
    }

    private void references() {
        String t = q.text();
        String ownerSimple = null;
        int dot = t.lastIndexOf('.');
        if (dot > 0) {
            ownerSimple = t.substring(0, dot);
            ownerSimple = ownerSimple.substring(ownerSimple.lastIndexOf('.') + 1);
            t = t.substring(dot + 1);
        }
        if (ownerSimple == null && !t.isEmpty() && Character.isUpperCase(t.charAt(0))) {
            typeReferences(t);
        }
        for (int r : seg.refsNamed(t)) {
            if (stop()) {
                return;
            }
            String owner = seg.refOwner(r);
            String simple = owner.substring(owner.lastIndexOf('/') + 1);
            if (ownerSimple != null && !simple.equalsIgnoreCase(ownerSimple)) {
                continue;
            }
            int shown = seg.refFrom(r);
            while (shown >= 0 && seg.isHidden(shown) && seg.parent(shown) >= 0) {
                shown = seg.parent(shown); // lambda bodies → enclosing symbol
            }
            if (shown < 0 || !scopeOk(shown)) {
                continue;
            }
            String verb = switch (seg.refKind(r)) {
                case CALL -> "calls ";
                case FIELD_READ -> "reads ";
                case FIELD_WRITE -> "writes ";
                default -> "uses ";
            };
            total++;
            if (special.size() < limit) {
                special.add(new SearchHit(new Sym(ia, shown), 700 - penalty, SearchHit.MatchKind.REFERENCE, new int[0],
                        seg.refLine(r), verb + Signatures.simpleTypeName(owner) + "." + t));
            }
        }
    }

    /** {@code ref:Order}: instantiations, casts and declarations that use a type with that simple name. */
    private void typeReferences(String simpleName) {
        java.util.Map<Integer, Boolean> ownerOk = new java.util.HashMap<>();
        java.util.Set<Long> seen = new java.util.HashSet<>();
        for (int r = 0; r < seg.refCount(); r++) {
            RefKind k = seg.refKind(r);
            if (k != RefKind.NEW && k != RefKind.TYPE_USE && k != RefKind.TYPE_REF) {
                continue;
            }
            if ((r & 1023) == 0 && stop()) {
                return;
            }
            int oid = seg.refOwnerId(r);
            Boolean ok = ownerOk.get(oid);
            if (ok == null) {
                String owner = seg.string(oid);
                ok = owner.substring(owner.lastIndexOf('/') + 1).equals(simpleName);
                ownerOk.put(oid, ok);
            }
            if (!ok) {
                continue;
            }
            int shown = seg.refFrom(r);
            while (shown >= 0 && seg.isHidden(shown) && seg.parent(shown) >= 0) {
                shown = seg.parent(shown);
            }
            if (shown < 0 || !scopeOk(shown) || !seen.add(((long) shown << 32) | seg.refLine(r))) {
                continue;
            }
            String verb = switch (k) {
                case NEW -> "new ";
                case TYPE_REF -> "declares ";
                default -> "uses ";
            };
            total++;
            if (special.size() < limit) {
                special.add(new SearchHit(new Sym(ia, shown), 700 - penalty, SearchHit.MatchKind.REFERENCE, new int[0],
                        seg.refLine(r), verb + simpleName));
            }
        }
    }
}

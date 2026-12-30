package com.javalens.index.graph;

import com.javalens.api.vfs.ArchiveFormat;
import com.javalens.index.Flags;
import com.javalens.index.IndexedArchive;
import com.javalens.index.RefKind;
import com.javalens.index.Segment;
import com.javalens.index.Sym;
import com.javalens.index.SymbolKind;
import com.javalens.index.WorkspaceIndex;
import com.javalens.index.build.IntList;
import com.javalens.index.build.LongIntMap;
import com.javalens.index.store.StringPool;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.stream.IntStream;

/**
 * Who calls whom over all archives of a workspace.
 *
 * <p>Nothing is computed for the whole workspace beforehand except a directory: which references of
 * which archive are to which class. The callers of the methods of a class are read together when they
 * are asked for the first time, as compact arrays (offsets and callers), and kept until there are too
 * many of them. So the graph grows with its use and the first search doesn't wait for all of it.
 *
 * <p>Classes have numbers here, methods and fields have their symbol number counted through all
 * archives ("node"), and names are compared by a 64-bit hash, so archives with different string
 * pools are compared without creating a string. Safe to use from several threads.
 */
public final class CallGraph {
    /** Memory for the callers that were read. */
    private static final long KEEP = 64L << 20;

    /** How a caller leads to what it calls; stored beside the line. */
    static final int CALL = 0;
    static final int READ = 1;
    static final int WRITE = 2;

    private final WorkspaceIndex index;
    private final List<IndexedArchive> archives;
    private final Segment[] segments;
    /** The first node of each archive. */
    private final int[] base;
    private final boolean[] library;

    // ---- classes: hash of the internal name → number
    private final LongIntMap numbers = new LongIntMap(1 << 16);
    /** For each archive, the string ids of the classes it declares, ascending, and their numbers. */
    private final int[][] typeIds;
    private final int[][] typeNumbers;
    /** For each class, where the references to it are: archive, first and last position. */
    private final Lists uses;
    private final int[] useArchive;
    private final int[] useFirst;
    private final int[] useEnd;
    /** For each class, the nodes of its declarations, the application's before those of libraries. */
    private final Lists declarations;
    private final int[] declaration;
    private final Lists supers;
    private final int[] superOf;
    private final Lists subs;
    private final int[] subOf;

    private final Members[] members;
    private final Map<Integer, Callers> callers = new LinkedHashMap<>(64, 0.75f, true);
    private long kept;
    private volatile StartingPoints startingPoints;

    /** Where the values of each key begin in an array that has them all. */
    private static final class Lists {
        private final int[] start;

        private Lists(int[] keys, int count) {
            start = new int[count + 1];
            for (int k : keys) {
                start[k + 1]++;
            }
            for (int i = 0; i < count; i++) {
                start[i + 1] += start[i];
            }
        }

        private int[] sorted(int[] keys, int[] values) {
            int[] at = Arrays.copyOf(start, start.length - 1);
            int[] out = new int[values.length];
            for (int i = 0; i < keys.length; i++) {
                out[at[keys[i]]++] = values[i];
            }
            return out;
        }

        private int from(int key) {
            return start[key];
        }

        private int to(int key) {
            return start[key + 1];
        }
    }

    /** What a class declares: signature → node. */
    private record Members(long[] signatures, int[] nodes) {
        private int find(long signature) {
            int i = Arrays.binarySearch(signatures, signature);
            return i < 0 ? -1 : nodes[i];
        }
    }

    /**
     * The callers of all methods and fields of a class, as it is named in the calls.
     *
     * @param lines the line of the first call from there, times four, plus how
     */
    private record Callers(long[] signatures, int[] start, int[] from, int[] lines) {
        private long bytes() {
            return 120 + 12L * signatures.length + 8L * from.length;
        }
    }

    interface Sink {
        /** @param line of the first call, times four, plus how */
        void caller(int node, int line);
    }

    public CallGraph(WorkspaceIndex index) {
        this.index = index;
        archives = index.archives();
        int n = archives.size();
        segments = new Segment[n];
        base = new int[n + 1];
        library = new boolean[n];
        for (int a = 0; a < n; a++) {
            segments[a] = archives.get(a).segment();
            library[a] = archives.get(a).library();
            base[a + 1] = Math.addExact(base[a], segments[a].symbolCount());
        }
        Read[] read = new Read[n];
        IntStream.range(0, n).parallel().forEach(a -> read[a] = Read.of(segments[a]));

        IntList useOf = new IntList(1 << 14);
        IntList useIn = new IntList(1 << 14);
        IntList first = new IntList(1 << 14);
        IntList end = new IntList(1 << 14);
        IntList declared = new IntList(1 << 14);
        IntList type = new IntList(1 << 14);
        typeIds = new int[n][];
        typeNumbers = new int[n][];
        for (int a : ordered()) {
            Read r = read[a];
            for (int i = 0; i < r.owners.length; i++) {
                useOf.add(number(r.owners[i]));
                useIn.add(a);
                first.add(r.first[i]);
                end.add(r.first[i + 1]);
            }
            typeIds[a] = r.typeIds;
            typeNumbers[a] = new int[r.types.length];
            for (int i = 0; i < r.types.length; i++) {
                typeNumbers[a][i] = number(r.types[i]);
                if (archives.get(a).archive().format() != ArchiveFormat.JRT) {
                    declared.add(typeNumbers[a][i]);
                    type.add(base[a] + r.typeSymbols[i]);
                }
            }
        }
        IntList sub = new IntList(1 << 14);
        IntList sup = new IntList(1 << 14);
        LongIntMap seen = new LongIntMap(1 << 14);
        for (Read r : read) {
            for (int e = 0; e < r.sub.length; e++) {
                int below = number(r.sub[e]);
                int above = number(r.sup[e]);
                if (seen.getOrPut((long) below << 32 | above, sub.size()) == sub.size()) { // not known from another archive
                    sub.add(below);
                    sup.add(above);
                }
            }
        }
        int classes = numbers.size();
        int[] of = useOf.toArray();
        uses = new Lists(of, classes);
        useArchive = uses.sorted(of, useIn.toArray());
        useFirst = uses.sorted(of, first.toArray());
        useEnd = uses.sorted(of, end.toArray());
        int[] in = declared.toArray();
        declarations = new Lists(in, classes);
        declaration = declarations.sorted(in, type.toArray());
        int[] below = sub.toArray();
        int[] above = sup.toArray();
        supers = new Lists(below, classes);
        superOf = supers.sorted(below, above);
        subs = new Lists(above, classes);
        subOf = subs.sorted(above, below);
        members = new Members[classes];
    }

    /** The application's archives first, so its classes win over those of libraries, as in {@link WorkspaceIndex#findType}. */
    private int[] ordered() {
        return IntStream.concat(IntStream.range(0, library.length).filter(a -> !library[a]), IntStream.range(0, library.length).filter(a -> library[a])).toArray();
    }

    private int number(long name) {
        return numbers.getOrPut(name, numbers.size());
    }

    /** What the directory needs of one archive, so archives can be read side by side. */
    private static final class Read {
        private long[] owners;
        private int[] first;
        private int[] typeIds;
        private int[] typeSymbols;
        private long[] types;
        private long[] sub;
        private long[] sup;

        private static Read of(Segment s) {
            Read r = new Read();
            StringPool.Cursor c = s.stringCursor();
            IntList first = new IntList(256);
            IntList ids = new IntList(256);
            int refs = s.refCount();
            for (int i = 0; i < refs; i = s.endOfOwner(i)) {
                int id = s.refOwnerId(s.refByOwner(i));
                if (id >= 0) {
                    ids.add(id);
                    first.add(i);
                }
            }
            first.add(refs);
            r.first = first.toArray();
            r.owners = hashes(c, ids.toArray());
            r.typeSymbols = s.typeSymbols();
            r.typeIds = new int[r.typeSymbols.length];
            for (int i = 0; i < r.typeIds.length; i++) {
                r.typeIds[i] = s.ownerId(r.typeSymbols[i]);
            }
            r.types = hashes(c, r.typeIds);
            int[] sub = new int[s.edgeCount()];
            int[] sup = new int[sub.length];
            for (int e = 0; e < sub.length; e++) {
                sub[e] = s.edgeSubId(e);
                sup[e] = s.edgeSuperId(e);
            }
            r.sub = hashes(c, sub);
            r.sup = hashes(c, sup);
            return r;
        }

        private static long[] hashes(StringPool.Cursor c, int[] ids) {
            long[] out = new long[ids.length];
            for (int i = 0; i < ids.length; i++) {
                c.seek(ids[i]);
                out[i] = hash(c);
            }
            return out;
        }
    }

    // ------------------------------------------------------------------ names

    static long hash(CharSequence s) {
        long h = 0xcbf29ce484222325L;
        for (int i = 0, n = s.length(); i < n; i++) {
            h = (h ^ s.charAt(i)) * 0x100000001b3L;
        }
        return mix(h);
    }

    private static long mix(long h) {
        h ^= h >>> 33;
        h *= 0xff51afd7ed558ccdL;
        h ^= h >>> 33;
        h *= 0xc4ceb9fe1a85ec53L;
        return h ^ h >>> 33;
    }

    /** Name and descriptor of a method or field; {@code <init>} for constructors. */
    private static long signature(long name, long descriptor) {
        return mix(name * 31 + descriptor);
    }

    private static final long CONSTRUCTOR = hash("<init>");
    private static final long NOTHING = hash("");

    private static long hash(StringPool.Cursor c, int id) {
        if (id < 0) {
            return NOTHING;
        }
        c.seek(id);
        return hash(c);
    }

    // ------------------------------------------------------------------ nodes and classes

    int nodes() {
        return base[base.length - 1];
    }

    private int archiveOf(int node) {
        int i = Arrays.binarySearch(base, 0, base.length, node);
        if (i < 0) {
            return -i - 2;
        }
        while (i + 1 < base.length && base[i + 1] == node) { // archives without symbols
            i++;
        }
        return i;
    }

    Sym sym(int node) {
        int a = archiveOf(node);
        return new Sym(archives.get(a), node - base[a]);
    }

    WorkspaceIndex index() {
        return index;
    }

    /** The node of a symbol. The same class in several archives is one, so this can be the one in another archive. */
    int node(Sym s) {
        for (int a = 0; a < segments.length; a++) {
            if (segments[a] == s.segment() && archives.get(a).archive() == s.archive().archive()) {
                return canonical(a, s.id());
            }
        }
        return -1;
    }

    SymbolKind kind(int node) {
        int a = archiveOf(node);
        return segments[a].kind(node - base[a]);
    }

    int flags(int node) {
        int a = archiveOf(node);
        return segments[a].flags(node - base[a]);
    }

    boolean isLibrary(int node) {
        return library[archiveOf(node)];
    }

    /** The number of the class a method, field or type is in, or -1. */
    int classOf(int node) {
        int a = archiveOf(node);
        return classOf(a, node - base[a]);
    }

    private int classOf(int archive, int sym) {
        int i = Arrays.binarySearch(typeIds[archive], segments[archive].ownerId(sym));
        return i < 0 ? -1 : typeNumbers[archive][i];
    }

    int classNamed(String internalName) {
        return numbers.get(hash(internalName));
    }

    /** The type symbol of a class, or -1 when it is in no open archive. The classes of a JDK count as not open. */
    int typeOf(int c) {
        return c < 0 || declarations.from(c) == declarations.to(c) ? -1 : declaration[declarations.from(c)];
    }

    /** In how many archives a class is. */
    int copies(int c) {
        return c < 0 ? 0 : declarations.to(c) - declarations.from(c);
    }

    private int canonical(int archive, int sym) {
        int node = base[archive] + sym;
        int c = classOf(archive, sym);
        if (copies(c) < 2) {
            return node;
        }
        if (segments[archive].kind(sym).isType()) {
            return typeOf(c);
        }
        int same = members(c).find(signatureOf(node));
        return same < 0 ? node : same;
    }

    private long signatureOf(int node) {
        int a = archiveOf(node);
        return signatureOf(segments[a], node - base[a], segments[a].stringCursor());
    }

    private static long signatureOf(Segment s, int sym, StringPool.Cursor c) {
        long name = s.kind(sym) == SymbolKind.CONSTRUCTOR ? CONSTRUCTOR : hash(c, s.nameId(sym));
        return signature(name, hash(c, s.descId(sym)));
    }

    private Members members(int c) {
        Members m = members[c];
        if (m != null) {
            return m;
        }
        LongIntMap found = new LongIntMap(16);
        for (int d = declarations.from(c); d < declarations.to(c); d++) {
            int a = archiveOf(declaration[d]);
            Segment s = segments[a];
            StringPool.Cursor cursor = s.stringCursor();
            for (int sym : s.members(declaration[d] - base[a])) {
                found.getOrPut(signatureOf(s, sym, cursor), base[a] + sym);
            }
        }
        long[] signatures = found.keys();
        Arrays.sort(signatures);
        int[] nodes = new int[signatures.length];
        for (int i = 0; i < nodes.length; i++) {
            nodes[i] = found.get(signatures[i]);
        }
        m = new Members(signatures, nodes);
        members[c] = m; // two threads may both read it; the result is the same
        return m;
    }

    /** The methods, constructors and fields a class declares. */
    int[] membersOf(int c) {
        return members(c).nodes();
    }

    // ------------------------------------------------------------------ callers

    private Callers callers(int c) {
        synchronized (callers) {
            Callers known = callers.get(c);
            if (known != null) {
                return known;
            }
        }
        Callers read = read(c);
        synchronized (callers) {
            if (callers.put(c, read) == null) {
                kept += read.bytes();
                var eldest = callers.entrySet().iterator();
                while (kept > KEEP && callers.size() > 1) {
                    kept -= eldest.next().getValue().bytes();
                    eldest.remove();
                }
            }
        }
        return read;
    }

    private Callers read(int c) {
        LongIntMap found = new LongIntMap(16);
        IntList which = new IntList(16);
        IntList from = new IntList(16);
        IntList lines = new IntList(16);
        for (int u = uses.from(c); u < uses.to(c); u++) {
            int a = useArchive[u];
            Segment s = segments[a];
            StringPool.Cursor cursor = s.stringCursor();
            LongIntMap here = new LongIntMap(16);
            int before = -1;
            int node = -1;
            for (int i = useFirst[u]; i < useEnd[u]; i++) {
                int r = s.refByOwner(i);
                RefKind k = s.refKind(r);
                int how = k == RefKind.CALL ? CALL : k == RefKind.FIELD_READ ? READ : k == RefKind.FIELD_WRITE ? WRITE : -1;
                if (how < 0) {
                    continue;
                }
                long ids = (long) s.refNameId(r) << 32 | s.refDescId(r) & 0xffffffffL;
                int signature = here.get(ids);
                if (signature < 0) {
                    signature = found.getOrPut(signature(hash(cursor, s.refNameId(r)), hash(cursor, s.refDescId(r))), found.size());
                    here.getOrPut(ids, signature);
                }
                int f = s.refFrom(r);
                if (f != before) {
                    before = f;
                    node = canonical(a, f);
                }
                which.add(signature);
                from.add(node);
                lines.add(Math.max(0, s.refLine(r)) << 2 | how);
            }
        }
        return sorted(found, which, from, lines);
    }

    /** The callers by signature. More calls from the same place become one. */
    private static Callers sorted(LongIntMap found, IntList which, IntList from, IntList lines) {
        long[] signatures = found.keys();
        Arrays.sort(signatures);
        int n = signatures.length;
        int[] place = new int[n];
        for (int i = 0; i < n; i++) {
            place[found.get(signatures[i])] = i;
        }
        int[] start = new int[n + 1];
        for (int i = 0; i < which.size(); i++) {
            start[place[which.get(i)] + 1]++;
        }
        for (int i = 0; i < n; i++) {
            start[i + 1] += start[i];
        }
        int[] at = Arrays.copyOf(start, n);
        int[] last = new int[n];
        int[] f = new int[which.size()];
        int[] l = new int[which.size()];
        for (int i = 0; i < which.size(); i++) {
            int s = place[which.get(i)];
            if (at[s] > start[s] && f[at[s] - 1] == from.get(i)) {
                continue;
            }
            f[at[s]] = from.get(i);
            l[at[s]++] = lines.get(i);
            last[s]++;
        }
        int[] tight = new int[n + 1];
        for (int i = 0; i < n; i++) {
            tight[i + 1] = tight[i] + last[i];
            System.arraycopy(f, start[i], f, tight[i], last[i]);
            System.arraycopy(l, start[i], l, tight[i], last[i]);
        }
        return new Callers(signatures, tight, tight[n] == f.length ? f : Arrays.copyOf(f, tight[n]), tight[n] == l.length ? l : Arrays.copyOf(l, tight[n]));
    }

    private boolean callers(int c, long signature, Sink to) {
        Callers all = callers(c);
        int i = Arrays.binarySearch(all.signatures(), signature);
        if (i < 0) {
            return false;
        }
        for (int k = all.start()[i]; k < all.start()[i + 1]; k++) {
            to.caller(all.from()[k], all.lines()[k]);
        }
        return true;
    }

    /**
     * Everything that can call a method, or that uses a field. A method can also be called through a type
     * above its class, and one that isn't overridden through a type below; then again through the
     * interfaces of that one. Types that aren't open are not followed: {@code Object.toString} would
     * connect everything with everything.
     */
    void callersOf(int node, Sink to, BooleanSupplier stop) {
        int c = classOf(node);
        if (c < 0) {
            return;
        }
        long signature = signatureOf(node);
        callers(c, signature, to);
        SymbolKind k = kind(node);
        int flags = flags(node);
        if (k == SymbolKind.CONSTRUCTOR || Flags.has(flags, Flags.PRIVATE)) {
            return;
        }
        boolean above = k == SymbolKind.METHOD && !Flags.has(flags, Flags.STATIC);
        LongIntMap seen = new LongIntMap(16);
        seen.getOrPut(c, 0);
        IntList todo = new IntList(8);
        todo.add(c);
        IntList up = new IntList(8);
        for (int i = 0; i < todo.size() && !stop.getAsBoolean(); i++) {
            int at = todo.get(i);
            if (i > 0) {
                callers(at, signature, to);
            }
            if (above) {
                addSupers(at, seen, up);
            }
            for (int s = subs.from(at); s < subs.to(at); s++) {
                int below = subOf[s];
                if (typeOf(below) >= 0 && members(below).find(signature) < 0 && seen.get(below) < 0) {
                    seen.getOrPut(below, 0);
                    todo.add(below);
                }
            }
        }
        for (int i = 0; i < up.size() && !stop.getAsBoolean(); i++) {
            callers(up.get(i), signature, to);
            addSupers(up.get(i), seen, up);
        }
    }

    private void addSupers(int c, LongIntMap seen, IntList to) {
        for (int s = supers.from(c); s < supers.to(c); s++) {
            int above = superOf[s];
            if (typeOf(above) >= 0 && seen.get(above) < 0) {
                seen.getOrPut(above, 0);
                to.add(above);
            }
        }
    }

    /** Calls and uses of what a class only inherits, written with the name of this class. */
    void callersOfInherited(int c, Sink to) {
        Callers all = callers(c);
        Members own = members(c);
        for (int i = 0; i < all.signatures().length; i++) {
            if (own.find(all.signatures()[i]) < 0) {
                for (int k = all.start()[i]; k < all.start()[i + 1]; k++) {
                    to.caller(all.from()[k], all.lines()[k]);
                }
            }
        }
    }

    /** The methods and types with an annotation. */
    void annotated(String annotation, IntConsumer to) {
        int c = classNamed(annotation);
        for (int u = c < 0 ? 0 : uses.from(c); c >= 0 && u < uses.to(c); u++) {
            Segment s = segments[useArchive[u]];
            for (int i = useFirst[u]; i < useEnd[u]; i++) {
                int r = s.refByOwner(i);
                if (s.refKind(r) == RefKind.ANNOTATION) {
                    to.accept(canonical(useArchive[u], s.refFrom(r)));
                }
            }
        }
    }

    // ------------------------------------------------------------------ searching

    /** Reads what every search needs, such as the configuration files, so that the first one doesn't wait for it. */
    public void prepare() {
        startingPoints();
    }

    StartingPoints startingPoints() {
        StartingPoints p = startingPoints;
        if (p == null) {
            synchronized (members) {
                p = startingPoints;
                if (p == null) {
                    p = new StartingPoints(this);
                    startingPoints = p;
                }
            }
        }
        return p;
    }

    /**
     * Looks for every way that leads to a method, field or class.
     *
     * @param libraries false doesn't go through callers that are only in libraries
     */
    public CallSearch search(Sym target, boolean libraries) {
        return new CallSearch(this, target, libraries);
    }

    /** Heap bytes of the directory and of the callers that are kept. */
    public long estimatedBytes() {
        long b = 0;
        for (int a = 0; a < typeIds.length; a++) {
            b += 8L * typeIds[a].length;
        }
        b += 12L * useArchive.length + 4L * declaration.length + 8L * superOf.length + 20L * members.length;
        for (Members m : members) {
            b += m == null ? 0 : 60 + 12L * m.nodes().length;
        }
        synchronized (callers) {
            return b + kept;
        }
    }
}

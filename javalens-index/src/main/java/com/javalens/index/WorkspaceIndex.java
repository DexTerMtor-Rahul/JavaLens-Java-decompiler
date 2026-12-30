package com.javalens.index;

import com.javalens.api.vfs.Archive;
import com.javalens.index.graph.CallGraph;
import com.javalens.index.query.Query;
import com.javalens.index.query.QueryEngine;
import com.javalens.index.query.SearchOptions;
import com.javalens.index.query.SearchResult;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/**
 * The searchable index of a whole workspace: every indexed archive, including nested ones.
 * Immutable; opening or closing an archive produces a new instance. Cross-archive maps (types
 * by name, the type graph) are built lazily on first use.
 */
public final class WorkspaceIndex {
    private final List<IndexedArchive> archives;
    private volatile Map<String, List<Sym>> typesByName;
    private volatile Map<String, List<String[]>> supers;
    private volatile Map<String, List<String>> subs;
    private volatile CallGraph calls;

    public WorkspaceIndex(List<IndexedArchive> archives) {
        this.archives = List.copyOf(archives);
    }

    public static final WorkspaceIndex EMPTY = new WorkspaceIndex(List.of());

    public List<IndexedArchive> archives() {
        return archives;
    }

    public Optional<IndexedArchive> forArchive(Archive a) {
        for (IndexedArchive ia : archives) {
            if (ia.archive() == a) {
                return Optional.of(ia);
            }
        }
        return Optional.empty();
    }

    public int classCount() {
        return archives.stream().mapToInt(a -> a.segment().classCount()).sum();
    }

    public long symbolCount() {
        return archives.stream().mapToLong(a -> a.segment().symbolCount()).sum();
    }

    public long referenceCount() {
        return archives.stream().mapToLong(a -> a.segment().refCount()).sum();
    }

    // ------------------------------------------------------------------ search

    public SearchResult search(String query, SearchOptions opts) {
        return search(Query.parse(query), opts, () -> false);
    }

    public SearchResult search(Query q, SearchOptions opts, BooleanSupplier cancelled) {
        return QueryEngine.search(archives, q, opts, cancelled);
    }

    // ------------------------------------------------------------------ types

    private Map<String, List<Sym>> typesByName() {
        Map<String, List<Sym>> m = typesByName;
        if (m == null) {
            synchronized (this) {
                m = typesByName;
                if (m == null) {
                    m = new HashMap<>();
                    // Application archives first, so they win lookups over libraries.
                    List<IndexedArchive> ordered = new ArrayList<>(archives);
                    ordered.sort(Comparator.comparing(IndexedArchive::library));
                    for (IndexedArchive ia : ordered) {
                        Segment s = ia.segment();
                        for (int t : s.typeSymbols()) {
                            m.computeIfAbsent(s.owner(t), k -> new ArrayList<>(1)).add(new Sym(ia, t));
                        }
                    }
                    typesByName = m;
                }
            }
        }
        return m;
    }

    /** Declaration of a type by internal name; application archives win over libraries. */
    public Optional<Sym> findType(String internalName) {
        List<Sym> l = typesByName().get(internalName);
        return l == null || l.isEmpty() ? Optional.empty() : Optional.of(l.get(0));
    }

    /** Files (resources) named exactly {@code fileName} in any archive, e.g. {@code OrderService.java}. */
    public List<Sym> findResourcesNamed(String fileName) {
        List<Sym> out = new ArrayList<>();
        for (IndexedArchive ia : archives) {
            Segment s = ia.segment();
            int id = s.stringId(fileName);
            if (id < 0) {
                continue;
            }
            for (int i = s.nameStart(id), end = s.nameStart(id + 1); i < end; i++) {
                int sym = s.byNameAt(i);
                if (s.nameId(sym) == id && s.kind(sym) == SymbolKind.RESOURCE) {
                    out.add(new Sym(ia, sym));
                }
            }
        }
        return out;
    }

    /**
     * The {@code .java} source of a class among the open archives (a sources jar, {@code src/}
     * in a WAR…), preferring one inside {@code context}'s application; null when there is none.
     */
    public Sym findSourceFile(String internalName, com.javalens.api.vfs.Archive context) {
        String outer = internalName;
        int d = outer.indexOf('$', outer.lastIndexOf('/') + 1);
        if (d > 0) {
            outer = outer.substring(0, d);
        }
        String rel = outer + ".java";
        Sym best = null;
        for (Sym r : findResourcesNamed(rel.substring(rel.lastIndexOf('/') + 1))) {
            String p = r.entryPath();
            if (p.equals(rel) || p.endsWith("/" + rel)) {
                if (context == null || r.archive().within(context.outermost())) {
                    return r;
                }
                if (best == null) {
                    best = r;
                }
            }
        }
        return best;
    }

    /** Every archive that declares {@code internalName} (duplicates across jars are common). */
    public List<Sym> findTypes(String internalName) {
        return typesByName().getOrDefault(internalName, List.of());
    }

    /** Members of a type symbol. */
    public List<Sym> members(Sym type) {
        int[] ids = type.segment().members(type.id());
        List<Sym> out = new ArrayList<>(ids.length);
        for (int id : ids) {
            out.add(new Sym(type.archive(), id));
        }
        return out;
    }

    /** A member of {@code owner} with the given JVM name and descriptor, searching super types. */
    public Optional<Sym> findMember(String owner, String jvmName, String desc) {
        return findMember(owner, jvmName, desc, s -> true);
    }

    /** Like {@link #findMember(String, String, String)} but only members accepted by {@code filter}. */
    public Optional<Sym> findMember(String owner, String jvmName, String desc, java.util.function.Predicate<Sym> filter) {
        Deque<String> todo = new ArrayDeque<>();
        Set<String> seen = new HashSet<>();
        todo.add(owner);
        while (!todo.isEmpty()) {
            String t = todo.poll();
            if (!seen.add(t)) {
                continue;
            }
            Optional<Sym> type = findType(t);
            if (type.isEmpty()) {
                continue;
            }
            for (Sym m : members(type.get())) {
                if (m.jvmName().equals(jvmName) && (desc == null || desc.equals(m.desc())) && filter.test(m)) {
                    return Optional.of(m);
                }
            }
            for (String[] sup : supertypesOf(t)) {
                todo.add(sup[0]);
            }
        }
        return Optional.empty();
    }

    private void buildGraph() {
        if (supers != null) {
            return;
        }
        synchronized (this) {
            if (supers != null) {
                return;
            }
            Map<String, List<String[]>> up = new HashMap<>();
            Map<String, List<String>> down = new HashMap<>();
            for (IndexedArchive ia : archives) {
                Segment s = ia.segment();
                for (int e = 0; e < s.edgeCount(); e++) {
                    String sub = s.edgeSub(e);
                    String sup = s.edgeSuper(e);
                    List<String[]> l = up.computeIfAbsent(sub, k -> new ArrayList<>(2));
                    boolean dup = false;
                    for (String[] x : l) {
                        if (x[0].equals(sup)) {
                            dup = true;
                            break;
                        }
                    }
                    if (!dup) {
                        l.add(new String[]{sup, s.edgeKind(e) == 0 ? "extends" : "implements"});
                        down.computeIfAbsent(sup, k -> new ArrayList<>(2)).add(sub);
                    }
                }
            }
            subs = down;
            supers = up;
        }
    }

    /** Direct super types: {@code [internalName, "extends"|"implements"]}. */
    public List<String[]> supertypesOf(String internalName) {
        buildGraph();
        return supers.getOrDefault(internalName, List.of());
    }

    /** Direct sub types (classes extending, interfaces or classes implementing). */
    public List<String> subtypesOf(String internalName) {
        buildGraph();
        return subs.getOrDefault(internalName, List.of());
    }

    /** All transitive sub types. */
    public Set<String> allSubtypes(String internalName) {
        Set<String> out = new LinkedHashSet<>();
        Deque<String> todo = new ArrayDeque<>(subtypesOf(internalName));
        while (!todo.isEmpty()) {
            String t = todo.poll();
            if (out.add(t)) {
                todo.addAll(subtypesOf(t));
            }
        }
        return out;
    }

    /** All transitive super types, nearest first. */
    public List<String> allSupertypes(String internalName) {
        List<String> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Deque<String> todo = new ArrayDeque<>();
        todo.add(internalName);
        while (!todo.isEmpty()) {
            String t = todo.poll();
            for (String[] s : supertypesOf(t)) {
                if (seen.add(s[0])) {
                    out.add(s[0]);
                    todo.add(s[0]);
                }
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ usages

    /**
     * Places that use {@code target}: call sites and field accesses for members (including calls
     * through sub types), and instantiations, casts, annotations and sub types for types.
     */
    public List<Usage> usages(Sym target, BooleanSupplier cancelled) {
        List<Usage> out = new ArrayList<>();
        SymbolKind k = target.kind();
        if (k.isType()) {
            String t = target.owner();
            // Configuration files first: where the class is wired in (web.xml, ejb-jar.xml, Spring…).
            for (IndexedArchive ia : archives) {
                if (cancelled.getAsBoolean()) {
                    break;
                }
                for (com.javalens.index.query.ConfigRefs.Ref r : com.javalens.index.query.ConfigRefs.table(ia.segment()).toClass(t)) {
                    out.add(new Usage(new Sym(ia, r.sym()), RefKind.CONFIG, r.line(), r.fileName() + " · " + r.key()));
                }
            }
            for (IndexedArchive ia : archives) {
                if (cancelled.getAsBoolean()) {
                    break;
                }
                Segment s = ia.segment();
                int tId = s.stringId(t);
                if (tId < 0) {
                    continue;
                }
                Set<Long> seen = new HashSet<>();
                for (int r : s.refsToOwner(t)) {
                    int from = visibleFrom(s, s.refFrom(r));
                    if (from < 0 || s.ownerId(from) == tId && s.kind(from).isType()) {
                        continue;
                    }
                    long key = ((long) from << 32) | s.refLine(r);
                    if (seen.add(key)) {
                        out.add(new Usage(new Sym(ia, from), s.refKind(r), s.refLine(r), describe(s, r)));
                    }
                }
            }
            Set<String> direct = new HashSet<>(subtypesOf(t));
            for (String sub : allSubtypes(t)) {
                String how = direct.contains(sub) ? "extends " : "extends (indirectly) ";
                findType(sub).ifPresent(st -> out.add(new Usage(st, null, st.line(), how + Signatures.simpleTypeName(t))));
            }
        } else if (k.isMember()) {
            Set<String> owners = new HashSet<>();
            owners.add(target.owner());
            owners.addAll(allSubtypes(target.owner()));
            String name = target.jvmName();
            String desc = target.desc();
            for (IndexedArchive ia : archives) {
                if (cancelled.getAsBoolean()) {
                    break;
                }
                Segment s = ia.segment();
                // Compare string ids, not strings: decode each distinct owner once per segment.
                int descId = desc == null ? -1 : s.stringId(desc);
                if (desc != null && descId < 0) {
                    continue; // no reference in this archive has that descriptor
                }
                Map<Integer, Boolean> ownerOk = new HashMap<>();
                for (int r : s.refsNamed(name)) {
                    if (desc != null && s.refDescId(r) != descId || s.refKind(r) == RefKind.ANNOTATION) {
                        continue;
                    }
                    int oid = s.refOwnerId(r);
                    Boolean ok = ownerOk.get(oid);
                    if (ok == null) {
                        ok = owners.contains(s.string(oid));
                        ownerOk.put(oid, ok);
                    }
                    if (!ok) {
                        continue;
                    }
                    int from = visibleFrom(s, s.refFrom(r));
                    if (from >= 0) {
                        out.add(new Usage(new Sym(ia, from), s.refKind(r), s.refLine(r), describe(s, r)));
                    }
                }
            }
        } else if (k.isLiteral() || k == SymbolKind.TEXT) {
            for (IndexedArchive ia : archives) {
                Segment s = ia.segment();
                int id = s.stringId(target.name());
                if (id < 0) {
                    continue;
                }
                for (int i = s.nameStart(id), end = s.nameStart(id + 1); i < end; i++) {
                    int sym = s.byNameAt(i);
                    if (s.nameId(sym) == id && s.kind(sym) == k) {
                        int from = k == SymbolKind.TEXT ? sym : visibleFrom(s, s.parent(sym));
                        if (from >= 0) {
                            out.add(new Usage(new Sym(ia, from), null, s.line(sym), target.name()));
                        }
                    }
                }
            }
        }
        return sortUsages(out);
    }

    /**
     * How many {@link #usages} each of these members has. Reads the references to a class once for all
     * of its members, where asking member by member searches every archive again each time.
     *
     * @return a count for every member, 0 included; what was counted so far when {@code cancelled}
     */
    public Map<Sym, Integer> usageCounts(List<Sym> members, BooleanSupplier cancelled) {
        Map<Sym, Integer> out = new HashMap<>();
        Map<String, List<Sym>> byOwner = new HashMap<>();
        for (Sym m : members) {
            byOwner.computeIfAbsent(m.owner(), o -> new ArrayList<>()).add(m);
        }
        byOwner.forEach((owner, ms) -> {
            Set<String> owners = new HashSet<>(allSubtypes(owner));
            owners.add(owner);
            if (owners.size() > ms.size() || ms.stream().anyMatch(m -> !m.kind().isMember() || m.desc() == null)) {
                // More sub types than members (Object, Serializable): by the name of each member is shorter.
                for (Sym m : ms) {
                    if (cancelled.getAsBoolean()) {
                        return;
                    }
                    out.put(m, usages(m, cancelled).size());
                }
                return;
            }
            Map<String, Integer> counts = countReferences(owners, cancelled);
            for (Sym m : ms) {
                out.put(m, counts.getOrDefault(m.jvmName() + ' ' + m.desc(), 0));
            }
        });
        return out;
    }

    /** References to the members of some classes, by name and descriptor. */
    private Map<String, Integer> countReferences(Set<String> owners, BooleanSupplier cancelled) {
        Map<String, Integer> counts = new HashMap<>();
        for (IndexedArchive ia : archives) {
            if (cancelled.getAsBoolean()) {
                break;
            }
            Segment s = ia.segment();
            Map<Long, Integer> here = new HashMap<>();
            for (String owner : owners) {
                for (int r : s.refsToOwner(owner)) {
                    if (s.refKind(r) != RefKind.ANNOTATION && s.refNameId(r) >= 0 && s.refDescId(r) >= 0
                            && visibleFrom(s, s.refFrom(r)) >= 0) {
                        here.merge((long) s.refNameId(r) << 32 | s.refDescId(r), 1, Integer::sum);
                    }
                }
            }
            here.forEach((id, n) -> counts.merge(s.string((int) (id >> 32)) + ' ' + s.string(id.intValue()), n, Integer::sum));
        }
        return counts;
    }

    /** Sorts by archive, owner and line, computing each key once rather than per comparison. */
    private static List<Usage> sortUsages(List<Usage> usages) {
        record Keyed(Usage u, String location, String owner) {
        }
        Map<IndexedArchive, String> locations = new HashMap<>();
        List<Keyed> keyed = new ArrayList<>(usages.size());
        for (Usage u : usages) {
            String owner = u.from().owner();
            keyed.add(new Keyed(u, locations.computeIfAbsent(u.from().archive(), a -> a.archive().location()),
                    owner == null ? "" : owner));
        }
        keyed.sort(Comparator.comparing(Keyed::location).thenComparing(Keyed::owner).thenComparingInt(k -> k.u().line()));
        List<Usage> out = new ArrayList<>(keyed.size());
        for (Keyed k : keyed) {
            out.add(k.u());
        }
        return out;
    }

    /** Lambda bodies and synthetic members are reported as their enclosing visible symbol. */
    private static int visibleFrom(Segment s, int from) {
        int f = from;
        while (f >= 0 && s.isHidden(f)) {
            int p = s.parent(f);
            String n = s.name(f);
            if (p >= 0 && n.startsWith("lambda$")) {
                // javac names lambda bodies lambda$<enclosingMethod>$<n>
                int end = n.indexOf('$', 7);
                String enclosing = end > 7 ? n.substring(7, end) : "";
                if (enclosing.equals("static")) {
                    enclosing = "<clinit>";
                }
                for (int m : s.members(p)) {
                    if (!s.isHidden(m) && (s.name(m).equals(enclosing)
                            || (enclosing.equals("new") && s.kind(m) == SymbolKind.CONSTRUCTOR))) {
                        return m;
                    }
                }
            }
            if (p < 0) {
                // A hidden type (anonymous class): report it as its outer type if indexed here.
                String o = s.owner(f);
                int d = o.lastIndexOf('$');
                return d > 0 ? Math.max(s.findType(o.substring(0, d)), f) : f;
            }
            f = p;
        }
        return f;
    }

    private static String describe(Segment s, int r) {
        String owner = Signatures.simpleTypeName(s.refOwner(r));
        String name = s.refName(r);
        return switch (s.refKind(r)) {
            case CALL -> owner + "." + ("<init>".equals(name) ? "new" : name) + "()";
            case FIELD_READ, FIELD_WRITE -> owner + "." + name;
            case NEW -> "new " + owner;
            case ANNOTATION -> "@" + owner;
            case TYPE_USE, TYPE_REF, CONFIG -> owner;
        };
    }

    /** Who calls whom over all archives, for whole chains of calls. Built on first use, which takes a moment. */
    public CallGraph callGraph() {
        CallGraph g = calls;
        if (g == null) {
            synchronized (this) {
                g = calls;
                if (g == null) {
                    g = new CallGraph(this);
                    calls = g;
                }
            }
        }
        return g;
    }

    /** Callees of a method: what it calls or accesses. */
    public List<Usage> callees(Sym method) {
        Segment s = method.segment();
        List<Usage> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        List<Integer> sources = new ArrayList<>();
        sources.add(method.id());
        // Include lambda bodies declared in the same class that are called from this method.
        for (int r : s.refsFrom(method.id())) {
            if (s.refOwner(r).equals(method.owner()) && s.refName(r).startsWith("lambda$")) {
                for (Sym m : members(method.enclosingType())) {
                    if (m.name().equals(s.refName(r))) {
                        sources.add(m.id());
                    }
                }
            }
        }
        for (int src : sources) {
            for (int r : s.refsFrom(src)) {
                if (s.refKind(r) == RefKind.ANNOTATION || s.refName(r).startsWith("lambda$")) {
                    continue;
                }
                String key = s.refKind(r) + s.refOwner(r) + "." + s.refName(r) + s.refDesc(r);
                if (seen.add(key)) {
                    out.add(new Usage(method, s.refKind(r), s.refLine(r), s.refOwner(r) + "\u0000" + s.refName(r) + "\u0000"
                            + (s.refDesc(r) == null ? "" : s.refDesc(r))));
                }
            }
        }
        return out;
    }

    /** Overriding or implementing methods in sub types. */
    public List<Sym> implementations(Sym method) {
        List<Sym> out = new ArrayList<>();
        for (String sub : allSubtypes(method.owner())) {
            for (Sym t : findTypes(sub)) {
                for (Sym m : members(t)) {
                    if (m.kind() == SymbolKind.METHOD && m.name().equals(method.name()) && m.desc().equals(method.desc())) {
                        out.add(m);
                    }
                }
            }
        }
        return out;
    }

    /** All symbols of one kind (e.g. every string constant), up to {@code limit}. */
    public List<Sym> allOfKind(SymbolKind kind, int limit, boolean includeLibraries) {
        return allOfKind(EnumSet.of(kind), new SearchOptions(limit, includeLibraries), () -> false).symbols();
    }

    /**
     * The first symbols of some kinds.
     *
     * @param total how many there are
     */
    public record Listing(List<Sym> symbols, int total) {
    }

    /** All symbols of some kinds in archive order, up to the limit of {@code opts}, and how many there are. */
    public Listing allOfKind(Set<SymbolKind> kinds, SearchOptions opts, BooleanSupplier cancelled) {
        List<Sym> out = new ArrayList<>();
        int total = 0;
        for (IndexedArchive ia : archives) {
            if (!opts.accepts(ia)) {
                continue;
            }
            if (cancelled.getAsBoolean()) {
                throw new CancellationException("listing cancelled");
            }
            Segment s = ia.segment();
            for (int i = 0; i < s.symbolCount(); i++) {
                if (kinds.contains(s.kind(i)) && (opts.folders().isEmpty() || opts.accepts(ia, s.entryPath(i)))) {
                    total++;
                    if (out.size() < opts.limit()) {
                        out.add(new Sym(ia, i));
                    }
                }
            }
        }
        return new Listing(out, total);
    }
}

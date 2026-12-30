package com.javalens.index.graph;

import com.javalens.index.Flags;
import com.javalens.index.Sym;
import com.javalens.index.SymbolKind;
import com.javalens.index.build.IntList;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * One search for everything that leads to a class, method or field: breadth first and backwards, from
 * the target to its callers, to their callers and so on. Each method is visited once, so circles end
 * by themselves, and the first way found from a method is a shortest one.
 *
 * <p>Lambda bodies, bridge methods, the {@code access$000} of older compilers and the constructors of
 * anonymous classes are passed through: they cost no step and are not shown.
 *
 * <p>{@link #run} is called once, by one thread. {@link #starts} and {@link #trace} can be asked by
 * another one meanwhile; {@link #ways} when it is finished.
 */
public final class CallSearch {
    /** Beside lines: the caller only creates the object, and something outside runs the method later. */
    private static final int CREATES = 3;

    /** How a step leads to the next one. */
    public enum How { CALLS, READS, WRITES, CREATES }

    /**
     * A method on the way.
     *
     * @param id     of this step, for {@link #ways}
     * @param sym    the method; a type for its static initialiser
     * @param line   where it leads to the next step, or 0
     * @param how    how it does that; null for the target
     * @param copies in how many archives its class is
     */
    public record Step(int id, Sym sym, int line, How how, int copies) {
    }

    /**
     * Where chains begin.
     *
     * @param why   what it was recognised by, or null
     * @param steps the length of the shortest way to the target; 0 when it is the target
     */
    public record Start(int id, Sym sym, StartKind kind, String why, int steps) {
    }

    private final CallGraph graph;
    private final boolean libraries;
    private final Sym target;
    private final int targetNode;
    private final boolean ofClass;
    private final int targetClass;
    private final StartingPoints points;

    // ---- one entry for each visited method, in the order they were found
    private final IntList node = new IntList(256);
    /** The entry that this one leads to, on a shortest way. */
    private final IntList next = new IntList(256);
    private final IntList line = new IntList(256);
    private final IntList level = new IntList(256);
    private final BitSet hidden = new BitSet();
    private Positions position;
    /** The first entries are the target: one, or a class and its methods. */
    private int seeds;
    private int visible;
    // ---- one entry for each call between them
    private final IntList edgeFrom = new IntList(256);
    private final IntList edgeTo = new IntList(256);
    private final IntList edgeLine = new IntList(256);

    private final List<Start> starts = new ArrayList<>();
    /** The entries of {@link #starts}. */
    private final BitSet startIds = new BitSet();
    /** The entries nobody calls, also those that are not shown. */
    private final IntList begins = new IntList(16);
    private volatile Ways ways;
    private volatile Seen seen = new Seen(new int[0], new int[0], new int[0], 0, List.of());
    private volatile boolean stopped;

    /** What other threads may look at while the search goes on. The arrays only grow behind {@code size}. */
    private record Seen(int[] node, int[] next, int[] line, int methods, List<Start> starts) {
    }

    /** The calls between the visited methods, by caller. */
    private record Ways(int[] start, int[] to, int[] line) {
    }

    /** Node → entry, in small pages that are only there where something was visited. */
    private static final class Positions {
        private static final int BITS = 8;
        private final int[][] pages;

        private Positions(int nodes) {
            pages = new int[(nodes >>> BITS) + 1][];
        }

        private int get(int node) {
            int[] page = pages[node >>> BITS];
            return page == null ? -1 : page[node & (1 << BITS) - 1] - 1;
        }

        private void put(int node, int at) {
            int[] page = pages[node >>> BITS];
            if (page == null) {
                page = new int[1 << BITS];
                pages[node >>> BITS] = page;
            }
            page[node & (1 << BITS) - 1] = at + 1;
        }
    }

    CallSearch(CallGraph graph, Sym target, boolean libraries) {
        this.graph = graph;
        this.target = target;
        this.libraries = libraries;
        ofClass = target.kind().isType();
        targetNode = graph.node(target);
        if (targetNode < 0 || !ofClass && !target.kind().isMember()) {
            throw new IllegalArgumentException("Not a class, method or field of this workspace: " + target);
        }
        targetClass = graph.classOf(targetNode);
        points = graph.startingPoints();
    }

    // ------------------------------------------------------------------ the search

    /**
     * Searches until everything is found.
     *
     * @param found hears about it after every level: there are more {@link #starts} now
     * @return false when it was stopped; what was found so far stays
     */
    public boolean run(Consumer<CallSearch> found, BooleanSupplier stop) {
        search(false, found, stop);
        if (ofClass && !stopped && visible == 0) {
            search(true, found, stop); // nobody calls it; its constants may be used
        }
        if (!stopped) {
            ways = waysOf();
            circles();
        }
        publish();
        return !stopped;
    }

    private void search(boolean fields, Consumer<CallSearch> found, BooleanSupplier stop) {
        position = new Positions(graph.nodes());
        for (IntList l : List.of(node, next, line, level, edgeFrom, edgeTo, edgeLine, begins)) {
            l.clear();
        }
        hidden.clear();
        startIds.clear();
        starts.clear();
        visible = 0;
        IntList work = new IntList(16);
        work.add(visit(targetNode, -1, 0, 0));
        if (ofClass) {
            for (int m : graph.membersOf(targetClass)) {
                if ((fields || graph.kind(m) != SymbolKind.FIELD) && !isPassedThrough(m)) {
                    work.add(visit(m, -1, 0, 0));
                }
            }
        }
        seeds = node.size();
        visible = 0;
        while (work.size() > 0) {
            IntList later = new IntList(64);
            // What is passed through joins this level, so the list can grow while it is worked on.
            for (int i = 0; i < work.size(); i++) {
                if (stop.getAsBoolean()) {
                    stopped = true;
                    return;
                }
                callersOf(work.get(i), work, later, stop);
            }
            publish();
            found.accept(this);
            work = later;
        }
    }

    private int visit(int n, int to, int ln, int lvl) {
        int at = node.size();
        position.put(n, at);
        node.add(n);
        next.add(to);
        line.add(ln);
        level.add(lvl);
        if (isPassedThrough(n)) {
            hidden.set(at);
        } else {
            visible++;
        }
        return at;
    }

    /** Written by the compiler, or the constructor of an anonymous class: not something to show. */
    private boolean isPassedThrough(int n) {
        SymbolKind k = graph.kind(n);
        if (!k.isMethod()) {
            return false;
        }
        if (Flags.has(graph.flags(n), Flags.HIDDEN)) {
            return true;
        }
        return k == SymbolKind.CONSTRUCTOR && isAnonymous(graph.classOf(n));
    }

    private boolean isAnonymous(int c) {
        int type = graph.typeOf(c);
        return type >= 0 && Flags.has(graph.flags(type), Flags.HIDDEN);
    }

    /** Collects who leads to one method. */
    private final class Callers implements CallGraph.Sink {
        private final int at;
        private final int to;
        private final IntList work;
        private final IntList later;
        private boolean any;
        private int library = -1;

        private Callers(int at, IntList work, IntList later) {
            this.at = at;
            this.to = node.get(at);
            this.work = work;
            this.later = later;
        }

        @Override
        public void caller(int from, int ln) {
            if (from == to) {
                return; // it calls itself
            }
            if (!libraries && graph.isLibrary(from)) {
                library = from;
                return;
            }
            any = true;
            int p = position.get(from);
            if (p < 0) {
                boolean pass = isPassedThrough(from);
                p = visit(from, at, ln, pass ? level.get(at) : level.get(at) + 1);
                (pass ? work : later).add(p);
            }
            edgeFrom.add(p);
            edgeTo.add(at);
            edgeLine.add(ln);
        }
    }

    private void callersOf(int at, IntList work, IntList later, BooleanSupplier stop) {
        Callers found = new Callers(at, work, later);
        int n = node.get(at);
        if (ofClass && at == 0) {
            graph.callersOfInherited(targetClass, found);
            return;
        }
        SymbolKind k = graph.kind(n);
        if (!k.isType()) { // a type stands for its static initialiser, which nobody calls
            graph.callersOf(n, found, stop);
        }
        if (stop.getAsBoolean() || k == SymbolKind.FIELD) {
            return;
        }
        if (!found.any) {
            created(n, found);
        }
        Sym s = graph.sym(n);
        StartingPoints.Reason why = found.any ? hidden.get(at) ? null : points.always(n, s) : points.uncalled(n, s, found.library < 0 ? null : graph.sym(found.library));
        if (why != null) {
            start(at, why);
        }
    }

    /** Something outside runs a method, such as a thread. Then what counts is who creates the object. */
    private void created(int n, Callers found) {
        if (graph.kind(n) != SymbolKind.METHOD || Flags.has(graph.flags(n), Flags.STATIC)) {
            return;
        }
        int c = graph.classOf(n);
        Sym s = graph.sym(n);
        if (c < 0 || points.always(n, s) != null || !isAnonymous(c) && points.overridden(s) == null) {
            return;
        }
        for (int m : graph.membersOf(c)) {
            if (graph.kind(m) == SymbolKind.CONSTRUCTOR) {
                boolean[] called = {false};
                graph.callersOf(m, (from, ln) -> called[0] |= from != m && (libraries || !graph.isLibrary(from)), () -> called[0]);
                if (called[0]) {
                    found.caller(m, CREATES);
                }
            }
        }
    }

    private void start(int at, StartingPoints.Reason why) {
        begins.add(at);
        int shown = at;
        while (hidden.get(shown) && next.get(shown) >= 0) {
            shown = next.get(shown); // nobody calls a bridge method, but Java does
        }
        if (ofClass && level.get(shown) == 0 && why.kind() == StartKind.NONE) {
            return; // one of the many methods of the class that nobody calls
        }
        if (startIds.get(shown)) {
            return;
        }
        startIds.set(shown);
        starts.add(new Start(shown, graph.sym(node.get(shown)), why.kind(), why.why(), level.get(shown)));
    }

    private void publish() {
        seen = new Seen(node.toArray(), next.toArray(), line.toArray(), Math.max(0, visible), List.copyOf(starts));
    }

    // ------------------------------------------------------------------ when it is finished

    private Ways waysOf() {
        int n = node.size();
        int[] start = new int[n + 1];
        for (int i = 0; i < edgeFrom.size(); i++) {
            start[edgeFrom.get(i) + 1]++;
        }
        for (int i = 0; i < n; i++) {
            start[i + 1] += start[i];
        }
        int[] at = Arrays.copyOf(start, n);
        int[] to = new int[edgeFrom.size()];
        int[] ln = new int[to.length];
        for (int i = 0; i < to.length; i++) {
            int p = at[edgeFrom.get(i)]++;
            to[p] = edgeTo.get(i);
            ln[p] = edgeLine.get(i);
        }
        return new Ways(start, to, ln);
    }

    /**
     * Methods that no starting point leads to are only called in a circle. Going from the farthest
     * to the nearest, each one that isn't reached yet leads to the others; of those, the ones that a
     * later one leads to are not needed.
     */
    private void circles() {
        BitSet reached = new BitSet(node.size());
        if (ofClass) {
            for (int i = 0; i < seeds; i++) {
                reach(i, reached); // what only the class itself leads to doesn't come from outside
            }
        }
        for (int i = 0; i < begins.size(); i++) {
            reach(begins.get(i), reached);
        }
        if (reached.cardinality() == node.size()) {
            return;
        }
        BitSet before = (BitSet) reached.clone();
        IntList first = new IntList(8);
        for (int i = node.size() - 1; i >= 0; i--) {
            if (!reached.get(i)) {
                first.add(i);
                reach(i, reached);
            }
        }
        for (int i = first.size() - 1; i >= 0; i--) {
            if (!before.get(first.get(i))) {
                reach(first.get(i), before);
                start(first.get(i), new StartingPoints.Reason(StartKind.CIRCLE, null));
            }
        }
    }

    private void reach(int from, BitSet reached) {
        if (reached.get(from)) {
            return;
        }
        reached.set(from);
        IntList todo = new IntList(16);
        todo.add(from);
        for (int i = 0; i < todo.size(); i++) {
            int at = todo.get(i);
            for (int e = ways.start()[at]; e < ways.start()[at + 1]; e++) {
                int to = ways.to()[e];
                if (!reached.get(to)) {
                    reached.set(to);
                    todo.add(to);
                }
            }
        }
    }

    // ------------------------------------------------------------------ results

    public Sym target() {
        return target;
    }

    /** What was found so far, the nearest first. */
    public List<Start> starts() {
        return seen.starts();
    }

    /** How many methods are on the way so far. */
    public int methods() {
        return seen.methods();
    }

    /** Everything was found, so {@link #ways} can be asked. */
    public boolean isComplete() {
        return ways != null;
    }

    /** A shortest way from a step to the target, with both of them. */
    public List<Step> trace(int from) {
        Seen s = seen;
        List<Step> out = new ArrayList<>();
        for (int at = from; at >= 0 && at < s.node().length; ) {
            int to = s.next()[at];
            int ln = s.line()[at];
            boolean creates = (ln & 3) == CREATES;
            while (to >= 0 && isPassedThrough(s.node()[to])) {
                int over = s.line()[to];
                creates |= (over & 3) == CREATES;
                ln = through(s.node()[to], ln, over);
                to = s.next()[to];
            }
            out.add(step(at, s.node()[at], to < 0 ? -1 : ln, creates));
            at = to;
        }
        return out;
    }

    /** The body of a lambda stands in the method around it, so its lines are the ones to show. */
    private int through(int passed, int before, int own) {
        return graph.sym(passed).name().startsWith("lambda$") ? own : before;
    }

    private Step step(int id, int n, int ln, boolean creates) {
        How how = ln < 0 ? null : creates ? How.CREATES : How.values()[ln & 3];
        return new Step(id, graph.sym(n), ln < 0 ? 0 : ln >> 2, how, graph.copies(graph.classOf(n)));
    }

    /**
     * The steps that can follow a step and lead to the target, the nearest first.
     *
     * @param before the steps before this one; ways that only lead back to them are left out
     * @return for each the next method, with its own shortest way as in {@link #trace}, and the line of this step that leads there
     */
    public List<Way> ways(int from, Collection<Integer> before) {
        Ways w = ways;
        if (w == null) {
            return List.of();
        }
        BitSet avoid = new BitSet();
        before.forEach(avoid::set);
        avoid.set(from);
        List<Way> out = new ArrayList<>();
        BitSet known = new BitSet();
        collect(w, from, 0, false, true, known, avoid, out);
        out.sort((a, b) -> a.steps().size() != b.steps().size() ? Integer.compare(a.steps().size(), b.steps().size()) : Integer.compare(a.line(), b.line()));
        return out;
    }

    /**
     * One way to go on.
     *
     * @param line  where the step before leads to it, or 0
     * @param steps from the next method to the target
     */
    public record Way(int line, How how, List<Step> steps) {
    }

    private void collect(Ways w, int from, int carried, boolean creates, boolean first, BitSet known, BitSet avoid, List<Way> out) {
        for (int e = w.start()[from]; e < w.start()[from + 1]; e++) {
            int to = w.to()[e];
            int ln = first ? w.line()[e] : through(node.get(from), carried, w.line()[e]);
            boolean c = creates || (w.line()[e] & 3) == CREATES;
            if (known.get(to) || avoid.get(to)) {
                continue;
            }
            known.set(to);
            if (hidden.get(to)) {
                collect(w, to, ln, c, false, known, avoid, out);
                continue;
            }
            List<Step> steps = around(w, to, avoid);
            if (steps != null) {
                out.add(new Way(ln >> 2, c ? How.CREATES : How.values()[ln & 3], steps));
            }
        }
    }

    /** A shortest way from a step to the target that doesn't touch some others; null when there is none. */
    private List<Step> around(Ways w, int from, BitSet avoid) {
        boolean free = true;
        for (int at = from; at >= 0 && free; at = next.get(at)) {
            free = !avoid.get(at);
        }
        if (free) {
            return trace(from);
        }
        int[] back = new int[node.size()];
        int[] via = new int[node.size()];
        Arrays.fill(back, -1);
        IntList todo = new IntList(16);
        todo.add(from);
        back[from] = from;
        for (int i = 0; i < todo.size(); i++) {
            int at = todo.get(i);
            if (at < seeds) {
                return walked(at, from, back, via);
            }
            for (int e = w.start()[at]; e < w.start()[at + 1]; e++) {
                int to = w.to()[e];
                if (back[to] < 0 && !avoid.get(to)) {
                    back[to] = at;
                    via[to] = w.line()[e];
                    todo.add(to);
                }
            }
        }
        return null;
    }

    private List<Step> walked(int end, int from, int[] back, int[] via) {
        IntList reversed = new IntList(16);
        for (int at = end; at != from; at = back[at]) {
            reversed.add(at);
        }
        reversed.add(from);
        List<Step> out = new ArrayList<>();
        for (int i = reversed.size() - 1; i >= 0; ) {
            int at = reversed.get(i--);
            if (i < 0) {
                out.add(step(at, node.get(at), -1, false));
                break;
            }
            int ln = via[reversed.get(i)];
            boolean creates = (ln & 3) == CREATES;
            while (i > 0 && hidden.get(reversed.get(i))) {
                int over = via[reversed.get(i - 1)];
                creates |= (over & 3) == CREATES;
                ln = through(node.get(reversed.get(i)), ln, over);
                i--;
            }
            out.add(step(at, node.get(at), ln, creates));
        }
        return out;
    }
}

package com.javalens.ui.common.calltrace;

import com.javalens.core.StackTraces;
import com.javalens.index.Flags;
import com.javalens.index.RefKind;
import com.javalens.index.Signatures;
import com.javalens.index.Sym;
import com.javalens.index.SymbolKind;
import com.javalens.index.Usage;
import com.javalens.index.WorkspaceIndex;
import com.javalens.index.graph.CallSearch;
import com.javalens.index.graph.CallSearch.Start;
import com.javalens.index.graph.CallSearch.Step;
import com.javalens.index.graph.StartKind;
import com.javalens.ui.common.editor.Symbols;
import com.javalens.ui.common.hierarchy.Hierarchy;
import com.javalens.ui.common.hierarchy.Hierarchy.Level;
import com.javalens.ui.common.hierarchy.Hierarchy.Node;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Every chain of calls that leads from a starting point of the program to a class, method or field,
 * and what is called from there on. It reads the code: the chains are the possible ones, and calls
 * by reflection can't be seen.
 *
 * <p>{@link #search}, {@link #others} and {@link #next} are for the background.
 */
public final class CallTrace {
    /** Methods that use a field, to look at for what they call on it. */
    private static final int MOST_USERS = 2_000;

    /** @param libraries false leaves out chains through libraries */
    public record Question(Sym about, boolean libraries) {
    }

    /** Starting points of one kind, the nearest first. */
    public record Group(StartKind kind, List<Start> starts) {
    }

    /**
     * One way from a starting point to the target.
     *
     * @param steps the starting point first, the target last
     * @param own   the first step that is not on the chain this one leaves; 0 when it leaves none
     */
    public record Chain(List<Step> steps, int own) {
        public Step target() {
            return steps.get(steps.size() - 1);
        }

        /** As Java prints it, the target on top. The target itself is only in it when it can run. */
        public String stackTrace() {
            StringBuilder b = new StringBuilder("Call trace to ").append(Symbols.qualified(target().sym())).append('\n');
            for (int i = steps.size() - 1; i >= 0; i--) {
                Step s = steps.get(i);
                if (i < steps.size() - 1 || s.sym().kind().isMethod()) {
                    b.append("\t").append(StackTraces.frame(s.sym(), i == steps.size() - 1 ? s.sym().line() : s.line())).append('\n');
                }
            }
            return b.toString();
        }
    }

    /**
     * What comes after the target.
     *
     * @param title  for example "Calls next"
     * @param none   what to say when there is nothing
     * @param below  gives the calls of each row in turn
     */
    public record Next(String title, String none, Hierarchy below, Level level) {
    }

    private final WorkspaceIndex index;
    private final Question q;
    private volatile CallSearch search;
    private volatile long millis;

    public CallTrace(WorkspaceIndex index, Question q) {
        this.index = index;
        this.q = q;
    }

    /** The same question for an index that was read again, or null when what it is about is gone. */
    public static Question renewed(WorkspaceIndex index, Question q) {
        Sym now = Symbols.again(index, q.about());
        return now == null ? null : new Question(now, q.libraries());
    }

    public Question question() {
        return q;
    }

    // ------------------------------------------------------------------ before the target

    /**
     * Finds the starting points and everything on the way.
     *
     * @param found runs after every level, on this thread; {@link #groups} has more then
     * @return false when it was stopped; what was found stays
     */
    public boolean search(Runnable found, BooleanSupplier stop) {
        long t0 = System.nanoTime();
        CallSearch s = index.callGraph().search(q.about(), q.libraries());
        search = s;
        try {
            return s.run(x -> found.run(), stop);
        } finally {
            millis = (System.nanoTime() - t0) / 1_000_000;
        }
    }

    /** What was found so far, in the order of {@link StartKind}. */
    public List<Group> groups() {
        Map<StartKind, List<Start>> by = new EnumMap<>(StartKind.class);
        for (Start s : starts()) {
            by.computeIfAbsent(s.kind(), k -> new ArrayList<>()).add(s);
        }
        return by.entrySet().stream().map(e -> new Group(e.getKey(), e.getValue())).toList();
    }

    public List<Start> starts() {
        CallSearch s = search;
        return s == null ? List.of() : s.starts();
    }

    /** How many methods are on the way, with the starting points. */
    public int methods() {
        CallSearch s = search;
        return s == null ? 0 : s.methods();
    }

    /** Everything was found, so {@link #others} knows the other ways. */
    public boolean isComplete() {
        CallSearch s = search;
        return s != null && s.isComplete();
    }

    /** How long the search took. */
    public long millis() {
        return millis;
    }

    /** A shortest way from a starting point. */
    public Chain chain(Start s) {
        return new Chain(search.trace(s.id()), 0);
    }

    /** For each step of a chain the other ways from there, the shortest first; none for the steps it shares with the chain it leaves. */
    public List<List<Chain>> others(Chain c, BooleanSupplier stop) {
        List<List<Chain>> all = new ArrayList<>();
        for (int i = 0; i < c.steps().size(); i++) {
            all.add(i < c.own() || i == c.steps().size() - 1 || stop.getAsBoolean() ? List.of() : others(c, i));
        }
        return all;
    }

    private List<Chain> others(Chain c, int at) {
        Set<Integer> before = new HashSet<>();
        c.steps().subList(0, at).forEach(s -> before.add(s.id()));
        Step here = c.steps().get(at);
        int shown = c.steps().get(at + 1).id();
        List<Chain> out = new ArrayList<>();
        for (CallSearch.Way w : search.ways(here.id(), before)) {
            if (w.steps().get(0).id() != shown) {
                List<Step> steps = new ArrayList<>(c.steps().subList(0, at));
                steps.add(new Step(here.id(), here.sym(), w.line(), w.how(), here.copies()));
                steps.addAll(w.steps());
                out.add(new Chain(List.copyOf(steps), at + 1));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ after the target

    /** What a method calls, the methods of a class, or what is called on a field. */
    public Next next(int most, BooleanSupplier stop) {
        Sym s = q.about();
        Hierarchy h = new Hierarchy(index, Hierarchy.Question.of(Hierarchy.Kind.CALLEES, s, q.libraries()));
        String where = q.libraries() ? "" : " outside of libraries";
        if (s.kind().isMethod()) {
            return new Next("Calls next", "Calls nothing" + where, h, h.below(h.top(), most, stop));
        }
        if (s.kind().isType()) {
            List<Sym> own = index.members(s).stream().filter(m -> m.kind().isMethod() && !Flags.has(m.flags(), Flags.HIDDEN)).toList();
            return new Next("Its methods and what they call", "It has no methods", h, new Level(own.stream().limit(most).map(m -> h.row(m, null)).toList(), own.size()));
        }
        return new Next("Called on it", "Nothing is called on it" + where, h, calledOn(s, h, most, stop));
    }

    /**
     * What the methods that use a field call on its type. The class file doesn't say on which
     * object a method is called, so another object of the same type counts too.
     */
    private Level calledOn(Sym field, Hierarchy h, int most, BooleanSupplier stop) {
        String d = field.desc();
        if (field.kind() != SymbolKind.FIELD || d == null || !d.startsWith("L")) {
            return new Level(List.of(), 0);
        }
        Set<String> types = new HashSet<>(index.allSupertypes(d.substring(1, d.length() - 1)));
        types.add(d.substring(1, d.length() - 1));
        types.remove("java/lang/Object");
        record Called(int users, Sym sym, String[] ref) {
        }
        Map<Object, Called> found = new LinkedHashMap<>();
        List<Sym> users = index.usages(field, stop).stream().map(Usage::from).filter(u -> u.kind().isMethod()).distinct().limit(MOST_USERS).toList();
        for (Sym user : users) {
            if (stop.getAsBoolean()) {
                break;
            }
            Set<Object> here = new HashSet<>();
            for (Usage u : index.callees(user)) {
                String[] ref = u.kind() == RefKind.CALL ? u.detail().split("\0", -1) : null;
                if (ref == null || !types.contains(ref[0]) || ref[1].startsWith("<")) {
                    continue;
                }
                Sym s = index.findMember(ref[0], ref[1], ref[2]).orElse(null);
                Object key = s == null ? ref[1] + ref[2] : s;
                if ((q.libraries() || s != null && !s.archive().library()) && here.add(key)) {
                    Called before = found.get(key);
                    found.put(key, new Called(before == null ? 1 : before.users() + 1, s, ref));
                }
            }
        }
        List<Node> nodes = found.values().stream().sorted((a, b) -> Integer.compare(b.users(), a.users())).limit(most)
                .map(c -> c.sym() == null ? h.row(c.ref()[0], c.ref()[1], c.ref()[2]) : h.row(c.sym(), c.users() == 1 ? "in 1 method" : "in " + c.users() + " methods")).toList();
        return new Level(nodes, found.size());
    }

    // ------------------------------------------------------------------ in words

    /** {@code line 52}, {@code creates it in line 31}: how a step leads to the next one. */
    public static String lead(Step s) {
        if (s.how() == null) {
            return null;
        }
        String line = s.line() > 0 ? "line " + s.line() : null;
        return switch (s.how()) {
            case CALLS -> line;
            case READS -> line == null ? "reads it" : "reads it in " + line;
            case WRITES -> line == null ? "writes it" : "writes it in " + line;
            case CREATES -> s.sym().kind() == SymbolKind.CONSTRUCTOR ? "Java or a framework runs it later" : line == null ? "creates the object" : "creates the object in " + line;
        };
    }

    /** The name that stands on the line of a step, to select it there; null when none does. */
    public static String nameOnLine(Chain c, int at) {
        if (at + 1 >= c.steps().size()) {
            return null;
        }
        Sym next = c.steps().get(at + 1).sym();
        if (c.steps().get(at).how() == CallSearch.How.CREATES || next.kind() == SymbolKind.CONSTRUCTOR || next.kind().isType()) {
            String type = Signatures.simpleTypeName(next.owner());
            String own = type.substring(type.lastIndexOf('.') + 1);
            return own.isEmpty() || Character.isDigit(own.charAt(0)) ? null : own;
        }
        return next.name();
    }
}

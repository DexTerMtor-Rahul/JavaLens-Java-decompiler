package com.javalens.ui.common.hierarchy;

import com.javalens.index.RefKind;
import com.javalens.index.Signatures;
import com.javalens.index.Sym;
import com.javalens.index.SymbolKind;
import com.javalens.index.Usage;
import com.javalens.index.WorkspaceIndex;
import com.javalens.ui.common.editor.Symbols;

import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * Reads one level of a hierarchy at a time from the index. All of it is for the background: a
 * class such as Object has tens of thousands of sub types, and callers are looked for in every archive.
 */
public final class Hierarchy {
    public enum Kind {
        TYPE("Type"), CALLERS("Callers"), CALLEES("Callees");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** How much of a type hierarchy. */
    public enum Part {
        FULL("Full"), SUPERTYPES("Supertypes"), SUBTYPES("Subtypes");

        private final String label;

        Part(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /**
     * What the hierarchy is of.
     *
     * @param about     the class or member; null for a type that is in no open archive
     * @param type      internal name of the type, or of the one with the member
     * @param libraries false leaves out what is only in libraries or the JDK
     */
    public record Question(Kind kind, Part part, Sym about, String type, boolean libraries) {
        public static Question of(Kind kind, Sym about, boolean libraries) {
            return new Question(kind, Part.FULL, about, about.owner(), libraries);
        }

        /** The type of a JDK class or of a missing library. */
        public static Question ofType(String type, boolean libraries) {
            return new Question(Kind.TYPE, Part.FULL, null, type, libraries);
        }

        public Question with(Kind k) {
            return new Question(k, part, about, type, libraries);
        }

        public Question with(Part p) {
            return new Question(kind, p, about, type, libraries);
        }

        public Question withLibraries(boolean on) {
            return new Question(kind, part, about, type, on);
        }

        /** Why there is no such hierarchy of this, or null. */
        public String impossible() {
            boolean method = about != null && about.kind().isMethod();
            return switch (kind) {
                case TYPE -> null;
                case CALLERS -> method || about != null && about.kind() == SymbolKind.FIELD ? null
                        : "Only a method or a field has callers. Put the caret on its name and ask again.";
                case CALLEES -> method ? null : "Only a method calls others. Put the caret on its name and ask again.";
            };
        }
    }

    public enum Role { ABOVE, SELF, EXTENDS, IMPLEMENTS, SUBTYPE, CALLER, CALLEE, IMPLEMENTATION }

    /** One row. */
    public static final class Node {
        private final Node parent;
        private final Role role;
        private final Sym sym;
        private final String type;
        private final String name;
        private final String detail;
        private final List<Integer> lines;
        private final boolean recursive;
        private final boolean leaf;
        /** Known from the start, for the types above the one that was asked for. */
        private Node next;

        private Node(Node parent, Role role, Sym sym, String type, String name, String detail, List<Integer> lines, boolean recursive, boolean leaf) {
            this.parent = parent;
            this.role = role;
            this.sym = sym;
            this.type = type;
            this.name = name;
            this.detail = detail;
            this.lines = lines;
            this.recursive = recursive;
            this.leaf = leaf || recursive;
        }

        public Role role() {
            return role;
        }

        /** Null when it is in no open archive. */
        public Sym sym() {
            return sym;
        }

        /** Internal name of the type, or of the one with the method. */
        public String type() {
            return type;
        }

        /** {@code OrderService} or {@code placeOrder(OrderRequest)}. */
        public String name() {
            return name;
        }

        /** Where it is: package and archive, or class and line. */
        public String detail() {
            return detail;
        }

        /** Where a caller calls, as in a stack trace. */
        public List<Integer> lines() {
            return lines;
        }

        /** It is already further up, so it is not shown again and again. */
        public boolean isRecursive() {
            return recursive;
        }

        /** There is nothing below it. */
        public boolean isLeaf() {
            return leaf;
        }

        public boolean isType() {
            return sym == null ? name.indexOf('(') < 0 : sym.kind().isType();
        }

        /** With the package, to copy or to say in full. */
        public String qualified() {
            String owner = Signatures.javaName(type);
            return isType() ? owner : owner + "." + name;
        }

        private boolean isOnTheWayTo(Sym s) {
            for (Node n = this; n != null; n = n.parent) {
                if (s.equals(n.sym)) {
                    return true;
                }
            }
            return false;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /**
     * The first nodes under another one.
     *
     * @param total how many there are
     */
    public record Level(List<Node> nodes, int total) {
        private static final Level NONE = new Level(List.of(), 0);
    }

    private final WorkspaceIndex index;
    private final Question q;

    public Hierarchy(WorkspaceIndex index, Question question) {
        this.index = index;
        this.q = question;
    }

    // ------------------------------------------------------------------ the first level

    /** The same question for an index that was read again, or null when what it is about is gone. */
    public Question renewed() {
        if (q.about() == null) {
            return q;
        }
        Sym now = Symbols.again(index, q.about());
        return now == null ? null : new Question(q.kind(), q.part(), now, q.type(), q.libraries());
    }

    /**
     * A row to begin with that is not {@link #top}.
     *
     * @param how what connects it with the rows around it, or null
     */
    public Node row(Sym method, String how) {
        return method(null, Role.SELF, method, List.of(), how);
    }

    /** The same for a method that is in no open archive. */
    public Node row(String owner, String name, String desc) {
        return outside(null, new String[]{owner, name, desc}, List.of());
    }

    /** The top row. In a full type hierarchy that is the highest type, with the others below it. */
    public Node top() {
        if (q.kind() != Kind.TYPE) {
            return method(null, Role.SELF, q.about(), List.of(), null);
        }
        Sym self = q.about() != null && q.about().kind().isType() ? q.about() : index.findType(q.type()).orElse(null);
        if (q.part() != Part.FULL) {
            return type(null, Role.SELF, q.type(), self);
        }
        List<String> above = new ArrayList<>();
        for (String t = parentOf(q.type()); t != null && !above.contains(t); t = parentOf(t)) {
            above.add(0, t);
        }
        Node top = null;
        Node last = null;
        for (String t : above) {
            Node n = type(last, Role.ABOVE, t, index.findType(t).orElse(null));
            if (last == null) {
                top = n;
            } else {
                last.next = n;
            }
            last = n;
        }
        Node me = type(last, Role.SELF, q.type(), self);
        if (last == null) {
            return me;
        }
        last.next = me;
        return top;
    }

    private String parentOf(String type) {
        return index.supertypesOf(type).stream().filter(s -> s[1].equals("extends")).map(s -> s[0]).findFirst().orElse(null);
    }

    /** "12 subtypes", "3 callers": what the top row leads to. Null when that is no number worth saying. */
    public String summary(Level first) {
        return switch (q.kind()) {
            case CALLERS -> count(first.total(), "caller");
            case CALLEES -> count(first.total(), "callee");
            case TYPE -> {
                if (q.part() == Part.SUPERTYPES) {
                    yield count(index.allSupertypes(q.type()).size(), "supertype");
                }
                yield count((int) index.allSubtypes(q.type()).stream().filter(this::counts).count(), "subtype");
            }
        };
    }

    private static String count(int n, String what) {
        return String.format(java.util.Locale.ENGLISH, "%,d %s", n, n == 1 ? what : what + "s");
    }

    private boolean counts(String type) {
        return q.libraries() || index.findType(type).filter(t -> !t.archive().library()).isPresent();
    }

    // ------------------------------------------------------------------ the levels below

    /** @param most no more than this are described; the rest is only counted */
    public Level below(Node n, int most, BooleanSupplier stop) {
        if (n.leaf) {
            return Level.NONE;
        }
        if (n.next != null) {
            return new Level(List.of(n.next), 1);
        }
        return switch (q.kind()) {
            case TYPE -> types(n, most, stop);
            case CALLERS -> callers(n, most, stop);
            case CALLEES -> callees(n, most, stop);
        };
    }

    // ------------------------------------------------------------------ types

    private Level types(Node n, int most, BooleanSupplier stop) {
        List<Node> out = new ArrayList<>();
        if (q.part() == Part.SUPERTYPES || q.part() == Part.FULL && n.role == Role.SELF) {
            for (String[] s : index.supertypesOf(n.type)) {
                boolean isClass = s[1].equals("extends");
                if (q.part() == Part.SUPERTYPES || !isClass) {
                    out.add(type(n, isClass ? Role.EXTENDS : Role.IMPLEMENTS, s[0], index.findType(s[0]).orElse(null)));
                }
            }
        }
        if (q.part() == Part.SUPERTYPES || n.role == Role.IMPLEMENTS) {
            return new Level(out, out.size());
        }
        List<String> below = index.subtypesOf(n.type).stream().filter(t -> leadsToOwn(t, stop))
                .sorted(Comparator.comparing(Signatures::simpleTypeName, String.CASE_INSENSITIVE_ORDER).thenComparing(t -> t)).toList();
        int total = out.size() + below.size();
        for (String t : below) {
            if (out.size() >= most || stop.getAsBoolean()) {
                break;
            }
            out.add(type(n, Role.SUBTYPE, t, index.findType(t).orElse(null)));
        }
        return new Level(out, total);
    }

    /** Without libraries, one of their types still shows when a type of the application is below it. */
    private boolean leadsToOwn(String type, BooleanSupplier stop) {
        if (counts(type)) {
            return true;
        }
        return !stop.getAsBoolean() && index.allSubtypes(type).stream().anyMatch(this::counts);
    }

    private Node type(Node parent, Role role, String type, Sym s) {
        String where = Signatures.packageName(type);
        String from = s == null ? "not in the open archives" : s.archive().name();
        boolean leaf = switch (role) {
            case ABOVE, SELF -> false;
            // In a full hierarchy an interface is only named; its other sub types are not what was asked for.
            case EXTENDS, IMPLEMENTS -> q.part() != Part.SUPERTYPES || index.supertypesOf(type).isEmpty();
            default -> index.subtypesOf(type).isEmpty();
        };
        return new Node(parent, role, s, type, Signatures.simpleTypeName(type), where.isEmpty() ? from : where + " · " + from, List.of(), false, leaf);
    }

    // ------------------------------------------------------------------ callers

    /**
     * Who calls a method. A call through a type above it counts too, because that is how services are
     * used: {@code repository.save()} runs the {@code save} of the class behind the interface.
     */
    private Level callers(Node n, int most, BooleanSupplier stop) {
        Map<Sym, Caller> found = new LinkedHashMap<>();
        collect(found, index.usages(n.sym, stop), null);
        if (n.sym.kind() == SymbolKind.METHOD) {
            for (Sym above : declaredAbove(n.sym)) {
                if (stop.getAsBoolean()) {
                    break;
                }
                String owner = Signatures.simpleTypeName(above.owner());
                // The index also gives the calls of other classes behind the same interface; those don't come here.
                collect(found, index.usages(above, stop).stream().filter(u -> u.detail().startsWith(owner + ".")).toList(), owner);
            }
        }
        List<Caller> all = found.values().stream().filter(c -> q.libraries() || !c.from.archive().library())
                .sorted(Comparator.comparing((Caller c) -> c.from.archive().library()).thenComparing(c -> c.from.owner()).thenComparing(c -> c.lines.isEmpty() ? 0 : c.lines.get(0)))
                .toList();
        List<Node> out = all.stream().limit(most).map(c -> method(n, Role.CALLER, c.from, c.lines, c.detail())).toList();
        return new Level(out, all.size());
    }

    private static final class Caller {
        private final Sym from;
        private final List<Integer> lines = new ArrayList<>();
        /** "reads" or "writes", for a field. */
        private String how;
        private final String through;

        private Caller(Sym from, String through) {
            this.from = from;
            this.through = through;
        }

        private String detail() {
            String t = through == null ? null : "through " + through;
            return how == null ? t : t == null ? how : how + " " + t;
        }
    }

    private static void collect(Map<Sym, Caller> to, List<Usage> usages, String through) {
        for (Usage u : usages) {
            Caller c = to.computeIfAbsent(u.from(), f -> new Caller(f, through));
            if (u.line() > 0 && !c.lines.contains(u.line())) {
                c.lines.add(u.line());
            }
            String how = u.kind() == RefKind.FIELD_READ ? "reads" : u.kind() == RefKind.FIELD_WRITE ? "writes" : null;
            c.how = c.how == null || c.how.equals(how) ? how : "reads and writes";
        }
        to.values().forEach(c -> c.lines.sort(null));
    }

    /** The methods a method overrides or implements. */
    private List<Sym> declaredAbove(Sym m) {
        List<Sym> out = new ArrayList<>();
        for (String t : index.allSupertypes(m.owner())) {
            index.findType(t).ifPresent(type -> index.members(type).stream()
                    .filter(x -> x.kind() == SymbolKind.METHOD && x.name().equals(m.name()) && x.desc().equals(m.desc())).forEach(out::add));
        }
        return out;
    }

    // ------------------------------------------------------------------ callees

    /** What a method calls, in the order of its lines. A method without code leads to those that implement it. */
    private Level callees(Node n, int most, BooleanSupplier stop) {
        List<Node> out = new ArrayList<>();
        int total = 0;
        List<Usage> calls = index.callees(n.sym).stream().filter(u -> u.kind() == RefKind.CALL).sorted(Comparator.comparingInt(Usage::line)).toList();
        Map<Object, Boolean> seen = new LinkedHashMap<>();
        for (Usage u : calls) {
            String[] ref = u.detail().split("\0", -1);
            if (stop.getAsBoolean()) {
                break;
            }
            if (ref[0].equals("java/lang/Object") && ref[1].equals("<init>") || ref[0].startsWith("[")) {
                continue; // every constructor begins with it; an array's clone is no method of anyone
            }
            Sym s = index.findMember(ref[0], ref[1], ref[2]).orElse(null);
            if (!q.libraries() && (s == null || s.archive().library()) || seen.putIfAbsent(s == null ? u.detail() : s, true) != null) {
                continue;
            }
            total++;
            if (out.size() < most) {
                List<Integer> line = u.line() > 0 ? List.of(u.line()) : List.of();
                out.add(s != null ? method(n, Role.CALLEE, s, line, null) : outside(n, ref, line));
            }
        }
        Sym owner = n.sym.enclosingType();
        if (Modifier.isAbstract(n.sym.flags()) || owner != null && owner.kind() == SymbolKind.INTERFACE) {
            for (Sym s : index.implementations(n.sym)) {
                if (q.libraries() || !s.archive().library()) {
                    total++;
                    if (out.size() < most) {
                        out.add(method(n, Role.IMPLEMENTATION, s, List.of(), "implements it"));
                    }
                }
            }
        }
        return new Level(out, total);
    }

    // ------------------------------------------------------------------ methods

    /** @param how how the row above and this one are connected, or null when that is plain */
    private static Node method(Node parent, Role role, Sym s, List<Integer> lines, String how) {
        boolean type = s.kind().isType();
        List<String> detail = new ArrayList<>();
        detail.add(type ? Signatures.packageName(s.owner()) : Signatures.simpleTypeName(s.owner()));
        if (role == Role.CALLER && !lines.isEmpty()) {
            detail.add(lines.size() == 1 ? "line " + lines.get(0) : "lines " + lines(lines));
        }
        if (how != null) {
            detail.add(how);
        }
        boolean recursive = parent != null && s.kind().isMethod() && parent.isOnTheWayTo(s);
        String name = type ? s.name() : s.kind() == SymbolKind.CONSTRUCTOR ? Signatures.nameWithParams(s).replace("<init>", simple(s.owner())) : Signatures.nameWithParams(s);
        return new Node(parent, role, s, s.owner(), name, String.join(" · ", detail), List.copyOf(lines), recursive,
                role != Role.SELF && !s.kind().isMethod());
    }

    private static String lines(List<Integer> lines) {
        String first = String.join(", ", lines.stream().limit(4).map(String::valueOf).toList());
        return lines.size() > 4 ? first + ", …" : first;
    }

    private static Node outside(Node parent, String[] ref, List<Integer> line) {
        String name = (ref[1].equals("<init>") ? simple(ref[0]) : ref[1]) + "(" + String.join(", ", Signatures.parameterTypes(ref[2])) + ")";
        return new Node(parent, Role.CALLEE, null, ref[0], name, Signatures.simpleTypeName(ref[0]) + " · not in the open archives", line, false, true);
    }

    /** The name in {@code new Inner()}: without the types around it. */
    private static String simple(String type) {
        String n = Signatures.simpleTypeName(type);
        return n.substring(n.lastIndexOf('.') + 1);
    }
}

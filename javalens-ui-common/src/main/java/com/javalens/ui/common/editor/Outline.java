package com.javalens.ui.common.editor;

import com.javalens.index.Sym;
import com.javalens.index.SymbolKind;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The members of a class as a tree: nested types hold their own members. For the Structure panel and File Structure. */
public final class Outline {
    /** How it is shown. */
    public record Options(String filter, boolean byName, boolean fields) {
        public static final Options ALL = new Options("", false, true);
    }

    /** @param match the filter fits it, and not only something in it */
    public record Node(Members.Line member, List<Node> children, boolean match) {
        public Sym sym() {
            return member.sym();
        }
    }

    private static final Comparator<Node> BY_NAME = Comparator.comparing((Node n) -> n.sym().kind().isType() ? 1 : 0)
            .thenComparing(n -> n.sym().name().toLowerCase(Locale.ROOT)).thenComparing(n -> n.member().line());

    private Outline() {
    }

    public static List<Node> of(Members members, Options o) {
        Map<String, Members.Line> types = new LinkedHashMap<>();
        Map<String, List<Members.Line>> inType = new LinkedHashMap<>();
        for (Members.Line m : members.lines()) {
            if (m.sym().kind().isType()) {
                types.put(m.sym().owner(), m);
            }
        }
        List<Members.Line> top = new ArrayList<>();
        for (Members.Line m : members.lines()) {
            String home = m.sym().kind().isType() ? around(m.sym().owner(), types) : m.sym().owner();
            if (home != null && types.containsKey(home)) {
                inType.computeIfAbsent(home, x -> new ArrayList<>()).add(m);
            } else {
                top.add(m); // the class itself, or a member whose class has no line of its own
            }
        }
        return nodes(top, inType, o);
    }

    /** The nearest type around a nested one that is in the text, or null. */
    private static String around(String owner, Map<String, Members.Line> types) {
        for (int cut = owner.lastIndexOf('$'); cut > 0; cut = owner.lastIndexOf('$', cut - 1)) {
            if (types.containsKey(owner.substring(0, cut))) {
                return owner.substring(0, cut);
            }
        }
        return null;
    }

    private static List<Node> nodes(List<Members.Line> lines, Map<String, List<Members.Line>> inType, Options o) {
        String filter = o.filter().strip().toLowerCase(Locale.ROOT);
        List<Node> out = new ArrayList<>();
        for (Members.Line m : lines) {
            Sym s = m.sym();
            boolean field = s.kind() == SymbolKind.FIELD;
            List<Node> below = s.kind().isType() ? nodes(inType.getOrDefault(s.owner(), List.of()), inType, o) : List.of();
            boolean match = filter.isEmpty() || Symbols.signature(s).toLowerCase(Locale.ROOT).contains(filter);
            if ((match || !below.isEmpty()) && (o.fields() || !field)) {
                out.add(new Node(m, below, match && !filter.isEmpty()));
            }
        }
        if (o.byName()) {
            out.sort(BY_NAME);
        }
        return out;
    }
}

package com.javalens.ui.common.editor;

import com.javalens.core.SourceDocument;
import com.javalens.index.Flags;
import com.javalens.index.Signatures;
import com.javalens.index.Sym;
import com.javalens.index.SymbolKind;
import com.javalens.index.WorkspaceIndex;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** The lines over methods in the source: "3 usages · overrides Service · Vineflower". */
public final class UsageHints {
    /** @param line the line of the text, from 1, that it stands over */
    public record Hint(int line, Sym sym, String text) {
    }

    private UsageHints() {
    }

    /** Counts in the index, so it is for the background. Ordered by line; empty when it was stopped. */
    public static List<Hint> find(WorkspaceIndex index, SourceDocument d, Members members, BooleanSupplier stop) {
        List<Hint> out = new ArrayList<>();
        String[] lines = d.lines();
        Map<String, Family> families = new HashMap<>();
        Map<Sym, Integer> counts = index.usageCounts(
                members.lines().stream().map(Members.Line::sym).filter(m -> m.kind().isMethod()).toList(), stop);
        for (Members.Line l : members.lines()) {
            Sym m = l.sym();
            if (stop.getAsBoolean()) {
                return List.of();
            }
            if (m.kind().isMethod()) {
                int n = counts.getOrDefault(m, 0);
                String over = families.computeIfAbsent(m.owner(), o -> new Family(index, o)).of(m);
                out.add(new Hint(first(lines, l.line()), m, (n == 0 ? "no usages" : n == 1 ? "1 usage" : String.format(java.util.Locale.ENGLISH, "%,d usages", n))
                        + (over == null ? "" : " · " + over) + " · " + d.engineName()));
            }
        }
        out.sort(Comparator.comparingInt(Hint::line));
        return stop.getAsBoolean() ? List.of() : out;
    }

    /** Over the annotations of the member, as in an IDE. */
    private static int first(String[] lines, int line) {
        int l = line;
        while (l > 1 && lines[l - 2].strip().startsWith("@")) {
            l--;
        }
        return l;
    }

    /**
     * The methods above and below one class, looked up once: a generated class can have thousands of
     * methods, and each of them asks.
     */
    private static final class Family {
        /** By name and descriptor: what the nearest type above that has it is called. */
        private final Map<String, String> above = new HashMap<>();
        /** By name and descriptor: how many types below have it too. */
        private final Map<String, Integer> below = new HashMap<>();

        Family(WorkspaceIndex index, String owner) {
            for (String name : index.allSupertypes(owner)) {
                index.findType(name).ifPresent(t -> {
                    String text = (t.kind() == SymbolKind.INTERFACE ? "implements " : "overrides ") + Signatures.simpleTypeName(name);
                    for (Sym x : index.members(t)) {
                        above.putIfAbsent(key(x), text);
                    }
                });
            }
            for (String name : index.allSubtypes(owner)) {
                for (Sym t : index.findTypes(name)) {
                    for (Sym x : index.members(t)) {
                        if (x.kind() == SymbolKind.METHOD) {
                            below.merge(key(x), 1, Integer::sum);
                        }
                    }
                }
            }
        }

        private static String key(Sym x) {
            return x.name() + ' ' + x.desc();
        }

        /** "overrides Service", "2 overrides", or null. */
        String of(Sym m) {
            if (m.kind() != SymbolKind.METHOD || Flags.has(m.flags(), Flags.STATIC) || Flags.has(m.flags(), Flags.PRIVATE)) {
                return null;
            }
            String up = above.get(key(m));
            if (up != null) {
                return up;
            }
            int n = below.getOrDefault(key(m), 0);
            return n > 0 ? n + (n == 1 ? " override" : " overrides") : null;
        }
    }
}

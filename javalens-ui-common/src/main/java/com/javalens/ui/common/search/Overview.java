package com.javalens.ui.common.search;

import java.util.ArrayList;
import java.util.List;

/** The All chip: the best results of every kind, with ways to the rest. */
public final class Overview {
    /** Heading over the results of one kind. */
    public record Section(SearchKind kind, String count, List<ResultRow> children) implements ResultRow {
        @Override
        public boolean equals(Object o) {
            return o instanceof Section s && s.kind == kind; // the same heading, whatever is under it now
        }

        @Override
        public int hashCode() {
            return kind.hashCode();
        }
    }

    /** A row that does something: shows all of a kind, or starts a search. */
    public record Action(SearchKind kind, Does does, String text, String detail) implements ResultRow {
    }

    public enum Does { SHOW_ALL, SEARCH, RUNNING, FAILED }

    private Overview() {
    }

    /** @param each most results of one kind */
    public static List<Section> of(SearchSession s, int each) {
        List<Section> out = new ArrayList<>();
        for (SearchKind k : SearchKind.single()) {
            Results r = s.results(k);
            if (r == null || !k.isTyped() && s.isOld(r)) {
                if (k == SearchKind.CODE && offersCode(s)) {
                    out.add(new Section(k, null, List.of(new Action(k, Does.SEARCH, "Search the code", "slow: no word of this text can be in a class file, so every class is decompiled"))));
                }
                continue;
            }
            List<ResultRow> rows = new ArrayList<>(r.tree().root().found().stream().limit(each).toList());
            int all = r.total();
            if (r.error() != null) {
                rows.add(new Action(k, Does.FAILED, r.error(), null));
            } else if (all > rows.size()) {
                rows.add(new Action(k, Does.SHOW_ALL, "Show all " + (r.isAtLeast() ? "of more than " : "") + k.counted(all), null));
            }
            if (r.isRunning() && !k.isTyped()) {
                rows.add(new Action(k, Does.RUNNING, r.progress().isEmpty() ? "Searching…" : "Searching: " + r.progress(), null));
            }
            if (!rows.isEmpty()) {
                out.add(new Section(k, SearchTexts.count(all) + (r.isAtLeast() ? "+" : ""), rows));
            }
        }
        return out;
    }

    /** All doesn't start this search by itself, so there has to be a row for it. */
    private static boolean offersCode(SearchSession s) {
        return Prefixes.of(s.request().text()).kind() == null && s.isSlow();
    }
}

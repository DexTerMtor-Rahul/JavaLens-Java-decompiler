package com.javalens.ui.common.search;

import com.javalens.api.vfs.Archive;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/** Results in groups: archive › class › line, whichever search found them. Only for the UI thread. */
public final class ResultTree {
    /** Which groups there are, and in which order results stand in them. */
    public enum Shape {
        /** Archive › result, the best ones first. For names. */
        RANKED(false, false),
        /** Archive › file › result, files with the best results first. */
        RANKED_FILES(true, false),
        /** Archive › file › line, by name and line. */
        FILES(true, true),
        /** Rule › file › line. */
        RULES(true, true);

        private final boolean files;
        private final boolean sorted;

        Shape(boolean files, boolean sorted) {
            this.files = files;
            this.sorted = sorted;
        }
    }

    private static final Comparator<ResultRow> BY_NAME = Comparator.comparing((ResultRow r) -> sortKey((ResultGroup) r), String.CASE_INSENSITIVE_ORDER);
    /** Declarations, then by line. */
    private static final Comparator<ResultRow> BY_LINE = Comparator.comparing((ResultRow r) -> !((Found) r).isDeclaration())
            .thenComparingInt(r -> ((Found) r).line());

    private static final List<String> RULES = List.copyOf(SecurityRules.ALL.keySet());

    private final Shape shape;
    private final List<Found> all = new ArrayList<>();
    private final Map<Object, ResultGroup> groups = new HashMap<>();
    private final Set<ResultGroup> changed = new LinkedHashSet<>();
    private Predicate<Found> filter = f -> true;
    private ResultGroup root = new ResultGroup(ResultGroup.Kind.ALL, null, "", null, null);
    private int files;

    public ResultTree(Shape shape) {
        this.shape = shape;
    }

    public ResultGroup root() {
        return root;
    }

    /** Everything that was found, also what the filter hides. */
    public List<Found> all() {
        return all;
    }

    /** Results that are shown. */
    public int size() {
        return root.hits;
    }

    /** Classes and files with results that are shown. */
    public int files() {
        return files;
    }

    /** Archives with results that are shown. */
    public int archives() {
        Set<Archive> seen = new HashSet<>();
        all.stream().filter(filter).forEach(f -> seen.add(f.archive().archive()));
        return seen.size();
    }

    /** The groups whose rows or numbers changed since the last call; the outer ones first. */
    public List<ResultGroup> takeChanges() {
        List<ResultGroup> out = new ArrayList<>(changed);
        out.sort(Comparator.comparingInt(ResultTree::depth));
        changed.clear();
        return out;
    }

    private static int depth(ResultGroup g) {
        int d = 0;
        for (ResultGroup p = g.parent(); p != null; p = p.parent()) {
            d++;
        }
        return d;
    }

    // ------------------------------------------------------------------ filling

    void add(Collection<Found> found) {
        for (Found f : found) {
            all.add(f);
            if (filter.test(f)) {
                place(f);
            }
        }
    }

    private void place(Found f) {
        ResultGroup g = groupOf(f);
        insert(g, f, shape.sorted || shape.files ? BY_LINE : null);
        for (ResultGroup p = g; p != null; p = p.parent()) {
            p.hits++;
            changed.add(p);
        }
    }

    private ResultGroup groupOf(Found f) {
        Archive a = f.archive().archive();
        ResultGroup top;
        if (shape == Shape.RULES) {
            top = group(root, ResultGroup.Kind.RULE, f.rule(), f.rule(), null, null);
        } else {
            top = group(root, ResultGroup.Kind.ARCHIVE, a, f.archive().name(), a.parent() == null ? null : a.outermost().name(), f);
        }
        if (!shape.files) {
            return top;
        }
        String file = f.outer() != null ? f.outer() : f.path();
        String folder = file.substring(0, Math.max(0, file.lastIndexOf('/')));
        String where = f.outer() != null ? folder.replace('/', '.') : folder;
        String detail = shape == Shape.RULES ? where + (where.isEmpty() ? "" : " · ") + f.archive().name() : where;
        return group(top, ResultGroup.Kind.FILE, new FileKey(top, a, file), file.substring(file.lastIndexOf('/') + 1), detail, f);
    }

    /** The same class can be in several archives, and break several rules. */
    private record FileKey(ResultGroup in, Archive archive, String file) {
        @Override
        public boolean equals(Object o) {
            return o instanceof FileKey k && k.in == in && k.archive == archive && k.file.equals(file);
        }

        @Override
        public int hashCode() {
            return 31 * (31 * System.identityHashCode(in) + System.identityHashCode(archive)) + file.hashCode();
        }
    }

    private ResultGroup group(ResultGroup parent, ResultGroup.Kind kind, Object key, String label, String detail, Found first) {
        ResultGroup g = groups.get(key);
        if (g == null) {
            g = new ResultGroup(kind, parent, label, detail, first);
            groups.put(key, g);
            insert(parent, g, shape.sorted ? BY_NAME : null);
            if (kind == ResultGroup.Kind.FILE) {
                files++;
            }
        }
        return g;
    }

    private static String sortKey(ResultGroup g) {
        return switch (g.kind()) {
            case RULE -> String.format("%03d", RULES.indexOf(g.label()));
            case ARCHIVE -> g.archive().archive().location(); // behind the one it is in
            default -> g.label() + "\0" + g.detail();
        };
    }

    private static void insert(ResultGroup g, ResultRow r, Comparator<ResultRow> order) {
        List<ResultRow> in = g.children;
        int at = in.size();
        if (order != null && !in.isEmpty() && order.compare(in.get(at - 1), r) > 0) {
            int low = 0;
            while (low < at) {
                int mid = (low + at) >>> 1;
                if (order.compare(in.get(mid), r) <= 0) {
                    low = mid + 1;
                } else {
                    at = mid;
                }
            }
        }
        in.add(at, r);
    }

    // ------------------------------------------------------------------ less of it

    /** Shows only some of the results. The root is another one after this. */
    public void setFilter(Predicate<Found> f) {
        filter = f;
        root = new ResultGroup(ResultGroup.Kind.ALL, null, "", null, null);
        groups.clear();
        changed.clear();
        files = 0;
        all.stream().filter(filter).forEach(this::place);
    }

    /** Takes results out of the list; nothing happens to the files. */
    public void remove(List<? extends ResultRow> rows) {
        Set<Found> gone = new HashSet<>();
        for (ResultRow r : rows) {
            if (r instanceof ResultGroup g) {
                gone.addAll(g.found());
            } else if (r instanceof Found f) {
                gone.add(f);
            }
        }
        all.removeAll(gone);
        for (Found f : gone) {
            take(f, root);
        }
    }

    private boolean take(Found f, ResultGroup from) {
        boolean here = from.children.remove(f);
        for (int i = 0; i < from.children.size() && !here; i++) {
            if (from.children.get(i) instanceof ResultGroup g && take(f, g)) {
                here = true;
                if (g.hits == 0) {
                    from.children.remove(i);
                    groups.values().remove(g);
                    changed.remove(g);
                    files -= g.kind() == ResultGroup.Kind.FILE ? 1 : 0;
                }
            }
        }
        if (here) {
            from.hits--;
            changed.add(from);
        }
        return here;
    }
}

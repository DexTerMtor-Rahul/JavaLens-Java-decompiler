package com.javalens.fx.features.search;

import com.javalens.ui.common.search.Found;
import com.javalens.ui.common.search.Overview;
import com.javalens.ui.common.search.ResultGroup;
import com.javalens.ui.common.search.ResultRow;
import com.javalens.ui.common.search.Results;
import javafx.scene.control.TreeItem;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * The rows of the tree for some results, kept in step with them while they come in. Rows that stay
 * keep their place, their selection and whether they are unfolded.
 */
final class ResultItems {
    /** So many files are unfolded as they come; the rest shows its numbers first. */
    private static final int UNFOLDED = 50;

    final TreeItem<ResultRow> root = new TreeItem<>();
    private final Map<ResultGroup, TreeItem<ResultRow>> groups = new IdentityHashMap<>();
    private ResultGroup top;
    private int unfolded;
    /** What was selected when other results took the place of these, or null. */
    TreeItem<ResultRow> chosen;

    /** Brings the rows up to date with one search. */
    void show(Results r) {
        if (r.tree().root() != top) { // new, or filtered in another way
            top = r.tree().root();
            groups.clear();
            unfolded = 0;
            root.getChildren().clear();
            r.tree().takeChanges();
            groups.put(top, root);
            fill(root, top);
            return;
        }
        for (ResultGroup g : r.tree().takeChanges()) {
            TreeItem<ResultRow> i = groups.get(g);
            if (i != null) {
                fill(i, g);
            }
        }
    }

    private void fill(TreeItem<ResultRow> at, ResultGroup g) {
        sync(at.getChildren(), g.children(), this::item);
    }

    private TreeItem<ResultRow> item(ResultRow r) {
        TreeItem<ResultRow> i = new TreeItem<>(r);
        if (r instanceof ResultGroup g) {
            groups.put(g, i);
            fill(i, g);
            i.setExpanded(switch (g.kind()) {
                case RULE -> false; // the rules and their numbers are the overview
                case FILE -> unfolded++ < UNFOLDED;
                default -> true;
            });
        }
        return i;
    }

    /** Brings the rows up to date with the best results of every kind. */
    void show(List<Overview.Section> sections) {
        sync(root.getChildren(), sections, r -> {
            TreeItem<ResultRow> i = new TreeItem<>(r);
            i.setExpanded(true);
            return i;
        });
        for (int n = 0; n < sections.size(); n++) {
            TreeItem<ResultRow> i = root.getChildren().get(n);
            i.setValue(sections.get(n)); // equal, but with another number
            sync(i.getChildren(), sections.get(n).children(), TreeItem::new);
        }
    }

    /** Makes the items show {@code rows}; those that are in both stay the same items. */
    static void sync(List<TreeItem<ResultRow>> items, List<? extends ResultRow> rows, Function<ResultRow, TreeItem<ResultRow>> make) {
        if (!items.isEmpty()) {
            Set<ResultRow> wanted = new HashSet<>(rows);
            if (items.size() > rows.size() || !items.stream().allMatch(i -> wanted.contains(i.getValue()))) {
                items.removeIf(i -> !wanted.contains(i.getValue()));
            }
        }
        int at = 0;
        int next = 0;
        while (next < rows.size()) {
            if (at < items.size() && items.get(at).getValue().equals(rows.get(next))) {
                at++;
                next++;
                continue;
            }
            List<TreeItem<ResultRow>> run = new ArrayList<>();
            ResultRow until = at < items.size() ? items.get(at).getValue() : null;
            while (next < rows.size() && !rows.get(next).equals(until)) {
                run.add(make.apply(rows.get(next++)));
            }
            if (until != null && next == rows.size()) { // in another order now: nothing can stay
                items.clear();
                items.addAll(rows.stream().map(make).toList());
                return;
            }
            items.addAll(at, run);
            at += run.size();
        }
    }

    /** The first thing found, as it is shown; null when there is none. */
    TreeItem<ResultRow> first() {
        return first(root);
    }

    private static TreeItem<ResultRow> first(TreeItem<ResultRow> in) {
        for (TreeItem<ResultRow> i : in.getChildren()) {
            TreeItem<ResultRow> f = i.getValue() instanceof Found ? i : first(i);
            if (f != null) {
                return f;
            }
        }
        return null;
    }

    static void unfold(TreeItem<ResultRow> i, boolean on) {
        i.getChildren().forEach(c -> unfold(c, on));
        if (!i.isLeaf()) {
            i.setExpanded(on || i.getParent() == null);
        }
    }
}

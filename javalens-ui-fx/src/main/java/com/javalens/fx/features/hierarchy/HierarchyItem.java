package com.javalens.fx.features.hierarchy;

import com.javalens.ui.common.hierarchy.Hierarchy;
import com.javalens.ui.common.hierarchy.Hierarchy.Node;
import javafx.collections.ObservableList;
import javafx.scene.control.TreeItem;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** A row that asks for the ones below it when it is unfolded for the first time. */
final class HierarchyItem extends TreeItem<HierarchyItem.Row> {
    /**
     * A type or method, or a note.
     *
     * @param node null for a note
     * @param more a note that brings the rest when it is opened
     */
    record Row(Node node, String note, boolean more) {
    }

    private final Consumer<HierarchyItem> read;
    private final boolean leaf;
    /** Everything below that is known. The filter shows a part of it. */
    private List<HierarchyItem> all = List.of();
    private boolean asked;
    private boolean ready;
    /** How many rows are shown at most; the user can ask for more. */
    int most;

    HierarchyItem(Node node, int most, Consumer<HierarchyItem> read) {
        super(new Row(node, null, false));
        this.read = read;
        this.most = most;
        leaf = node.isLeaf();
        expandedProperty().addListener((o, was, now) -> {
            if (now) {
                ask();
            }
        });
    }

    private HierarchyItem(String note, boolean more) {
        super(new Row(null, note, more));
        read = i -> { };
        leaf = true;
        ready = true;
    }

    private void ask() {
        if (!asked && !leaf) {
            asked = true;
            note("Loading…");
            read.accept(this);
        }
    }

    /** Reads again with the present {@link #most}. */
    void again() {
        asked = false;
        ask();
    }

    Node node() {
        return getValue().node();
    }

    /** What is below it was read. */
    boolean isReady() {
        return ready || leaf;
    }

    List<HierarchyItem> all() {
        return all;
    }

    @Override
    public boolean isLeaf() {
        return leaf;
    }

    void fill(Hierarchy.Level level, String none) {
        List<HierarchyItem> below = new ArrayList<>();
        level.nodes().forEach(n -> below.add(new HierarchyItem(n, most, read)));
        if (below.isEmpty()) {
            below.add(new HierarchyItem(none, false));
        } else if (level.total() > below.size()) {
            below.add(new HierarchyItem(String.format(java.util.Locale.ENGLISH, "First %,d of %,d shown. Show more", below.size(), level.total()), true));
        }
        set(below);
    }

    void note(String text) {
        set(List.of(new HierarchyItem(text, false)));
        ready = false;
    }

    private void set(List<HierarchyItem> below) {
        all = below;
        ready = true;
        super.getChildren().setAll(below);
    }

    /** Shows only rows that match, what leads to them and what is below them. True when this one stays. */
    boolean filter(Predicate<Node> matches) {
        boolean self = matches == null || node() == null || matches.test(node());
        List<HierarchyItem> stay = new ArrayList<>();
        for (HierarchyItem i : all) {
            // A note says something about all the rows here, so alone it is no reason to show them.
            if (i.node() == null ? self : i.filter(self ? null : matches)) {
                stay.add(i);
            }
        }
        ObservableList<TreeItem<Row>> now = super.getChildren();
        if (!now.equals(stay)) {
            now.setAll(stay);
        }
        if (!self && !stay.isEmpty()) {
            setExpanded(true);
        }
        return self || !stay.isEmpty();
    }
}

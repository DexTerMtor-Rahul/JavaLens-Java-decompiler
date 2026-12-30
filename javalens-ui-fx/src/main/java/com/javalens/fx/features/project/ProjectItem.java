package com.javalens.fx.features.project;

import com.javalens.ui.common.project.ProjectNode;
import com.javalens.ui.common.project.ProjectNode.NoteNode;
import com.javalens.ui.common.project.ProjectTree;
import javafx.collections.ObservableList;
import javafx.scene.control.TreeItem;

import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;

/**
 * A row of the project tree that reads its children when it is first unfolded. Archives inside
 * archives are read in the background; until then a note stands in their place.
 */
final class ProjectItem extends TreeItem<ProjectNode> {
    private final ProjectTree tree;
    private final Consumer<ProjectItem> readLater;
    private final boolean leaf;
    private boolean asked;
    private boolean ready;

    /** @param readLater reads the children of a slow item in the background and gives them to {@link #fill} */
    ProjectItem(ProjectNode node, ProjectTree tree, Consumer<ProjectItem> readLater) {
        super(node);
        this.tree = tree;
        this.readLater = readLater;
        this.leaf = !tree.hasChildren(node);
    }

    @Override
    public boolean isLeaf() {
        return leaf;
    }

    @Override
    public ObservableList<TreeItem<ProjectNode>> getChildren() {
        ObservableList<TreeItem<ProjectNode>> now = super.getChildren();
        if (!asked && !leaf) {
            asked = true;
            if (tree.isSlow(getValue())) {
                now.setAll(List.of(note("Reading…")));
                readLater.accept(this);
            } else {
                try {
                    fill(tree.children(getValue()));
                } catch (IOException e) {
                    fail(e.getMessage());
                }
            }
        }
        return now;
    }

    void fill(List<ProjectNode> nodes) {
        ready = true;
        super.getChildren().setAll(nodes.isEmpty() ? List.of(note("Empty"))
                : nodes.stream().map(n -> (TreeItem<ProjectNode>) new ProjectItem(n, tree, readLater)).toList());
    }

    void fail(String reason) {
        ready = true;
        super.getChildren().setAll(List.of(note("Can't be read: " + reason)));
    }

    private ProjectItem note(String text) {
        return new ProjectItem(new NoteNode(text), tree, readLater);
    }

    /** False while the children are being read. */
    boolean isReady() {
        getChildren();
        return ready || leaf;
    }
}

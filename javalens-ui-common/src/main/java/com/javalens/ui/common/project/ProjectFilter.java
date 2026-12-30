package com.javalens.ui.common.project;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.Entry;
import com.javalens.api.vfs.EntryKind;
import com.javalens.core.JavaLens;
import com.javalens.index.IndexedArchive;
import com.javalens.ui.common.project.ProjectNode.ArchiveNode;
import com.javalens.ui.common.project.ProjectNode.FileNode;
import com.javalens.ui.common.project.ProjectNode.FolderNode;
import com.javalens.ui.common.project.ProjectNode.GroupNode;
import com.javalens.ui.common.project.ProjectNode.JdkNode;
import com.javalens.ui.common.project.ProjectNode.PackageNode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Narrows the project tree to names that contain a text, wherever they are: also in archives inside
 * archives that nobody has unfolded yet. A folder or archive that matches keeps everything in it.
 * With a dot or a slash in the text the whole path is compared, so {@code pmts.queue} finds a package.
 */
public final class ProjectFilter {
    /** More than this helps nobody; the count then says so. */
    static final int LIMIT = 10_000;

    private final String text;
    /** Matches and the folders above them. */
    private final Set<Entry> kept = identity();
    /** Folders that directly hold a match. */
    private final Set<Entry> holders = identity();
    /** Folders and archives that match themselves. */
    private final Set<Entry> whole = identity();
    private final Set<Archive> archives = identity();
    private final Set<Archive> wholeArchives = identity();
    private int matches;

    private ProjectFilter(String text) {
        this.text = text;
    }

    private static <T> Set<T> identity() {
        return Collections.newSetFromMap(new IdentityHashMap<>());
    }

    /**
     * Finds the matches. Looks at every file of every open archive, so call it in the background.
     *
     * @param packages the tree is in the Packages layout, which leaves inner classes out
     * @return null when it was stopped
     */
    public static ProjectFilter find(JavaLens lens, String text, boolean packages, BooleanSupplier stopped) {
        ProjectFilter f = new ProjectFilter(text.strip().toLowerCase(Locale.ROOT));
        boolean path = f.text.indexOf('.') >= 0 || f.text.indexOf('/') >= 0;
        String dotted = f.text.replace('/', '.');
        for (Archive root : lens.workspace().roots()) {
            if (contains(root.name(), f.text)) {
                f.archives.add(root);
                f.wholeArchives.add(root);
                f.matches++;
            }
            for (Archive a : knownIn(root, lens)) {
                for (Entry e : a.allEntries()) {
                    if (stopped.getAsBoolean()) {
                        return null;
                    }
                    boolean hit = contains(e.name(), f.text) || path && contains(e.path().replace('/', '.'), dotted);
                    if (hit && !(packages && ProjectTree.isInner(e))) {
                        f.keep(e);
                        if (++f.matches > LIMIT) {
                            return f;
                        }
                    }
                }
            }
        }
        return f;
    }

    /** An opened archive and those inside it that are indexed so far. */
    private static List<Archive> knownIn(Archive root, JavaLens lens) {
        List<Archive> all = new ArrayList<>(List.of(root));
        for (IndexedArchive ia : lens.workspace().index().archives()) {
            if (ia.archive() != root && ia.within(root)) {
                all.add(ia.archive());
            }
        }
        return all;
    }

    /** Without making a lower-case copy of every name in the workspace. */
    private static boolean contains(String name, String lower) {
        for (int i = 0; i <= name.length() - lower.length(); i++) {
            if (name.regionMatches(true, i, lower, 0, lower.length())) {
                return true;
            }
        }
        return false;
    }

    private void keep(Entry e) {
        if (e.isDirectory() || e.kind() == EntryKind.ARCHIVE) {
            whole.add(e);
        }
        if (e.parent() != null) {
            holders.add(e.parent());
        }
        keepWay(e);
        for (Archive a = e.archive(); a != null && archives.add(a); a = a.parent()) {
            if (a.entryInParent() != null) {
                keepWay(a.entryInParent());
            }
        }
    }

    private void keepWay(Entry e) {
        Entry p = e;
        while (p != null && kept.add(p)) {
            p = p.parent();
        }
    }

    // ------------------------------------------------------------------ what the tree asks

    public String text() {
        return text;
    }

    /** Number of files, folders and archives that match, at most {@link #LIMIT}. */
    public int matches() {
        return Math.min(matches, LIMIT);
    }

    /** True when there are more matches than were looked for. */
    public boolean isCut() {
        return matches > LIMIT;
    }

    /** True when a node matches, holds a match, or is inside something that matches. */
    public boolean shows(ProjectNode n) {
        if (n instanceof ArchiveNode a) {
            return archives.contains(a.archive());
        }
        if (n instanceof JdkNode) {
            return false;
        }
        if (n instanceof PackageNode p) {
            return p.dirs().stream().anyMatch(d -> holders.contains(d) || isInWhole(d));
        }
        Entry e = entry(n);
        return e == null || kept.contains(e) || isInWhole(e);
    }

    /** True when a node should be unfolded, because a match is further down and not the node itself. */
    public boolean leadsDown(ProjectNode n) {
        if (n instanceof ArchiveNode a) {
            return archives.contains(a.archive());
        }
        if (n instanceof PackageNode p) {
            return p.dirs().stream().anyMatch(holders::contains);
        }
        Entry e = entry(n);
        return e != null && kept.contains(e) && !whole.contains(e);
    }

    private static Entry entry(ProjectNode n) {
        return n instanceof GroupNode g ? g.dir() : n instanceof FolderNode d ? d.dir() : n instanceof FileNode f ? f.entry() : null;
    }

    private boolean isInWhole(Entry e) {
        for (Entry at = e; at != null; at = at.archive().entryInParent()) {
            if (wholeArchives.contains(at.archive())) {
                return true;
            }
            for (Entry p = at; p != null; p = p.parent()) {
                if (whole.contains(p)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Where the text is in a name, or -1. */
    public int positionIn(String name) {
        return name.toLowerCase(Locale.ROOT).indexOf(text);
    }
}

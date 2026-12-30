package com.javalens.ui.common.project;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.ArchiveFormat;
import com.javalens.api.vfs.Entry;
import com.javalens.api.vfs.EntryKind;
import com.javalens.core.JavaLens;
import com.javalens.index.Sym;
import com.javalens.ui.common.icons.Glyph;
import com.javalens.ui.common.project.ProjectNode.ArchiveNode;
import com.javalens.ui.common.project.ProjectNode.FileNode;
import com.javalens.ui.common.project.ProjectNode.FolderNode;
import com.javalens.ui.common.project.ProjectNode.GroupNode;
import com.javalens.ui.common.project.ProjectNode.JdkNode;
import com.javalens.ui.common.project.ProjectNode.NoteNode;
import com.javalens.ui.common.project.ProjectNode.PackageNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * What the project tree shows, level by level. The Folders layout (the default) is JD-GUI's: the
 * real folders, chains of single folders joined to {@code com.ofss.pmts}, every class file with its
 * extension. The Packages layout shows class roots such as {@code WEB-INF/classes} as a flat list of
 * packages and library folders as "12 JARs".
 *
 * <p>All methods may be called from any thread. {@link #children} of a node for which
 * {@link #isSlow} is true reads from disk, so a UI must not call it on its own thread.
 */
public final class ProjectTree {
    private static final Set<String> LIB_DIRS = Set.of("WEB-INF/lib", "BOOT-INF/lib", "lib", "libs", "APP-INF/lib", "repository");
    private static final Set<String> NOT_PACKAGES = Set.of("META-INF", "WEB-INF", "BOOT-INF");
    private static final String VERSIONS = "META-INF/versions";
    /** JD-GUI's order: folders first, then names with capitals before small letters (ACKProcessor before AbstractX). */
    private static final Comparator<Entry> JDGUI_ORDER = Comparator.comparing((Entry e) -> e.isDirectory() ? 0 : 1).thenComparing(Entry::name);

    private final JavaLens lens;
    private volatile boolean packages;

    public ProjectTree(JavaLens lens) {
        this.lens = lens;
        this.packages = "packages".equals(lens.settings().projectView);
    }

    public boolean packages() {
        return packages;
    }

    /** Switches the layout and remembers it. The tree has to be read again afterwards. */
    public void setPackages(boolean on) {
        packages = on;
        lens.settings().projectView = on ? "packages" : "folders";
        lens.saveSettings();
    }

    // ------------------------------------------------------------------ levels

    public List<ProjectNode> roots() {
        List<ProjectNode> out = new ArrayList<>();
        for (Archive a : lens.workspace().roots()) {
            out.add(new ArchiveNode(a));
        }
        if (lens.settings().showJdkRuntime && !out.isEmpty()) {
            out.add(new JdkNode());
        }
        return out;
    }

    public boolean hasChildren(ProjectNode n) {
        return !(n instanceof NoteNode) && (!(n instanceof FileNode) || isSlow(n));
    }

    /** True when the children have to be read from disk first: an archive inside another, or the JDK. */
    public boolean isSlow(ProjectNode n) {
        return n instanceof JdkNode || n instanceof FileNode f && f.entry().kind() == EntryKind.ARCHIVE;
    }

    public List<ProjectNode> children(ProjectNode n) throws IOException {
        if (n instanceof ArchiveNode a) {
            return ofArchive(a.archive());
        }
        if (n instanceof JdkNode) {
            return ofArchive(lens.workspace().jdk());
        }
        if (n instanceof FileNode f && isSlow(n)) {
            return ofArchive(f.entry().archive().openNested(f.entry()));
        }
        if (n instanceof GroupNode g) {
            return g.classRoot() ? packagesOf(g.archive(), g.dir().children()) : entries(g.dir().children());
        }
        if (n instanceof FolderNode d) {
            return entries(d.dir().children());
        }
        return n instanceof PackageNode p ? ofPackage(p) : List.of();
    }

    private List<ProjectNode> ofPackage(PackageNode p) {
        List<Entry> files = new ArrayList<>();
        for (Entry dir : p.dirs()) {
            for (Entry c : dir.children()) {
                if (!c.isDirectory() && !isInner(c)) {
                    files.add(c);
                }
            }
        }
        files.sort(Comparator.comparing((Entry e) -> e.kind() == EntryKind.CLASS ? 0 : 1)
                .thenComparing(Entry::name, String.CASE_INSENSITIVE_ORDER));
        return files.stream().map(this::node).toList();
    }

    static boolean isInner(Entry e) {
        return e.kind() == EntryKind.CLASS && e.name().contains("$");
    }

    private List<ProjectNode> ofArchive(Archive a) {
        if (!packages || a.format() == ArchiveFormat.JRT) {
            return entries(a.root().children());
        }
        List<ProjectNode> out = new ArrayList<>();
        // Class roots and library folders get their own nodes; the folders above them are left out.
        Map<String, Entry> special = new LinkedHashMap<>();
        for (String r : a.classRoots()) {
            if (!r.isEmpty()) {
                a.find(r).ifPresent(e -> special.put(e.path(), e));
            }
        }
        for (String lib : LIB_DIRS) {
            a.find(lib).filter(Entry::isDirectory).ifPresent(e -> special.put(e.path(), e));
        }
        for (Entry e : special.values()) {
            boolean classRoot = a.classRoots().contains(e.path() + "/");
            long jars = jars(e);
            out.add(new GroupNode(a, e, e.path(), classRoot || jars == 0 ? "" : jars == 1 ? "1 JAR" : jars + " JARs", classRoot));
        }
        List<Entry> rest = new ArrayList<>();
        liftOut(a.root(), special.keySet(), rest);
        out.addAll(a.classRoots().contains("") ? packagesOf(a, rest) : entries(rest));
        return out;
    }

    private static long jars(Entry dir) {
        return dir.children().stream().filter(c -> c.kind() == EntryKind.ARCHIVE).count();
    }

    /** Children of a folder, with the content of folders above special ones moved up to this level. */
    private static void liftOut(Entry dir, Set<String> special, List<Entry> out) {
        for (Entry c : dir.children()) {
            if (special.contains(c.path())) {
                continue;
            }
            if (c.isDirectory() && special.stream().anyMatch(s -> s.startsWith(c.path() + "/"))) {
                liftOut(c, special, out);
            } else {
                out.add(c);
            }
        }
    }

    /** Packages below a class root as a flat list, then folders without classes, then files. */
    private List<ProjectNode> packagesOf(Archive a, List<Entry> topLevel) {
        TreeMap<String, List<Entry>> found = new TreeMap<>();
        List<Entry> plain = new ArrayList<>();
        List<Entry> files = new ArrayList<>();
        for (Entry c : topLevel) {
            if (!c.isDirectory()) {
                files.add(c);
            } else if (c.name().equals("META-INF") || !leadsToClasses(c)) {
                plain.add(c);
            } else {
                collectPackages(c, c.name(), found);
            }
        }
        List<ProjectNode> out = new ArrayList<>();
        found.forEach((name, dirs) -> out.add(new PackageNode(a, name, dirs)));
        out.addAll(entries(plain));
        out.addAll(entries(files));
        return out;
    }

    private static boolean leadsToClasses(Entry dir) {
        for (Entry c : dir.children()) {
            if (c.kind() == EntryKind.CLASS || c.isDirectory() && leadsToClasses(c)) {
                return true;
            }
        }
        return false;
    }

    private static void collectPackages(Entry dir, String name, Map<String, List<Entry>> out) {
        if (dir.children().stream().anyMatch(c -> !c.isDirectory())) {
            out.computeIfAbsent(name, k -> new ArrayList<>()).add(dir);
        }
        for (Entry c : dir.children()) {
            if (c.isDirectory()) {
                collectPackages(c, name + "." + c.name(), out);
            }
        }
    }

    private List<ProjectNode> entries(List<Entry> list) {
        List<Entry> sorted = new ArrayList<>(list);
        if (packages) {
            sorted.removeIf(ProjectTree::isInner);
        } else {
            sorted.sort(JDGUI_ORDER);
        }
        return sorted.stream().map(this::node).toList();
    }

    private ProjectNode node(Entry e) {
        if (!e.isDirectory()) {
            return new FileNode(e, null);
        }
        if (!packages && e.path().equals(VERSIONS)) {
            return new FolderNode(e.archive(), e, "versions", "multi-release", false);
        }
        if (!packages && e.path().startsWith(VERSIONS + "/") && e.name().chars().allMatch(Character::isDigit)
                && e.path().indexOf('/', VERSIONS.length() + 1) < 0) {
            // Classes that Java N and later use instead of the ones above.
            return new FolderNode(e.archive(), e, "Java " + e.name(), "used on Java " + e.name() + "+", false);
        }
        boolean isPackage = !packages && !NOT_PACKAGES.contains(e.name()) && leadsToClasses(e);
        Entry cur = e;
        StringBuilder label = new StringBuilder(e.name());
        while (cur.children().size() == 1 && cur.children().get(0).isDirectory()) {
            cur = cur.children().get(0);
            label.append(isPackage ? '.' : '/').append(cur.name());
        }
        if (!packages) {
            return new FolderNode(e.archive(), cur, label.toString(), "", isPackage);
        }
        Entry only = cur.children().size() == 1 ? cur.children().get(0) : null;
        if (only != null && only.kind() != EntryKind.CLASS) {
            return new FileNode(only, label + "/" + only.name()); // META-INF/application.xml
        }
        long jars = jars(cur);
        return new FolderNode(e.archive(), cur, label.toString(), jars > 1 ? jars + " JARs" : "", false);
    }

    // ------------------------------------------------------------------ the way to a file

    /** The archives a file is in, outermost first. */
    public static List<Archive> chain(Entry e) {
        List<Archive> chain = new ArrayList<>();
        for (Archive a = e.archive(); a != null; a = a.parent()) {
            chain.add(a);
        }
        Collections.reverse(chain);
        return chain;
    }

    /**
     * True when a node is a file or is on the way to it.
     *
     * @param chain {@link #chain} of the file
     */
    public boolean leadsTo(ProjectNode n, Entry target, List<Archive> chain) {
        if (n instanceof ArchiveNode a) {
            return chain.contains(a.archive());
        }
        if (n instanceof JdkNode) {
            return target.archive().format() == ArchiveFormat.JRT && !lens.workspace().roots().contains(chain.get(0));
        }
        if (n instanceof FileNode f) {
            return f.entry() == target || isSlow(n) && chain.stream().anyMatch(a -> a.entryInParent() == f.entry());
        }
        if (n instanceof GroupNode g) {
            return isBelow(g.archive(), g.dir(), target, chain);
        }
        if (n instanceof FolderNode d) {
            return isBelow(d.archive(), d.dir(), target, chain);
        }
        return n instanceof PackageNode p && p.archive() == target.archive() && p.dirs().contains(target.parent());
    }

    private static boolean isBelow(Archive a, Entry dir, Entry target, List<Archive> chain) {
        if (a == target.archive()) {
            return target.path().startsWith(dir.path() + "/");
        }
        int i = chain.indexOf(a);
        if (i < 0 || i + 1 >= chain.size()) {
            return false;
        }
        Entry way = chain.get(i + 1).entryInParent();
        return way != null && way.path().startsWith(dir.path() + "/");
    }

    // ------------------------------------------------------------------ how a node looks

    public String name(ProjectNode n) {
        if (n instanceof ArchiveNode a) {
            return a.archive().name();
        }
        if (n instanceof JdkNode) {
            return "JDK " + System.getProperty("java.specification.version") + " runtime";
        }
        if (n instanceof GroupNode g) {
            return g.label();
        }
        if (n instanceof FolderNode d) {
            return d.label();
        }
        if (n instanceof PackageNode p) {
            return p.name();
        }
        if (n instanceof FileNode f) {
            if (f.label() != null) {
                return f.label();
            }
            String name = f.entry().name();
            return packages && f.entry().kind() == EntryKind.CLASS ? name.substring(0, name.length() - ".class".length()) : name;
        }
        return ((NoteNode) n).text();
    }

    /** What to add in a quieter colour; empty when there is nothing. */
    public String detail(ProjectNode n) {
        if (n instanceof ArchiveNode a) {
            String role = role(a.archive());
            String state = state(a.archive());
            return a.archive().format().label() + (role.isEmpty() ? "" : " · " + role) + (state.isEmpty() ? "" : " · " + state);
        }
        if (n instanceof JdkNode) {
            return "(jrt:/)";
        }
        return n instanceof GroupNode g ? g.extra() : n instanceof FolderNode d ? d.extra() : "";
    }

    private String state(Archive root) {
        if (lens.workspace().incompleteRoots().contains(root)) {
            return "indexed in part";
        }
        if (lens.workspace().index().forArchive(root).isPresent()) {
            return "indexed";
        }
        return lens.workspace().isIndexing() ? "indexing…" : "";
    }

    /** What a module is for, told by its descriptors. */
    public static String role(Archive a) {
        if (a.format() == ArchiveFormat.EAR || a.format() == ArchiveFormat.FILE) {
            return "";
        }
        if (a.find("META-INF/ejb-jar.xml").isPresent()) {
            return "EJB module";
        }
        if (a.find("META-INF/application-client.xml").isPresent()) {
            return "client module";
        }
        if (a.find("META-INF/ra.xml").isPresent()) {
            return "resource adapter";
        }
        if (a.format() == ArchiveFormat.WAR && a.find("WEB-INF/web.xml").isPresent()) {
            return "web module";
        }
        return a.find(VERSIONS).isPresent() ? "multi-release" : "";
    }

    public Glyph glyph(ProjectNode n) {
        if (n instanceof ArchiveNode a) {
            return Glyph.of(a.archive().format());
        }
        if (n instanceof JdkNode) {
            return Glyph.of(ArchiveFormat.JRT);
        }
        if (n instanceof FolderNode d) {
            return Glyph.icon(d.isPackage() ? "package" : "folder");
        }
        if (n instanceof GroupNode) {
            return Glyph.icon("folder");
        }
        if (n instanceof PackageNode) {
            return Glyph.icon("package");
        }
        if (n instanceof FileNode f) {
            Sym s = type(f.entry());
            return s != null ? Glyph.of(s.kind(), s.flags()) : Glyph.of(f.entry());
        }
        return null;
    }

    /** The class in a file as the index knows it, or null: not a class, or not indexed yet. */
    public Sym type(Entry e) {
        String internal = e.kind() == EntryKind.CLASS ? e.archive().internalNameOf(e) : null;
        if (internal != null) {
            for (Sym s : lens.workspace().index().findTypes(internal)) {
                if (s.archive().archive() == e.archive()) {
                    return s;
                }
            }
        }
        return null;
    }

    /** Where a node is, for "Copy Path"; null when it has no place of its own. */
    public static String path(ProjectNode n) {
        if (n instanceof ArchiveNode a) {
            return a.archive().location();
        }
        if (n instanceof GroupNode g) {
            return g.dir().path();
        }
        if (n instanceof FolderNode d) {
            return d.dir().path();
        }
        return n instanceof FileNode f ? f.entry().path() : null;
    }
}

package com.javalens.vfs;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.ArchiveFormat;
import com.javalens.api.vfs.ByteSource;
import com.javalens.api.vfs.Entry;
import com.javalens.api.vfs.EntryKind;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Base for archives whose full listing is known up front (ZIP-based archives, single class
 * files). Builds an in-memory entry tree, adding parent directories that the listing omits.
 */
abstract class TreeArchive implements Archive {

    /** Directories first, then by name ignoring case; compares names inside the paths, no copies. */
    private static final Comparator<Entry> ORDER = (a, b) -> {
        boolean da = a.isDirectory();
        if (da != b.isDirectory()) {
            return da ? -1 : 1;
        }
        return compareNamesIgnoreCase(((Node) a).path, ((Node) b).path);
    };

    protected final Vfs vfs;
    private final String name;
    private final String location;
    private final Archive parent;
    private final Entry entryInParent;
    private ArchiveFormat format = ArchiveFormat.ZIP;
    private List<String> classRoots = List.of("");
    private final Node root;
    /** Path → node. An open-addressing table: a big WAR has 400,000 entries, a HashMap node each adds up. */
    private final PathTable byPath = new PathTable();
    private final Map<String, Archive> nested = new ConcurrentHashMap<>();
    private List<Entry> all;

    TreeArchive(Vfs vfs, String name, String location, Archive parent, Entry entryInParent) {
        this.vfs = vfs;
        this.name = name;
        this.location = location;
        this.parent = parent;
        this.entryInParent = entryInParent;
        this.root = new Node(this, null, "", EntryKind.DIRECTORY, -1, -1);
        byPath.putIfAbsent(root);
    }

    void setLayout(ArchiveFormat format, List<String> classRoots) {
        this.format = format;
        this.classRoots = List.copyOf(classRoots);
    }

    /** Adds a file or directory (path ending in '/') with an opaque handle. */
    void add(String path, long size, int handle) {
        boolean dir = path.endsWith("/");
        String p = dir ? path.substring(0, path.length() - 1) : path;
        if (p.isEmpty()) {
            return;
        }
        if (byPath.get(p) != null) {
            return; // duplicate name, or a directory already created implicitly
        }
        int slash = p.lastIndexOf('/');
        Node parentNode = slash < 0 ? root : ensureDir(p.substring(0, slash));
        Node node = new Node(this, parentNode, p, dir ? EntryKind.DIRECTORY : kindOf(p, slash + 1), dir ? -1 : size, handle);
        parentNode.addChild(node);
        byPath.putIfAbsent(node);
    }

    private Node ensureDir(String path) {
        Node d = byPath.get(path);
        if (d != null) {
            return d;
        }
        int slash = path.lastIndexOf('/');
        Node parentNode = slash < 0 ? root : ensureDir(path.substring(0, slash));
        d = new Node(this, parentNode, path, EntryKind.DIRECTORY, -1, -1);
        parentNode.addChild(d);
        byPath.putIfAbsent(d);
        return d;
    }

    /** Sorts children; call once after all entries are added. */
    void seal() {
        List<Entry> list = new ArrayList<>(byPath.size());
        sortAndCollect(root, list);
        this.all = Collections.unmodifiableList(list);
    }

    private void sortAndCollect(Node n, List<Entry> out) {
        if (n.children == null) {
            return;
        }
        n.children.trimToSize();
        n.children.sort(ORDER);
        for (Entry c : n.children) {
            out.add(c);
            if (c.isDirectory()) {
                sortAndCollect((Node) c, out);
            }
        }
    }

    /** Compares the last path segments of {@code a} and {@code b} like {@link String#CASE_INSENSITIVE_ORDER}. */
    static int compareNamesIgnoreCase(String a, String b) {
        int i = a.lastIndexOf('/') + 1;
        int j = b.lastIndexOf('/') + 1;
        int la = a.length();
        int lb = b.length();
        while (i < la && j < lb) {
            char ca = a.charAt(i++);
            char cb = b.charAt(j++);
            if (ca != cb) {
                ca = Character.toUpperCase(ca);
                cb = Character.toUpperCase(cb);
                if (ca != cb) {
                    ca = Character.toLowerCase(ca);
                    cb = Character.toLowerCase(cb);
                    if (ca != cb) {
                        return ca - cb;
                    }
                }
            }
        }
        return (la - i) - (lb - j);
    }

    static EntryKind kindOf(String fileName) {
        return kindOf(fileName, fileName.lastIndexOf('/') + 1);
    }

    /** Kind of the file whose name starts at {@code nameStart} in {@code path}, from its extension. */
    static EntryKind kindOf(String path, int nameStart) {
        int dot = path.lastIndexOf('.');
        if (dot < nameStart) {
            return EntryKind.RESOURCE;
        }
        if (path.regionMatches(true, dot + 1, "class", 0, 5) && path.length() == dot + 6) {
            return EntryKind.CLASS;
        }
        return com.javalens.api.vfs.ArchiveExtensions.isArchiveName(path, nameStart) ? EntryKind.ARCHIVE : EntryKind.RESOURCE;
    }

    abstract ByteSource openHandle(int handle) throws IOException;

    /** Streams the entry with this handle; archives that can inflate lazily override this. */
    java.io.InputStream openStreamHandle(int handle) throws IOException {
        return openHandle(handle).openStream();
    }

    /** Data of a nested archive entry; subclasses may serve it from the disk cache. */
    ByteSource openNestedData(Entry entry) throws IOException {
        return entry.open();
    }

    /** The listing handle of one of this archive's entries, or -1. */
    static int handleOf(Entry entry) {
        return entry instanceof Node n ? n.handle : -1;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public String location() {
        return location;
    }

    @Override
    public ArchiveFormat format() {
        return format;
    }

    @Override
    public Entry root() {
        return root;
    }

    @Override
    public Archive parent() {
        return parent;
    }

    @Override
    public Entry entryInParent() {
        return entryInParent;
    }

    @Override
    public List<String> classRoots() {
        return classRoots;
    }

    @Override
    public Optional<Entry> find(String path) {
        String p = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        return Optional.ofNullable(byPath.get(p));
    }

    @Override
    public List<Entry> allEntries() {
        return all;
    }

    @Override
    public Archive openNested(Entry entry) throws IOException {
        if (entry.archive() != this || entry.kind() != EntryKind.ARCHIVE) {
            throw new IllegalArgumentException("Not a nested archive of " + name + ": " + entry.path());
        }
        Archive a = nested.get(entry.path());
        if (a != null) {
            return a;
        }
        synchronized (nested) {
            a = nested.get(entry.path());
            if (a == null) {
                ByteSource data = openNestedData(entry);
                try {
                    a = vfs.mount(entry.name(), location + "!/" + entry.path(), data, this, entry, lastModified());
                } catch (IOException | RuntimeException e) {
                    if (data instanceof java.io.Closeable c) {
                        c.close();
                    }
                    throw e;
                }
                nested.put(entry.path(), a);
            }
            return a;
        }
    }

    /** Entries in this archive (directories included). */
    long entryCount() {
        return all == null ? 0 : all.size();
    }

    /** Nested archives opened so far. */
    public List<Archive> openedNested() {
        return List.copyOf(nested.values());
    }

    @Override
    public void close() throws IOException {
        for (Archive a : nested.values()) {
            a.close();
        }
        nested.clear();
    }

    @Override
    public String toString() {
        return location;
    }

    /**
     * Path → node, open addressing with linear probing over a plain array (4 bytes a slot instead
     * of a 32-byte HashMap node per entry). Uses the paths' cached String hash codes.
     */
    static final class PathTable {
        private Node[] slots = new Node[16];
        private int size;

        int size() {
            return size;
        }

        Node get(String path) {
            Node[] s = slots;
            int mask = s.length - 1;
            for (int i = spread(path.hashCode()) & mask; ; i = (i + 1) & mask) {
                Node n = s[i];
                if (n == null) {
                    return null;
                }
                if (n.path.equals(path)) {
                    return n;
                }
            }
        }

        /** Adds {@code node} unless its path is already present. */
        void putIfAbsent(Node node) {
            if ((size + 1) * 2 > slots.length) {
                grow();
            }
            if (insert(slots, node)) {
                size++;
            }
        }

        private static boolean insert(Node[] s, Node node) {
            int mask = s.length - 1;
            for (int i = spread(node.path.hashCode()) & mask; ; i = (i + 1) & mask) {
                Node n = s[i];
                if (n == null) {
                    s[i] = node;
                    return true;
                }
                if (n.path.equals(node.path)) {
                    return false;
                }
            }
        }

        private void grow() {
            Node[] bigger = new Node[slots.length * 2];
            for (Node n : slots) {
                if (n != null) {
                    insert(bigger, n);
                }
            }
            slots = bigger;
        }

        private static int spread(int h) {
            return h ^ (h >>> 16);
        }
    }

    /**
     * Tree node; the handle is an index into the owner's listing (or -1 for directories). The name
     * is not stored: it is the last segment of the path, cut out when asked for. Files have no
     * child list at all.
     */
    static final class Node implements Entry {
        private final TreeArchive owner;
        private final Node parent;
        private final String path;
        private final EntryKind kind;
        private final long size;
        private final int handle;
        private ArrayList<Entry> children;

        Node(TreeArchive owner, Node parent, String path, EntryKind kind, long size, int handle) {
            this.owner = owner;
            this.parent = parent;
            this.path = path;
            this.kind = kind;
            this.size = size;
            this.handle = handle;
        }

        void addChild(Node child) {
            if (children == null) {
                children = new ArrayList<>(4);
            }
            children.add(child);
        }

        @Override
        public String name() {
            int slash = path.lastIndexOf('/');
            return slash < 0 ? path : path.substring(slash + 1);
        }

        @Override
        public String path() {
            return path;
        }

        @Override
        public EntryKind kind() {
            return kind;
        }

        @Override
        public long size() {
            return size;
        }

        @Override
        public Archive archive() {
            return owner;
        }

        @Override
        public Entry parent() {
            return parent;
        }

        @Override
        public List<Entry> children() {
            return children == null ? List.of() : Collections.unmodifiableList(children);
        }

        @Override
        public ByteSource open() throws IOException {
            if (kind == EntryKind.DIRECTORY) {
                throw new IOException("Cannot open a directory: " + path);
            }
            return owner.openHandle(handle);
        }

        @Override
        public java.io.InputStream openStream() throws IOException {
            if (kind == EntryKind.DIRECTORY) {
                throw new IOException("Cannot open a directory: " + path);
            }
            return owner.openStreamHandle(handle);
        }

        @Override
        public String toString() {
            return owner.name() + "!/" + path;
        }
    }
}

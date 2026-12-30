package com.javalens.index;

import java.util.Objects;

/** A handle to one symbol in one indexed archive, with convenient accessors. */
public final class Sym {
    private final IndexedArchive archive;
    private final int id;

    public Sym(IndexedArchive archive, int id) {
        this.archive = Objects.requireNonNull(archive);
        this.id = id;
    }

    public IndexedArchive archive() {
        return archive;
    }

    public Segment segment() {
        return archive.segment();
    }

    public int id() {
        return id;
    }

    public SymbolKind kind() {
        return segment().kind(id);
    }

    public String name() {
        return segment().name(id);
    }

    /** Declaring type's internal name (for types: their own internal name). */
    public String owner() {
        return segment().owner(id);
    }

    public String desc() {
        return segment().desc(id);
    }

    public int flags() {
        return segment().flags(id);
    }

    public int line() {
        return segment().line(id);
    }

    public String entryPath() {
        return segment().entryPath(id);
    }

    /** Declaring symbol, or null. */
    public Sym parent() {
        int p = segment().parent(id);
        return p < 0 ? null : new Sym(archive, p);
    }

    /** The type that contains this symbol (itself for a type), or null for resources. */
    public Sym enclosingType() {
        int t = segment().enclosingType(id);
        return t < 0 ? null : new Sym(archive, t);
    }

    /** JVM name for members: {@code <init>} for constructors. */
    public String jvmName() {
        return kind() == SymbolKind.CONSTRUCTOR ? "<init>" : name();
    }

    /** Internal name of the top-level class whose source contains this symbol. */
    public String outerClass() {
        String o = owner();
        if (o == null || kind().isResource()) {
            return null;
        }
        int d = o.indexOf('$', o.lastIndexOf('/') + 1);
        return d > 0 ? o.substring(0, d) : o;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Sym s && s.id == id && s.archive.segment() == archive.segment()
                && s.archive.archive() == archive.archive();
    }

    @Override
    public int hashCode() {
        return System.identityHashCode(archive.segment()) * 31 + id;
    }

    @Override
    public String toString() {
        return kind() + " " + Signatures.qualified(this) + " @" + archive.name();
    }
}

package com.javalens.index;

import com.javalens.index.store.IntColumn;
import com.javalens.index.store.Postings;
import com.javalens.index.store.StringPool;
import org.roaringbitmap.buffer.BufferFastAggregation;
import org.roaringbitmap.buffer.ImmutableRoaringBitmap;
import org.roaringbitmap.buffer.MutableRoaringBitmap;

import java.util.Arrays;

/**
 * The immutable index of one archive: a sorted string pool, a columnar symbol table, a
 * reference table, trigram postings and a type graph. Symbol and reference ids are row numbers.
 *
 * <p>Every structure sits behind a small interface ({@link StringPool}, {@link IntColumn},
 * {@link Postings}). A freshly built segment uses heap arrays; a segment read from the index
 * cache reads a memory-mapped file in place (front-coded strings, bit-packed columns, Roaring
 * bitmap views), so it costs almost no Java heap and the OS pages it in and out as needed.
 *
 * <p>The string pool is sorted case-insensitively, so ordering symbols by name id is ordering
 * them by name, and looking a string up is a binary search.
 */
public final class Segment {
    public static final int FORMAT_VERSION = 7;

    // ---- metadata
    final String archiveName;
    final long contentHash;
    final int classCount;

    final StringPool strings;

    // ---- symbols
    final IntColumn kind;
    final IntColumn name;
    final IntColumn owner;
    final IntColumn desc;
    final IntColumn flags;
    final IntColumn entry;
    final IntColumn line;
    final IntColumn parent;
    /** Symbol ids sorted by name. */
    final IntColumn byName;
    /** For each string id, the first position in {@link #byName} of the symbols with that name (pool size + 1 entries). */
    final IntColumn nameStart;
    /** Type symbol ids sorted by internal name (owner column). */
    final IntColumn types;

    /** Trigram index over lower-cased names: trigram → name ids. */
    final Postings trigrams;

    // ---- references
    final IntColumn refFrom;
    final IntColumn refKind;
    final IntColumn refOwner;
    final IntColumn refName;
    final IntColumn refDesc;
    final IntColumn refLine;
    final IntColumn refsByName;
    final IntColumn refsByOwner;
    final IntColumn refsByFrom;

    // ---- type graph: subtype internal name id → supertype internal name id
    final IntColumn edgeFrom;
    final IntColumn edgeTo;
    final IntColumn edgeKind;

    /** Words of class files → classes, for Find in Files (format 7). */
    final WordIndex words;

    /** Size of the mapped file or buffer this segment reads, 0 for a heap segment. */
    final long mappedBytes;

    @SuppressWarnings("java:S107")
    Segment(String archiveName, long contentHash, int classCount, StringPool strings,
            IntColumn kind, IntColumn name, IntColumn owner, IntColumn desc, IntColumn flags, IntColumn entry,
            IntColumn line, IntColumn parent, IntColumn byName, IntColumn nameStart, IntColumn types, Postings trigrams,
            IntColumn refFrom, IntColumn refKind, IntColumn refOwner, IntColumn refName, IntColumn refDesc,
            IntColumn refLine, IntColumn refsByName, IntColumn refsByOwner, IntColumn refsByFrom,
            IntColumn edgeFrom, IntColumn edgeTo, IntColumn edgeKind, WordIndex words, long mappedBytes) {
        this.archiveName = archiveName;
        this.contentHash = contentHash;
        this.classCount = classCount;
        this.strings = strings;
        this.kind = kind;
        this.name = name;
        this.owner = owner;
        this.desc = desc;
        this.flags = flags;
        this.entry = entry;
        this.line = line;
        this.parent = parent;
        this.byName = byName;
        this.nameStart = nameStart;
        this.types = types;
        this.trigrams = trigrams;
        this.refFrom = refFrom;
        this.refKind = refKind;
        this.refOwner = refOwner;
        this.refName = refName;
        this.refDesc = refDesc;
        this.refLine = refLine;
        this.refsByName = refsByName;
        this.refsByOwner = refsByOwner;
        this.refsByFrom = refsByFrom;
        this.edgeFrom = edgeFrom;
        this.edgeTo = edgeTo;
        this.edgeKind = edgeKind;
        this.words = words;
        if (words != null) {
            words.attach(strings);
        }
        this.mappedBytes = mappedBytes;
    }

    // ------------------------------------------------------------------ metadata

    public String archiveName() {
        return archiveName;
    }

    public long contentHash() {
        return contentHash;
    }

    public int classCount() {
        return classCount;
    }

    public int symbolCount() {
        return kind.size();
    }

    public int refCount() {
        return refFrom.size();
    }

    /** True when this segment reads a memory-mapped file (or a compacted buffer) rather than heap arrays. */
    public boolean isCompact() {
        return mappedBytes > 0;
    }

    // ------------------------------------------------------------------ strings

    public String string(int id) {
        return strings.get(id);
    }

    /** Id of {@code s} in the pool, or -1. */
    public int stringId(String s) {
        return strings.find(s);
    }

    /**
     * A cursor over pool strings for scan loops: {@code cursor.seek(nameId(sym))} then test the
     * name as a {@link CharSequence} without creating a String. One per thread.
     */
    public StringPool.Cursor stringCursor() {
        return strings.cursor();
    }

    // ------------------------------------------------------------------ symbols

    public SymbolKind kind(int sym) {
        return SymbolKind.of(kind.get(sym));
    }

    public String name(int sym) {
        return strings.get(name.get(sym));
    }

    public int nameId(int sym) {
        return name.get(sym);
    }

    /** For types and members: the declaring type's internal name. For text: the entry path. */
    public String owner(int sym) {
        return string(owner.get(sym));
    }

    public int ownerId(int sym) {
        return owner.get(sym);
    }

    /** String id of the descriptor, or -1. */
    public int descId(int sym) {
        return desc.get(sym);
    }

    public String desc(int sym) {
        return string(desc.get(sym));
    }

    public int flags(int sym) {
        return flags.get(sym);
    }

    public String entryPath(int sym) {
        return string(entry.get(sym));
    }

    public int line(int sym) {
        return line.get(sym);
    }

    /** Declaring symbol (type for members, member or type for literals, resource for text), or -1. */
    public int parent(int sym) {
        return parent.get(sym);
    }

    public boolean isHidden(int sym) {
        return (flags.get(sym) & Flags.HIDDEN) != 0;
    }

    /** Type symbol for an internal name, or -1. */
    public int findType(String internalName) {
        int id = stringId(internalName);
        if (id < 0) {
            return -1;
        }
        int lo = 0;
        int hi = types.size() - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            int t = types.get(mid);
            int v = owner.get(t);
            if (v < id) {
                lo = mid + 1;
            } else if (v > id) {
                hi = mid - 1;
            } else {
                return t;
            }
        }
        return -1;
    }

    /** All type symbol ids. */
    public int[] typeSymbols() {
        return types.toArray();
    }

    /** Members (fields, methods, constructors) declared by type symbol {@code type}. */
    public int[] members(int type) {
        int[] out = new int[16];
        int n = 0;
        int count = symbolCount();
        for (int s = type + 1; s < count; s++) {
            SymbolKind k = SymbolKind.of(kind.get(s));
            if (k.isType() || k.isResource()) {
                break;
            }
            if (k.isMember() && parent.get(s) == type) {
                if (n == out.length) {
                    out = Arrays.copyOf(out, n * 2);
                }
                out[n++] = s;
            }
        }
        return Arrays.copyOf(out, n);
    }

    /** Literal symbols (strings, numbers) used inside type {@code type}. */
    public int[] literals(int type) {
        int[] out = new int[8];
        int n = 0;
        int count = symbolCount();
        for (int s = type + 1; s < count; s++) {
            SymbolKind k = SymbolKind.of(kind.get(s));
            if (k.isType() || k.isResource()) {
                break;
            }
            if (k.isLiteral()) {
                if (n == out.length) {
                    out = Arrays.copyOf(out, n * 2);
                }
                out[n++] = s;
            }
        }
        return Arrays.copyOf(out, n);
    }

    /** Type symbol that contains {@code sym} (itself for types), or -1 for resources. */
    public int enclosingType(int sym) {
        int s = sym;
        while (s >= 0 && !SymbolKind.of(kind.get(s)).isType()) {
            if (SymbolKind.of(kind.get(s)).isResource()) {
                return -1;
            }
            s = parent.get(s);
        }
        return s;
    }

    // ------------------------------------------------------------------ name index

    /** Range [from, to) in the name order of names starting with {@code prefix}, ignoring case. */
    public int[] prefixRange(String prefix) {
        StringPool.Cursor cur = strings.cursor();
        int n = byName.size();
        int lo = 0;
        int hi = n;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            cur.seek(name.get(byName.get(mid)));
            if (comparePrefix(cur, prefix) < 0) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        int from = lo;
        hi = n;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            cur.seek(name.get(byName.get(mid)));
            if (comparePrefix(cur, prefix) <= 0) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return new int[]{from, lo};
    }

    /** Compares the first {@code prefix.length()} chars of {@code s} with {@code prefix}, ignoring case. */
    private static int comparePrefix(CharSequence s, String prefix) {
        int sl = s.length();
        int n = Math.min(sl, prefix.length());
        for (int i = 0; i < n; i++) {
            char a = s.charAt(i);
            char b = prefix.charAt(i);
            if (a != b) {
                a = Character.toUpperCase(a);
                b = Character.toUpperCase(b);
                if (a != b) {
                    a = Character.toLowerCase(a);
                    b = Character.toLowerCase(b);
                    if (a != b) {
                        return a - b;
                    }
                }
            }
        }
        return sl < prefix.length() ? -1 : 0;
    }

    /** Symbol at position {@code i} of the name order. */
    public int byNameAt(int i) {
        return byName.get(i);
    }

    public int byNameLength() {
        return byName.size();
    }

    /**
     * Position in the name order of the first symbol named by string {@code nameId}; the symbols
     * with that name are {@code [nameStart(id), nameStart(id + 1))}.
     */
    public int nameStart(int nameId) {
        return nameStart.get(nameId);
    }

    /**
     * Name ids (string ids used as names of searchable symbols) whose name contains every trigram
     * of {@code text}; null when text is shorter than 3. Iterate them in order and expand each with
     * {@link #nameStart}. The result may be a read-only view of the mapped file: do not modify it.
     */
    public ImmutableRoaringBitmap trigramNameIds(String text) {
        long[] keys = Trigrams.of(text);
        if (keys.length == 0) {
            return null;
        }
        ImmutableRoaringBitmap[] parts = new ImmutableRoaringBitmap[keys.length];
        for (int k = 0; k < keys.length; k++) {
            int i = trigrams.find(keys[k]);
            if (i < 0) {
                return new MutableRoaringBitmap();
            }
            parts[k] = trigrams.get(i);
        }
        return parts.length == 1 ? parts[0] : BufferFastAggregation.and(parts);
    }

    // ------------------------------------------------------------------ references

    public int refFrom(int ref) {
        return refFrom.get(ref);
    }

    public RefKind refKind(int ref) {
        return RefKind.of(refKind.get(ref));
    }

    public String refOwner(int ref) {
        return string(refOwner.get(ref));
    }

    public String refName(int ref) {
        return string(refName.get(ref));
    }

    public String refDesc(int ref) {
        return string(refDesc.get(ref));
    }

    public int refLine(int ref) {
        return refLine.get(ref);
    }

    /** String id of the reference's owner (compare with {@link #stringId} without decoding). */
    public int refOwnerId(int ref) {
        return refOwner.get(ref);
    }

    public int refNameId(int ref) {
        return refName.get(ref);
    }

    /** String id of the reference's descriptor, or -1. */
    public int refDescId(int ref) {
        return refDesc.get(ref);
    }

    /** References whose name is {@code name}. */
    public int[] refsNamed(String name) {
        return range(refsByName, refName, stringId(name));
    }

    /** References whose owner type is {@code internalName}. */
    public int[] refsToOwner(String internalName) {
        return range(refsByOwner, refOwner, stringId(internalName));
    }

    /** References made from symbol {@code sym}. */
    public int[] refsFrom(int sym) {
        return range(refsByFrom, refFrom, sym);
    }

    /** The reference at position {@code i} when they are sorted by the class they are to. */
    public int refByOwner(int i) {
        return refsByOwner.get(i);
    }

    /**
     * The end of the references to the same class, in the order of {@link #refByOwner}. It jumps ahead in
     * growing steps and then halves the last one, so a class with many references costs little more than one with few.
     *
     * @param first position of the first reference to a class
     */
    public int endOfOwner(int first) {
        int n = refsByOwner.size();
        int id = refOwner.get(refsByOwner.get(first));
        int in = first;
        int step = 1;
        while (in + step < n && refOwner.get(refsByOwner.get(in + step)) == id) {
            in += step;
            step <<= 1;
        }
        int out = Math.min(n, in + step);
        while (in + 1 < out) {
            int mid = (in + out) >>> 1;
            if (refOwner.get(refsByOwner.get(mid)) == id) {
                in = mid;
            } else {
                out = mid;
            }
        }
        return out;
    }

    private static int[] range(IntColumn sorted, IntColumn column, int value) {
        if (value < 0) {
            return new int[0];
        }
        int n = sorted.size();
        int lo = 0;
        int hi = n;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (column.get(sorted.get(mid)) < value) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        int from = lo;
        hi = n;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (column.get(sorted.get(mid)) <= value) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        int[] out = new int[lo - from];
        for (int i = 0; i < out.length; i++) {
            out[i] = sorted.get(from + i);
        }
        return out;
    }

    // ------------------------------------------------------------------ type graph

    public int edgeCount() {
        return edgeFrom.size();
    }

    public String edgeSub(int e) {
        return strings.get(edgeFrom.get(e));
    }

    public String edgeSuper(int e) {
        return strings.get(edgeTo.get(e));
    }

    /** String id of the subtype. */
    public int edgeSubId(int e) {
        return edgeFrom.get(e);
    }

    /** String id of the supertype. */
    public int edgeSuperId(int e) {
        return edgeTo.get(e);
    }

    /** 0 = extends, 1 = implements. */
    public int edgeKind(int e) {
        return edgeKind.get(e);
    }

    // ------------------------------------------------------------------ accounting

    private static long heap(IntColumn... cols) {
        long b = 0;
        for (IntColumn c : cols) {
            b += c.heapBytes();
        }
        return b;
    }

    /** Heap bytes of the symbol columns and name orders. */
    public long symbolTableBytes() {
        return heap(kind, name, owner, desc, flags, entry, line, parent, byName, nameStart, types);
    }

    /** Heap bytes of the reference table and its three orderings. */
    public long referenceBytes() {
        return heap(refFrom, refKind, refOwner, refName, refDesc, refLine, refsByName, refsByOwner, refsByFrom);
    }

    /** Heap bytes of the trigram postings. */
    public long trigramBytes() {
        return trigrams.heapBytes();
    }

    /** Heap bytes of the string pool (for a mapped pool, its cache of decoded strings). */
    public long stringBytes() {
        return strings.heapBytes();
    }

    /** Approximate heap bytes used by this segment, everything included. */
    public long estimatedBytes() {
        return symbolTableBytes() + referenceBytes() + trigramBytes() + stringBytes()
                + heap(edgeFrom, edgeTo, edgeKind) + (words == null ? 0 : words.heapBytes()) + 256;
    }

    /** The word index of this archive's class files (Find in Files), or null. */
    public WordIndex words() {
        return words;
    }

    /** Bytes of the memory-mapped file (or compacted buffer) behind this segment; 0 for a heap segment. */
    public long mappedBytes() {
        return mappedBytes;
    }
}

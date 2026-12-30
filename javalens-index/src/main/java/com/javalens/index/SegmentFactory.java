package com.javalens.index;

import com.javalens.index.store.IntColumn;
import com.javalens.index.store.Postings;
import com.javalens.index.store.StringPool;
import org.roaringbitmap.buffer.ImmutableRoaringBitmap;

/** Creates heap {@link Segment}s from the raw columns the builder produces. */
public final class SegmentFactory {
    private SegmentFactory() {
    }

    @SuppressWarnings("java:S107")
    public static Segment create(String archiveName, long contentHash, int classCount, String[] sortedStrings,
                                 byte[] kind, int[] name, int[] owner, int[] desc, int[] flags, int[] entry, int[] line,
                                 int[] parent, int[] byName, int[] nameStart, int[] types, long[] triKeys, ImmutableRoaringBitmap[] triPostings,
                                 int[] refFrom, byte[] refKind, int[] refOwner, int[] refName, int[] refDesc, int[] refLine,
                                 int[] refsByName, int[] refsByOwner, int[] refsByFrom,
                                 int[] edgeFrom, int[] edgeTo, byte[] edgeKind, WordIndex words) {
        return new Segment(archiveName, contentHash, classCount, StringPool.of(sortedStrings),
                IntColumn.of(kind), IntColumn.of(name), IntColumn.of(owner), IntColumn.of(desc), IntColumn.of(flags),
                IntColumn.of(entry), IntColumn.of(line), IntColumn.of(parent), IntColumn.of(byName), IntColumn.of(nameStart),
                IntColumn.of(types),
                Postings.of(triKeys, triPostings),
                IntColumn.of(refFrom), IntColumn.of(refKind), IntColumn.of(refOwner), IntColumn.of(refName),
                IntColumn.of(refDesc), IntColumn.of(refLine), IntColumn.of(refsByName), IntColumn.of(refsByOwner),
                IntColumn.of(refsByFrom), IntColumn.of(edgeFrom), IntColumn.of(edgeTo), IntColumn.of(edgeKind), words, 0);
    }
}

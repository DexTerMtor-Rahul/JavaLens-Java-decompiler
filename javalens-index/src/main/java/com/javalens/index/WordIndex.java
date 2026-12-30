package com.javalens.index;

import com.javalens.index.store.Columns;
import com.javalens.index.store.FrontCodedStrings;
import com.javalens.index.store.IntColumn;
import com.javalens.index.store.StringPool;
import org.roaringbitmap.IntIterator;
import org.roaringbitmap.buffer.MutableRoaringBitmap;

import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Which files of an archive contain which words, for Find in Files. A word is a run of identifier
 * characters, lower-cased (ASCII), split by {@link com.javalens.index.text.Words}: in a class file
 * from every constant-pool text, in a text resource from its whole content. Find in Files applies
 * the same rule to a query, so looking a query's words up here gives exactly the files a scan of
 * every file would.
 *
 * <p>Files are grouped into <em>units</em>, and a unit contains a word when any of its files
 * does: an outer class with its {@code Outer$*} classes, which are decompiled together, and blocks
 * of up to 32 text resources of one folder (the caller checks each file of a matching block). Class files and text resources the indexer did not read are
 * listed as <em>uncovered</em>, for the caller to check itself.
 *
 * <p>Sections: the sorted words (front-coded), word id → unit ordinals as one flat list
 * (bit-packed offsets and ordinals: a word found in one class costs a few bytes, where a bitmap
 * per word would cost thirty), unit → its entry paths (ids in the segment's string pool; the outer
 * class for a class unit), and the uncovered entry paths. A query word is looked up by one pass
 * over the front-coded words ({@link StringPool#forEachContaining}): a few milliseconds even for
 * an archive with 300,000 words, where trigram postings over the words would take a third of the
 * section.
 */
public final class WordIndex {
    private final StringPool words;
    /** Units of word {@code w}: {@code unitList[unitStart[w] .. unitStart[w + 1])}, ascending. */
    private final IntColumn unitStart;
    private final IntColumn unitList;
    /** Entry paths of unit {@code u}: {@code unitFiles[unitFileStart[u] .. unitFileStart[u + 1])} (string ids). */
    private final IntColumn unitFileStart;
    private final IntColumn unitFiles;
    private final IntColumn uncovered;
    private StringPool segmentStrings;

    WordIndex(StringPool words, IntColumn unitStart, IntColumn unitList, IntColumn unitFileStart,
              IntColumn unitFiles, IntColumn uncovered) {
        this.words = words;
        this.unitStart = unitStart;
        this.unitList = unitList;
        this.unitFileStart = unitFileStart;
        this.unitFiles = unitFiles;
        this.uncovered = uncovered;
    }

    void attach(StringPool segmentStrings) {
        this.segmentStrings = segmentStrings;
    }

    /** Unit entry paths that can match, plus class files the index does not cover. */
    public record Candidates(List<String> units, List<String> uncovered) {
    }

    public int wordCount() {
        return words.size();
    }

    public int unitCount() {
        return unitFileStart.size() - 1;
    }

    /**
     * The units containing, for at least one branch, every word of that branch (words are
     * lower-case and matched as substrings of indexed words), and the uncovered class files.
     */
    public Candidates candidates(List<String[]> branches) {
        MutableRoaringBitmap result = new MutableRoaringBitmap();
        for (String[] branch : branches) {
            String[] ws = branch.clone();
            Arrays.sort(ws, Comparator.comparingInt(String::length).reversed());
            boolean anyLong = ws.length > 0 && ws[0].length() >= 3;
            MutableRoaringBitmap acc = null;
            for (String w : ws) {
                if (anyLong && w.length() < 3) {
                    continue; // a one- or two-letter word is in most units, so it narrows little and costs a big union
                }
                MutableRoaringBitmap u = unitsWith(w);
                acc = acc == null ? u : MutableRoaringBitmap.and(acc, u);
                if (acc.isEmpty()) {
                    break;
                }
            }
            if (acc != null) {
                result.or(acc);
            }
        }
        List<String> paths = new ArrayList<>(result.getCardinality());
        IntIterator it = result.getIntIterator();
        while (it.hasNext()) {
            int u = it.next();
            for (int k = unitFileStart.get(u), end = unitFileStart.get(u + 1); k < end; k++) {
                paths.add(segmentStrings.get(unitFiles.get(k)));
            }
        }
        List<String> un = new ArrayList<>(uncovered.size());
        for (int i = 0; i < uncovered.size(); i++) {
            un.add(segmentStrings.get(uncovered.get(i)));
        }
        return new Candidates(paths, un);
    }

    /** Units with a word containing {@code w}. */
    private MutableRoaringBitmap unitsWith(String w) {
        MutableRoaringBitmap out = new MutableRoaringBitmap();
        words.forEachContaining(w, id -> addUnits(id, out));
        return out;
    }

    private void addUnits(int word, MutableRoaringBitmap out) {
        for (int k = unitStart.get(word), end = unitStart.get(word + 1); k < end; k++) {
            out.add(unitList.get(k));
        }
    }

    /**
     * A heap word index from builder arrays: word {@code w}'s units are
     * {@code unitList[unitStart[w] .. unitStart[w + 1])}.
     */
    public static WordIndex of(String[] sortedWords, int[] unitStart, int[] unitList, int[] unitFileStart,
                               int[] unitFiles, int[] uncovered) {
        return new WordIndex(StringPool.of(sortedWords), IntColumn.of(unitStart),
                IntColumn.of(unitList), IntColumn.of(unitFileStart), IntColumn.of(unitFiles), IntColumn.of(uncovered));
    }

    /** {@code w} with its units' files and the uncovered entry paths (ids in the segment's sorted string pool). */
    public static WordIndex of(WordIndex w, int[] unitFileStart, int[] unitFiles, int[] uncovered) {
        return new WordIndex(w.words, w.unitStart, w.unitList, IntColumn.of(unitFileStart),
                IntColumn.of(unitFiles), IntColumn.of(uncovered));
    }

    void write(DataOutputStream out) throws IOException {
        long start = out.size();
        FrontCodedStrings.write(out, words);
        long pool = out.size();
        Columns.writePacked(out, unitStart);
        Columns.writePacked(out, unitList);
        long lists = out.size();
        Columns.writePacked(out, unitFileStart);
        Columns.writePacked(out, unitFiles);
        Columns.writePacked(out, uncovered);
        if (Boolean.getBoolean("javalens.debugBuild") && out.size() - start > 4 << 20) {
            System.err.printf("    words section: pool %.1f MB, word units %.1f MB, unit files %.1f MB (%,d units, %,d word-unit pairs)%n",
                    (pool - start) / 1048576.0, (lists - pool) / 1048576.0, (out.size() - lists) / 1048576.0,
                    unitCount(), unitList.size());
        }
    }

    static WordIndex map(ByteBuffer buf) {
        StringPool w = FrontCodedStrings.map(buf);
        IntColumn us = Columns.map(buf);
        IntColumn ul = Columns.map(buf);
        IntColumn fs = Columns.map(buf);
        IntColumn files = Columns.map(buf);
        IntColumn un = Columns.map(buf);
        if (us.size() != w.size() + 1) {
            throw new IllegalStateException("word index: " + us.size() + " unit offsets for " + w.size() + " words");
        }
        return new WordIndex(w, us, ul, fs, files, un);
    }

    long heapBytes() {
        return words.heapBytes() + unitStart.heapBytes() + unitList.heapBytes()
                + unitFileStart.heapBytes() + unitFiles.heapBytes() + uncovered.heapBytes();
    }
}

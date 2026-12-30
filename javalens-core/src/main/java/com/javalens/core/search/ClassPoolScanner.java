package com.javalens.core.search;

import com.javalens.api.vfs.Entry;
import com.javalens.api.vfs.EntryKind;
import com.javalens.index.text.ClassPool;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.LongAdder;
import java.util.regex.Pattern;

/**
 * The Find in Files prefilter: which of the query's required words ({@link QueryWords}) a class
 * file contains, read from its constant pool only. Reading stops at the end of the pool, so the
 * method bodies (most of a class file) are never inflated. Thread-safe; parsing buffers are kept
 * per thread.
 */
public final class ClassPoolScanner {
    private static final ThreadLocal<ClassPool> POOLS = ThreadLocal.withInitial(ClassPool::new);

    private final List<String> words;
    private final long[] branchMasks;
    private final BytesMatcher matcher;

    private ClassPoolScanner(List<String[]> branches) {
        Map<String, Integer> bit = new LinkedHashMap<>();
        for (String[] b : branches) {
            for (String w : b) {
                bit.putIfAbsent(w, bit.size());
            }
        }
        words = new ArrayList<>(bit.keySet());
        branchMasks = new long[branches.size()];
        for (int i = 0; i < branches.size(); i++) {
            long m = 0;
            for (String w : branches.get(i)) {
                m |= 1L << bit.get(w);
            }
            branchMasks[i] = m;
        }
        matcher = new BytesMatcher(words);
    }

    /** The scanner for these branches, or null when there is nothing to look for (decompile everything). */
    public static ClassPoolScanner of(List<String[]> branches) {
        return branches == null || branches.isEmpty() ? null : new ClassPoolScanner(branches);
    }

    /** Distinct words looked for; bit {@code i} of a mask is {@code words().get(i)}. */
    public List<String> words() {
        return words;
    }

    /** One mask per branch: the words that branch needs. */
    public long[] branchMasks() {
        return branchMasks.clone();
    }

    /** True when the words in {@code found} satisfy at least one branch. */
    public boolean satisfied(long found) {
        for (long m : branchMasks) {
            if ((found & m) == m) {
                return true;
            }
        }
        return false;
    }

    /** Words found in {@code b[from .. to)} added to {@code found}. */
    public long scan(byte[] b, int from, int to, long found) {
        return matcher.scan(b, from, to, found);
    }

    /**
     * The words found in a class file's constant pool. Falls back to every byte of the file when
     * the pool cannot be parsed (not a class file, unknown constant tag).
     *
     * @param bytesRead counts the bytes inflated
     */
    public long scanClass(Entry e, LongAdder bytesRead) throws IOException {
        ClassPool pool = POOLS.get();
        boolean ok;
        try (InputStream in = e.openStream()) {
            ok = pool.read(in);
            bytesRead.add(pool.bytesRead());
        }
        if (!ok) {
            byte[] all = e.open().readAll();
            bytesRead.add(all.length);
            return matcher.scan(all, 0, all.length, 0);
        }
        long found = 0;
        byte[] data = pool.data();
        long target = matcher.all();
        for (int k = 0, n = pool.utf8Count(); k < n && found != target; k++) {
            int s = pool.utf8Start(k);
            found = matcher.scan(data, s, s + pool.utf8Length(k), found);
        }
        return found;
    }

    /** A constant-pool text that matches the query, for listing a class whose source shows no match. */
    public record PoolText(String text, boolean stringLiteral) {
    }

    /**
     * The first constant-pool text of {@code outer} or its {@code Outer$*} classes that
     * {@code line} finds a match in (also tried with '/' read as '.'), or null.
     */
    public static PoolText findPoolText(Entry outer, Pattern line) {
        List<Entry> files = new ArrayList<>();
        files.add(outer);
        String name = outer.name();
        if (name.endsWith(".class") && outer.parent() != null) {
            String prefix = name.substring(0, name.length() - ".class".length()) + "$";
            for (Entry sib : outer.parent().children()) {
                if (sib.kind() == EntryKind.CLASS && sib.name().startsWith(prefix)) {
                    files.add(sib);
                }
            }
        }
        ClassPool pool = POOLS.get();
        for (Entry f : files) {
            try (InputStream in = f.openStream()) {
                if (!pool.read(in)) {
                    continue;
                }
            } catch (IOException | RuntimeException e) {
                continue;
            }
            for (int k = 0, n = pool.utf8Count(); k < n; k++) {
                String s = pool.utf8(k);
                if (line.matcher(s).find() || s.indexOf('/') >= 0 && line.matcher(s.replace('/', '.')).find()) {
                    return new PoolText(s, (pool.utf8Flags(k) & ClassPool.STRING_LITERAL) != 0);
                }
            }
        }
        return null;
    }
}

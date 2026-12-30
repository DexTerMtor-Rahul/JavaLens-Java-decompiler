package com.javalens.vfs;

import com.javalens.api.vfs.Archive;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;

/**
 * Memory accounting for open archives: how many archives and entries are mounted, and how many
 * bytes of archive data sit on the Java heap (nested archives inflated into memory).
 *
 * @param archives     mounted archives, nested ones included
 * @param entries      entries across all of them
 * @param heapDataBytes archive data held on the heap
 * @param treeBytes    estimated heap used by the entry trees
 */
public record VfsStats(int archives, long entries, long heapDataBytes, long treeBytes) {

    /**
     * Rough heap cost of one tree entry: node object, path string (shared with the ZIP listing),
     * path-table and list slots. Measured on FCUBS.ear (506,423 entries) after names stopped being
     * stored and files lost their child lists.
     */
    static final int BYTES_PER_ENTRY = 130;

    public static VfsStats of(Collection<Archive> roots) {
        int archives = 0;
        long entries = 0;
        long heap = 0;
        Deque<Archive> todo = new ArrayDeque<>(roots);
        while (!todo.isEmpty()) {
            Archive a = todo.poll();
            archives++;
            if (a instanceof TreeArchive t) {
                entries += t.entryCount();
                if (a instanceof ZipArchive z) {
                    heap += z.heapBytes();
                }
                todo.addAll(t.openedNested());
            }
        }
        return new VfsStats(archives, entries, heap, entries * BYTES_PER_ENTRY);
    }
}

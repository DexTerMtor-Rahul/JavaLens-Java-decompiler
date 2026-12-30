package com.javalens.core;

import com.javalens.api.vfs.Archive;
import com.javalens.index.IndexedArchive;
import com.javalens.index.Segment;
import com.javalens.index.WorkspaceIndex;
import com.javalens.vfs.VfsStats;

import javax.management.MBeanServer;
import javax.management.ObjectName;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Where memory and disk go: live heap after a GC, per-structure index bytes, archive data held on
 * the heap, the decompile cache, cache folders on disk, and optionally the top heap classes.
 */
public final class MemoryReport {
    private MemoryReport() {
    }

    /** Numbers behind the report, for tests and benchmarks. */
    public record Numbers(long heapUsed, long heapCommitted, long heapMax, long symbolTable, long strings, long trigrams,
                          long referencesHeap, int mappedSegments, long mappedBytes, VfsStats vfs, long decompileChars,
                          long indexDisk, long nestedDisk, long decompiledDisk) {
    }

    /** Runs a full GC, then collects the numbers. */
    public static Numbers measure(JavaLens lens) {
        gc();
        Runtime rt = Runtime.getRuntime();
        WorkspaceIndex idx = lens.workspace().index();
        long table = 0;
        long strings = 0;
        long tri = 0;
        long refs = 0;
        int mapped = 0;
        long mappedBytes = 0;
        for (IndexedArchive ia : idx.archives()) {
            Segment s = ia.segment();
            table += s.symbolTableBytes();
            strings += s.stringBytes();
            tri += s.trigramBytes();
            refs += s.referenceBytes();
            if (s.isCompact()) {
                mapped++;
                mappedBytes += s.mappedBytes();
            }
        }
        List<Archive> roots = new ArrayList<>(lens.workspace().roots());
        return new Numbers(rt.totalMemory() - rt.freeMemory(), rt.totalMemory(), rt.maxMemory(), table, strings, tri, refs,
                mapped, mappedBytes, VfsStats.of(roots), lens.decompiler().cache().memoryChars(),
                folderSize(lens.indexer().cache().dir()), folderSize(lens.home().nestedDir()),
                folderSize(lens.decompiler().cache().dir()));
    }

    public static String build(JavaLens lens, boolean histogram) {
        Numbers n = measure(lens);
        WorkspaceIndex idx = lens.workspace().index();
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.ROOT, "Heap (live after GC)   %s of %s committed, max %s%n", mb(n.heapUsed()),
                mb(n.heapCommitted()), mb(n.heapMax())));
        sb.append(String.format(Locale.ROOT, "Index                  %d archives, %,d classes, %,d symbols, %,d references%n",
                idx.archives().size(), idx.classCount(), idx.symbolCount(), idx.referenceCount()));
        sb.append(String.format(Locale.ROOT, "  memory-mapped        %s in %d of %d segments (paged in by the OS, not Java heap)%n",
                mb(n.mappedBytes()), n.mappedSegments(), idx.archives().size()));
        sb.append(String.format(Locale.ROOT, "  heap: symbol table   %s%n", mb(n.symbolTable())));
        sb.append(String.format(Locale.ROOT, "  heap: string pool    %s%n", mb(n.strings())));
        sb.append(String.format(Locale.ROOT, "  heap: trigrams       %s%n", mb(n.trigrams())));
        sb.append(String.format(Locale.ROOT, "  heap: references     %s%n", mb(n.referencesHeap())));
        VfsStats v = n.vfs();
        sb.append(String.format(Locale.ROOT, "Archives               %d mounted, %,d entries%n", v.archives(), v.entries()));
        sb.append(String.format(Locale.ROOT, "  archive data on heap %s (nested archives inflated in memory)%n", mb(v.heapDataBytes())));
        sb.append(String.format(Locale.ROOT, "  entry trees (est.)   %s%n", mb(v.treeBytes())));
        sb.append(String.format(Locale.ROOT, "Decompile cache        %s in memory%n", mb(n.decompileChars() * 2)));
        sb.append(String.format(Locale.ROOT, "Disk                   index %s, nested jars %s, decompiled %s%n", mb(n.indexDisk()),
                mb(n.nestedDisk()), mb(n.decompiledDisk())));
        if (histogram) {
            sb.append("Top heap classes:\n").append(histogram(15));
        }
        return sb.toString();
    }

    private static void gc() {
        for (int i = 0; i < 3; i++) {
            System.gc();
            try {
                Thread.sleep(150);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    /** The first {@code rows} lines of the JVM's class histogram (HotSpot diagnostic command). */
    public static String histogram(int rows) {
        try {
            MBeanServer server = ManagementFactory.getPlatformMBeanServer();
            Object out = server.invoke(new ObjectName("com.sun.management:type=DiagnosticCommand"), "gcClassHistogram",
                    new Object[]{new String[0]}, new String[]{String[].class.getName()});
            String[] lines = String.valueOf(out).split("\\R");
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < Math.min(lines.length, rows + 2); i++) {
                sb.append("  ").append(lines[i]).append('\n');
            }
            return sb.toString();
        } catch (Exception | LinkageError e) {
            return "  (class histogram unavailable: " + e.getMessage() + ")\n";
        }
    }

    static String mb(long bytes) {
        return String.format(Locale.ROOT, "%,.1f MB", bytes / 1e6);
    }

    static long folderSize(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) {
            return 0;
        }
        try (Stream<Path> s = Files.walk(dir)) {
            return s.filter(Files::isRegularFile).mapToLong(p -> {
                try {
                    return Files.size(p);
                } catch (IOException e) {
                    return 0;
                }
            }).sum();
        } catch (IOException e) {
            return 0;
        }
    }
}

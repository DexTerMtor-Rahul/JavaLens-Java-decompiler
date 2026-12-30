package com.javalens.decompiler;

import com.javalens.api.decompile.DecompileResult;
import com.javalens.api.decompile.LineMap;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Two-level cache of decompiled output: an LRU in memory, bounded by characters, and files on
 * disk keyed by (class bytes hash, engine, engine version, options), so reopening a class is
 * instant even after a restart.
 */
public final class DecompileCache {
    private final Path dir;
    private final long maxChars;
    private long chars;
    private final LinkedHashMap<String, DecompileResult> memory = new LinkedHashMap<>(256, 0.75f, true);

    public DecompileCache(Path dir, long maxChars) {
        this.dir = dir;
        this.maxChars = maxChars;
    }

    public static DecompileCache defaultCache() {
        return new DecompileCache(Path.of(System.getProperty("user.home"), ".javalens", "decompiled"), 16L << 20);
    }

    public static DecompileCache memoryOnly() {
        return new DecompileCache(null, 16L << 20);
    }

    public synchronized DecompileResult get(String key) {
        DecompileResult r = memory.get(key);
        if (r != null) {
            return r;
        }
        r = readDisk(key);
        if (r != null) {
            putMemory(key, r);
        }
        return r;
    }

    public void put(String key, DecompileResult r) {
        synchronized (this) {
            putMemory(key, r);
        }
        writeDisk(key, r);
    }

    private void putMemory(String key, DecompileResult r) {
        DecompileResult old = memory.put(key, r);
        if (old != null) {
            chars -= old.source().length();
        }
        chars += r.source().length();
        var it = memory.entrySet().iterator();
        while (chars > maxChars && it.hasNext()) {
            Map.Entry<String, DecompileResult> e = it.next();
            if (e.getKey().equals(key)) {
                continue;
            }
            chars -= e.getValue().source().length();
            it.remove();
        }
    }

    // ------------------------------------------------------------------ known failures

    /** Engines that ran out of time (with the budget they had) or failed, per cache key. */
    private final Map<String, long[]> failedBudget = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<String, String> failedReason = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Remembers that the engine of {@code key} could not decompile it within {@code budgetMillis}
     * ({@link Long#MAX_VALUE} for a failure no budget fixes), so the next request goes straight to
     * the fallback engine instead of waiting out the budget again. Time-outs are kept on disk.
     */
    public void putFailure(String key, String reason, long budgetMillis, boolean persist) {
        failedBudget.put(key, new long[]{budgetMillis});
        failedReason.put(key, reason);
        if (persist && dir != null) {
            try {
                Path f = failureFile(key);
                Files.createDirectories(f.getParent());
                Files.writeString(f, budgetMillis + "\n" + reason.replace('\n', ' '), StandardCharsets.UTF_8);
            } catch (IOException e) {
                // best effort
            }
        }
    }

    /** Why the engine of {@code key} is known to fail with a budget of {@code budgetMillis}, or null. */
    public String failure(String key, long budgetMillis) {
        long[] b = failedBudget.get(key);
        if (b == null && dir != null) {
            Path f = failureFile(key);
            if (Files.isRegularFile(f)) {
                try {
                    String all = Files.readString(f, StandardCharsets.UTF_8);
                    int nl = all.indexOf('\n');
                    b = new long[]{Long.parseLong(all.substring(0, nl))};
                    failedBudget.put(key, b);
                    failedReason.put(key, all.substring(nl + 1));
                } catch (IOException | RuntimeException e) {
                    return null;
                }
            }
        }
        // A bigger budget than the one it failed with deserves a new try.
        return b != null && b[0] >= budgetMillis ? failedReason.get(key) : null;
    }

    private Path failureFile(String key) {
        return dir.resolve(key.substring(0, 2)).resolve(key + ".fail");
    }

    /** Characters of decompiled source held in the in-memory LRU (2 bytes each on the heap at most). */
    public synchronized long memoryChars() {
        return chars;
    }

    /** Folder of the on-disk cache, or null when memory-only. */
    public Path dir() {
        return dir;
    }

    public synchronized void clearMemory() {
        memory.clear();
        chars = 0;
    }

    private Path file(String key) {
        return dir.resolve(key.substring(0, 2)).resolve(key + ".jls");
    }

    private DecompileResult readDisk(String key) {
        if (dir == null) {
            return null;
        }
        Path f = file(key);
        if (!Files.isRegularFile(f)) {
            return null;
        }
        try {
            try {
                // Recently used, for the least-recently-used cache cleanup.
                Files.setLastModifiedTime(f, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()));
            } catch (IOException e) {
                // best effort
            }
            String all = Files.readString(f, StandardCharsets.UTF_8);
            int nl1 = all.indexOf('\n');
            int nl2 = all.indexOf('\n', nl1 + 1);
            int nl3 = all.indexOf('\n', nl2 + 1);
            String engine = all.substring(0, nl1);
            long millis = Long.parseLong(all.substring(nl1 + 1, nl2));
            String mapLine = all.substring(nl2 + 1, nl3);
            int[] map = mapLine.isEmpty() ? new int[0]
                    : java.util.Arrays.stream(mapLine.split(",")).mapToInt(Integer::parseInt).toArray();
            int nWarn = Integer.parseInt(all.substring(nl3 + 1, all.indexOf('\n', nl3 + 1)));
            int p = all.indexOf('\n', nl3 + 1) + 1;
            List<String> warnings = new ArrayList<>();
            BufferedReader br = new BufferedReader(new StringReader(all.substring(p)));
            for (int i = 0; i < nWarn; i++) {
                String w = br.readLine();
                warnings.add(w);
                p += w.length() + 1;
            }
            return new DecompileResult(engine, all.substring(p), new LineMap(map), millis, warnings);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private void writeDisk(String key, DecompileResult r) {
        if (dir == null) {
            return;
        }
        try {
            Path f = file(key);
            Files.createDirectories(f.getParent());
            StringBuilder sb = new StringBuilder();
            sb.append(r.engineId()).append('\n').append(r.millis()).append('\n');
            int[] map = r.lineMap().toArray();
            for (int i = 0; i < map.length; i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append(map[i]);
            }
            sb.append('\n').append(r.warnings().size()).append('\n');
            for (String w : r.warnings()) {
                sb.append(w.replace('\n', ' ')).append('\n');
            }
            sb.append(r.source());
            Path tmp = f.resolveSibling(f.getFileName() + ".tmp" + Thread.currentThread().threadId());
            Files.writeString(tmp, sb, StandardCharsets.UTF_8);
            try {
                Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            // cache writes are best effort
        }
    }
}

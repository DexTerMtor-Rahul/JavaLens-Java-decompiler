package com.javalens.core;

import com.javalens.api.decompile.ClassRequest;
import com.javalens.api.decompile.DecompilerEngine;
import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.Entry;
import com.javalens.api.vfs.EntryKind;
import com.javalens.decompiler.DecompileService;
import com.javalens.vfs.ClassNames;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

/**
 * Turns class entries into {@link SourceDocument}s: groups a class with its inner classes,
 * resolves context classes from the workspace, runs the engine chain, and pre-warms neighbours.
 */
public final class SourceService {
    /** The largest classes of a big EAR take an engine about a minute. */
    public static final long PATIENCE_MS = 120_000;

    private final JavaLens lens;

    SourceService(JavaLens lens) {
        this.lens = lens;
    }

    /** The outer-class entry for {@code entry} (itself unless it is an inner class). */
    public Entry outerEntry(Entry entry) {
        String name = entry.name();
        int d = name.indexOf('$');
        if (entry.kind() != EntryKind.CLASS || d <= 0) {
            return entry;
        }
        String outer = name.substring(0, d) + ".class";
        Entry parent = entry.parent();
        if (parent != null) {
            for (Entry sib : parent.children()) {
                if (sib.name().equals(outer)) {
                    return sib;
                }
            }
        }
        return entry;
    }

    /** Builds the request: the outer class, every {@code Outer$*} class beside it, and a resolver. */
    public ClassRequest request(Entry classEntry, Map<String, String> options) throws IOException {
        Entry outer = outerEntry(classEntry);
        Archive archive = outer.archive();
        byte[] bytes = outer.open().readAll();
        String internal = archive.internalNameOf(outer);
        if (internal == null) {
            internal = ClassNames.internalName(bytes);
        }
        if (internal == null) {
            throw new IOException(outer.path() + " is not a valid class file");
        }
        Map<String, byte[]> inner = new LinkedHashMap<>();
        String prefix = outer.name().substring(0, outer.name().length() - ".class".length()) + "$";
        Entry parent = outer.parent();
        if (parent != null) {
            for (Entry sib : parent.children()) {
                if (sib.kind() == EntryKind.CLASS && sib.name().startsWith(prefix)) {
                    byte[] b = sib.open().readAll();
                    String n = ClassNames.internalName(b);
                    if (n != null) {
                        inner.put(n, b);
                    }
                }
            }
        }
        Workspace ws = lens.workspace();
        Map<String, byte[]> own = new LinkedHashMap<>(inner);
        own.put(internal, bytes);
        return new ClassRequest(internal, bytes, inner, n -> {
            byte[] b = own.get(n);
            return b != null ? b : ws.classBytes(n, archive);
        }, options);
    }

    /** Decompiles with the user's engine, falling back through the chain on failure. */
    public SourceDocument decompile(Entry classEntry, String engineId) throws IOException {
        return decompile(classEntry, engineId, 0, () -> false);
    }

    /**
     * For a user who wants to wait: engines that ran out of time on this class get up to {@link #PATIENCE_MS} each.
     *
     * @param stop true ends the wait with a {@link java.util.concurrent.CancellationException}
     */
    public SourceDocument decompilePatiently(Entry classEntry, String engineId, BooleanSupplier stop) throws IOException {
        return decompile(classEntry, engineId, PATIENCE_MS, stop);
    }

    private SourceDocument decompile(Entry classEntry, String engineId, long patience, BooleanSupplier stop) throws IOException {
        Entry outer = outerEntry(classEntry);
        ClassRequest req = request(outer, lens.settings().optionsFor(engineId));
        DecompileService.Outcome o = lens.decompiler().decompile(req, engineId, patience, stop);
        SourceDocument d = toDocument(outer, req, o);
        return lens.settings().realignEngines.contains(d.engineId()) ? realigned(d) : d;
    }

    /** The document padded so code sits on its original line numbers (see {@link LineRealigner}). */
    static SourceDocument realigned(SourceDocument d) {
        if (!d.java() || d.lineMap() == null || d.lineMap().isEmpty()) {
            return d;
        }
        LineRealigner.Result r = LineRealigner.realign(d.text(), d.lineMap());
        return new SourceDocument(d.archive(), d.entry(), d.internalName(), r.text(), r.lineMap(), d.engineId(),
                d.engineName(), d.millis(), d.fromCache(), d.failures(), d.classMajor(), d.java());
    }

    /** Decompiles with exactly one engine, for the compare view. */
    public SourceDocument decompileWith(Entry classEntry, String engineId) throws Exception {
        return decompileWith(classEntry, engineId, false, () -> false);
    }

    /**
     * The same for a user who may want to wait.
     *
     * @param patiently true to give the engine up to {@link #PATIENCE_MS}
     * @param stop      true ends the wait with a {@link java.util.concurrent.CancellationException}
     * @throws java.util.concurrent.TimeoutException when the engine needs more time than it gets
     */
    public SourceDocument decompileWith(Entry classEntry, String engineId, boolean patiently, BooleanSupplier stop) throws Exception {
        Entry outer = outerEntry(classEntry);
        ClassRequest req = request(outer, lens.settings().optionsFor(engineId));
        DecompileService.Outcome o = lens.decompiler().decompileWith(req, engineId, patiently ? PATIENCE_MS : 0, stop);
        return toDocument(outer, req, o);
    }

    private static SourceDocument toDocument(Entry outer, ClassRequest req, DecompileService.Outcome o) {
        DecompilerEngine e = o.engine();
        return new SourceDocument(outer.archive(), outer, req.internalName(), o.result().source(), o.result().lineMap(),
                e.id(), e.displayName(), o.fromCache() ? 0 : o.result().millis(), o.fromCache(), o.failures(),
                ClassNames.majorVersion(req.bytes()), e.producesJava());
    }

    /** Asynchronous decompile at the highest priority. */
    public CompletableFuture<SourceDocument> decompileAsync(Entry classEntry, String engineId) {
        return decompileAsync(classEntry, engineId, false);
    }

    /** @param again true to run engines that have failed on this class before, because the user asks for it */
    public CompletableFuture<SourceDocument> decompileAsync(Entry classEntry, String engineId, boolean again) {
        return lens.scheduler().submit(TaskScheduler.Priority.DECOMPILE, () -> decompile(classEntry, engineId, again ? PATIENCE_MS : 0, () -> false))
                .whenComplete((doc, err) -> {
                    if (doc != null && lens.settings().prewarmNeighbours) {
                        prewarm(doc.entry(), engineId);
                    }
                });
    }

    /** Decompiles other classes of the same package in the background so they open instantly. */
    public void prewarm(Entry outer, String engineId) {
        Entry parent = outer.parent();
        if (parent == null) {
            return;
        }
        List<Entry> siblings = parent.children().stream()
                .filter(e -> e.kind() == EntryKind.CLASS && !e.name().contains("$") && e != outer)
                .limit(12)
                .toList();
        for (Entry s : siblings) {
            lens.scheduler().run(TaskScheduler.Priority.PREWARM, () -> {
                try {
                    decompile(s, engineId);
                } catch (IOException | RuntimeException ignored) {
                    // pre-warming is opportunistic
                }
            });
        }
    }
}

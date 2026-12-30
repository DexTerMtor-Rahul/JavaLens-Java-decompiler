package com.javalens.core;

import com.javalens.api.vfs.Entry;
import com.javalens.api.vfs.EntryKind;
import com.javalens.index.IndexedArchive;
import com.javalens.index.query.SearchOptions;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.LineNumberNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.util.Textifier;
import org.objectweb.asm.util.TraceMethodVisitor;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/**
 * Searches method bodies for instruction sequences, e.g. {@code insn:INVOKESTATIC Runtime.exec}
 * or {@code insn:NEW Socket; DUP}. Each pattern is matched against the instruction text
 * (mnemonic plus operands, case-insensitive substring); patterns separated by {@code ;} must
 * appear on consecutive instructions.
 *
 * <p>Classes are read side by side, but hits always come in the order of the archives.
 */
public final class InstructionSearch {
    /** Classes looked at in one go by one thread. */
    private static final int CHUNK = 100;

    /** A match: class, method and the matching instruction text. */
    public record Hit(IndexedArchive archive, String entryPath, String owner, String method, String desc, int line, String insn) {
    }

    /** What one rule of a scan found. */
    public record Finding(String rule, Hit hit) {
    }

    /** Receives hits as they are found, from the thread that searches. */
    public interface Sink<T> {
        void hits(List<T> hits);

        /** {@code done} of {@code total} classes were looked at. */
        default void progress(int done, int total) {
        }
    }

    /**
     * @param hits       how many were given to the sink
     * @param classes    classes looked at
     * @param unreadable class files that could not be read; they are left out
     * @param truncated  there are more hits than were asked for
     */
    public record Summary(int hits, int classes, int unreadable, boolean truncated, boolean cancelled, long millis) {
    }

    private InstructionSearch() {
    }

    public static List<Hit> search(List<IndexedArchive> archives, String pattern, boolean includeLibraries, int limit,
                                   BooleanSupplier cancelled) {
        List<Hit> out = new ArrayList<>();
        if (search(archives, pattern, new SearchOptions(limit, includeLibraries), cancelled, out::addAll).cancelled()) {
            throw new CancellationException();
        }
        return out;
    }

    /** Finds up to {@code opts.limit()} places with instructions like {@code pattern}. */
    public static Summary search(List<IndexedArchive> archives, String pattern, SearchOptions opts, BooleanSupplier cancelled, Sink<Hit> sink) {
        List<String> parts = new ArrayList<>();
        for (String p : pattern.split(";")) {
            if (!p.isBlank()) {
                parts.add(p.strip().toLowerCase(Locale.ROOT).replace('/', '.'));
            }
        }
        if (parts.isEmpty()) {
            return new Summary(0, 0, 0, false, false, 0);
        }
        AtomicInteger left = new AtomicInteger(opts.limit());
        return run(archives, opts, cancelled, (ia, e, bytes) -> scan(ia, e, bytes, parts, opts.limit() + 1), h -> left.getAndDecrement() > 0,
                () -> left.get() < 0, sink);
    }

    /**
     * Runs several single-instruction rules in one pass over the workspace (rule name → pattern);
     * at most {@code limitPerRule} hits per rule.
     */
    public static Map<String, List<Hit>> scanRules(List<IndexedArchive> archives, Map<String, String> rules,
                                                   boolean includeLibraries, int limitPerRule, BooleanSupplier cancelled) {
        Map<String, List<Hit>> out = new LinkedHashMap<>();
        rules.keySet().forEach(k -> out.put(k, new ArrayList<>()));
        if (scanRules(archives, rules, new SearchOptions(limitPerRule, includeLibraries), cancelled,
                found -> found.forEach(f -> out.get(f.rule()).add(f.hit()))).cancelled()) {
            throw new CancellationException();
        }
        return out;
    }

    /** As above, with up to {@code opts.limit()} hits for each rule. Names in the patterns are written as in Java. */
    public static Summary scanRules(List<IndexedArchive> archives, Map<String, String> rules, SearchOptions opts, BooleanSupplier cancelled,
                                    Sink<Finding> sink) {
        List<Rule> list = rules.entrySet().stream().map(r -> Rule.of(r.getKey(), r.getValue())).toList();
        Map<String, Integer> found = new HashMap<>();
        return run(archives, opts, cancelled, (ia, e, bytes) -> scan(ia, e, bytes, list),
                f -> found.merge(f.rule(), 1, Integer::sum) <= opts.limit(), () -> false, sink);
    }

    /**
     * @param text   what the instruction has to contain, in small letters
     * @param needed what the class file has to contain for that: the names of the class and the method called
     */
    private record Rule(String name, String text, List<byte[]> needed) {
        static Rule of(String name, String pattern) {
            String dotted = pattern.replace('/', '.');
            int member = dotted.lastIndexOf('.');
            List<byte[]> needed = new ArrayList<>();
            for (String part : List.of(dotted.substring(0, Math.max(0, member)).replace('.', '/'), dotted.substring(member + 1))) {
                if (!part.isEmpty()) {
                    needed.add(part.getBytes(StandardCharsets.UTF_8));
                }
            }
            return new Rule(name, dotted.toLowerCase(Locale.ROOT), needed);
        }

        boolean isPossibleIn(byte[] classFile) {
            return needed.stream().allMatch(n -> contains(classFile, n));
        }
    }

    private static boolean contains(byte[] all, byte[] part) {
        for (int i = 0; i <= all.length - part.length; i++) {
            int k = 0;
            while (k < part.length && all[i + k] == part[k]) {
                k++;
            }
            if (k == part.length) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ all classes

    private interface Scan<T> {
        List<T> of(IndexedArchive ia, Entry e, byte[] bytes);
    }

    private record ClassFile(IndexedArchive archive, Entry entry) {
    }

    /**
     * @param keep false for a hit that is one too many
     * @param full true when no more hits are wanted
     */
    private static <T> Summary run(List<IndexedArchive> archives, SearchOptions opts, BooleanSupplier cancelled, Scan<T> scan,
                                   Predicate<T> keep, BooleanSupplier full, Sink<T> sink) {
        long t0 = System.nanoTime();
        List<ClassFile> files = new ArrayList<>();
        for (IndexedArchive ia : archives) {
            if (opts.accepts(ia)) {
                for (Entry e : ia.archive().allEntries()) {
                    if (e.kind() == EntryKind.CLASS && opts.accepts(ia, e.path()) && ia.archive().internalNameOf(e) != null) {
                        files.add(new ClassFile(ia, e));
                    }
                }
            }
        }
        AtomicInteger unreadable = new AtomicInteger();
        int threads = Math.max(2, Runtime.getRuntime().availableProcessors() - 1);
        ExecutorService pool = Executors.newFixedThreadPool(threads, r -> {
            Thread t = new Thread(r, "javalens-bytecode-search");
            t.setDaemon(true);
            t.setPriority(Thread.NORM_PRIORITY - 1);
            return t;
        });
        int hits = 0;
        int done = 0;
        boolean truncated = false;
        Deque<Future<List<T>>> running = new ArrayDeque<>();
        try {
            int next = 0;
            while ((next < files.size() || !running.isEmpty()) && !cancelled.getAsBoolean() && !full.getAsBoolean()) {
                while (next < files.size() && running.size() < threads * 3) {
                    List<ClassFile> chunk = files.subList(next, Math.min(files.size(), next + CHUNK));
                    running.add(pool.submit(() -> {
                        List<T> found = new ArrayList<>();
                        for (ClassFile f : chunk) {
                            if (cancelled.getAsBoolean()) {
                                break;
                            }
                            try {
                                found.addAll(scan.of(f.archive(), f.entry(), f.entry().open().readAll()));
                            } catch (IOException | RuntimeException ex) {
                                unreadable.incrementAndGet();
                            }
                        }
                        return found;
                    }));
                    next += chunk.size();
                }
                List<T> found = running.remove().get();
                List<T> kept = found.stream().filter(keep).toList();
                truncated |= kept.size() < found.size();
                hits += kept.size();
                if (!kept.isEmpty()) {
                    sink.hits(kept);
                }
                done = Math.min(files.size(), done + CHUNK);
                sink.progress(done, files.size());
            }
            return new Summary(hits, done, unreadable.get(), truncated, cancelled.getAsBoolean(), (System.nanoTime() - t0) / 1_000_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Summary(hits, done, unreadable.get(), truncated, true, (System.nanoTime() - t0) / 1_000_000);
        } catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause());
        } finally {
            pool.shutdownNow();
        }
    }

    // ------------------------------------------------------------------ one class

    private static List<Finding> scan(IndexedArchive ia, Entry e, byte[] bytes, List<Rule> rules) {
        List<Rule> possible = rules.stream().filter(r -> r.isPossibleIn(bytes)).toList();
        List<Finding> out = new ArrayList<>();
        if (possible.isEmpty()) {
            return out;
        }
        ClassNode cn = read(bytes);
        Instructions text = new Instructions();
        for (MethodNode mn : cn.methods) {
            int line = 0;
            for (AbstractInsnNode insn : mn.instructions) {
                if (insn instanceof LineNumberNode ln) {
                    line = ln.line;
                }
                if (!(insn instanceof MethodInsnNode)) {
                    continue;
                }
                String t = text.of(insn);
                String lower = t.toLowerCase(Locale.ROOT);
                for (Rule r : possible) {
                    if (lower.contains(r.text())) {
                        out.add(new Finding(r.name(), new Hit(ia, e.path(), cn.name, mn.name, mn.desc, line, t)));
                    }
                }
            }
        }
        return out;
    }

    private static List<Hit> scan(IndexedArchive ia, Entry e, byte[] bytes, List<String> parts, int limit) {
        List<Hit> out = new ArrayList<>();
        ClassNode cn = read(bytes);
        Instructions text = new Instructions();
        for (MethodNode mn : cn.methods) {
            List<String> texts = new ArrayList<>();
            List<Integer> lines = new ArrayList<>();
            int line = 0;
            for (AbstractInsnNode insn : mn.instructions) {
                if (insn instanceof LineNumberNode ln) {
                    line = ln.line;
                }
                if (insn.getOpcode() >= 0) {
                    texts.add(text.of(insn));
                    lines.add(line);
                }
            }
            for (int i = 0; i + parts.size() <= texts.size(); i++) {
                boolean ok = true;
                for (int k = 0; k < parts.size() && ok; k++) {
                    ok = texts.get(i + k).toLowerCase(Locale.ROOT).contains(parts.get(k));
                }
                if (ok) {
                    out.add(new Hit(ia, e.path(), cn.name, mn.name, mn.desc, lines.get(i), texts.get(i)));
                    if (out.size() >= limit) {
                        return out;
                    }
                }
            }
        }
        return out;
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode cn = new ClassNode();
        new ClassReader(bytes).accept(cn, ClassReader.SKIP_FRAMES);
        return cn;
    }

    /** Writes instructions as text, with dots in the names of classes. */
    private static final class Instructions {
        private final Textifier printer = new Textifier();
        private final TraceMethodVisitor visitor = new TraceMethodVisitor(printer);

        String of(AbstractInsnNode insn) {
            insn.accept(visitor);
            StringWriter w = new StringWriter();
            printer.print(new PrintWriter(w));
            printer.getText().clear();
            return w.toString().strip().replace('/', '.');
        }
    }
}

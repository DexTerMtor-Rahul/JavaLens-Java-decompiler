package com.javalens.engine.vineflower;

import com.javalens.api.decompile.ClassRequest;
import com.javalens.api.decompile.DecompileResult;
import com.javalens.api.decompile.DecompilerEngine;
import com.javalens.api.decompile.LineMap;
import org.jetbrains.java.decompiler.main.DecompilerContext;
import org.jetbrains.java.decompiler.main.Fernflower;
import org.jetbrains.java.decompiler.main.decompiler.CancelationManager;
import org.jetbrains.java.decompiler.main.extern.IContextSource;
import org.jetbrains.java.decompiler.main.extern.IFernflowerLogger;
import org.jetbrains.java.decompiler.main.extern.IFernflowerPreferences;
import org.jetbrains.java.decompiler.main.extern.IResultSaver;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.Manifest;

/**
 * Vineflower, the actively maintained Fernflower fork: the default engine. Classes are fed from
 * memory; other workspace classes are offered as a lazy library, so generics and imports resolve
 * without loading the whole classpath.
 */
public final class VineflowerEngine implements DecompilerEngine {

    private static final String VERSION = readVersion();

    static {
        // Vineflower works on threads of its own, which an interrupt of ours doesn't reach. It asks
        // here between its steps instead, and each run has a logger of its own that knows the answer.
        CancelationManager.setCancelationChecker(() -> {
            if (DecompilerContext.getCurrentContext() != null && DecompilerContext.getLogger() instanceof RunLogger run) {
                run.check();
            }
        });
    }

    @Override
    public String id() {
        return "vineflower";
    }

    @Override
    public String displayName() {
        return "Vineflower";
    }

    @Override
    public String version() {
        return VERSION;
    }

    @Override
    public int fallbackOrder() {
        return 10;
    }

    @Override
    public List<EngineOption> options() {
        return List.of(
                new EngineOption(IFernflowerPreferences.DECOMPILE_GENERIC_SIGNATURES, "Decompile generic signatures", "1", ""),
                new EngineOption(IFernflowerPreferences.REMOVE_SYNTHETIC, "Hide synthetic members", "1", ""),
                new EngineOption(IFernflowerPreferences.REMOVE_BRIDGE, "Hide bridge methods", "1", ""),
                new EngineOption(IFernflowerPreferences.USE_DEBUG_VAR_NAMES, "Use local variable names from debug info", "1", ""),
                new EngineOption(IFernflowerPreferences.PATTERN_MATCHING, "Pattern matching", "1", ""),
                new EngineOption(IFernflowerPreferences.SWITCH_EXPRESSIONS, "Switch expressions", "1", ""),
                new EngineOption(IFernflowerPreferences.LAMBDA_TO_ANONYMOUS_CLASS, "Lambdas as anonymous classes", "0", ""),
                new EngineOption(IFernflowerPreferences.ASCII_STRING_CHARACTERS, "Escape non-ASCII in strings", "0", ""));
    }

    @Override
    public DecompileResult decompile(ClassRequest request) throws Exception {
        long t0 = System.nanoTime();
        Map<String, Object> opts = new HashMap<>();
        for (EngineOption o : options()) {
            opts.put(o.key(), o.defaultValue());
        }
        opts.put(IFernflowerPreferences.BYTECODE_SOURCE_MAPPING, "1");
        opts.put(IFernflowerPreferences.INDENT_STRING, "    ");
        opts.put(IFernflowerPreferences.NEW_LINE_SEPARATOR, "1");
        opts.put(IFernflowerPreferences.LOG_LEVEL, "warn");
        opts.put(IFernflowerPreferences.THREADS, "1");
        opts.put(IFernflowerPreferences.MAX_PROCESSING_METHOD, "15");
        opts.put("dump-bytecode-on-error", "1");
        opts.put("dump-exception-on-error", "0");
        opts.putAll(request.options());

        List<String> warnings = new ArrayList<>();
        Capture capture = new Capture();
        RunLogger logger = new RunLogger(warnings);

        Map<String, byte[]> own = new LinkedHashMap<>();
        own.put(request.internalName(), request.bytes());
        own.putAll(request.innerClasses());

        Fernflower ff = new Fernflower(NoopSaver.INSTANCE, opts, logger);
        try {
            ff.addSource(new MemorySource("javalens-input", own, capture));
            ff.addLibrary(new LazyLibrary(request));
            ff.decompileContext();
        } finally {
            logger.over = true;
            ff.clearContext();
        }
        String src = capture.content.get(request.internalName());
        if (src == null) {
            throw new IllegalStateException("Vineflower produced no output for " + request.internalName()
                    + (warnings.isEmpty() ? "" : ": " + warnings.get(0)));
        }
        LineMap map = toLineMap(src, capture.mapping.get(request.internalName()));
        return new DecompileResult(id(), src, map, (System.nanoTime() - t0) / 1_000_000, warnings);
    }

    private static final class RunLogger extends IFernflowerLogger {
        private final List<String> warnings;
        /** Finished or no longer waited for. */
        volatile boolean over;
        /** Goes through the methods and waits for the thread that works on one. */
        private volatile Thread leader;

        RunLogger(List<String> warnings) {
            this.warnings = warnings;
        }

        void check() {
            if (over) {
                Thread.currentThread().setUncaughtExceptionHandler((t, e) -> { }); // it ends one of Vineflower's own threads
                if (leader != null && leader != Thread.currentThread()) {
                    leader.interrupt();
                }
                CancelationManager.cancel();
            }
        }

        /** A stopped method doesn't stop the class: Vineflower would go on with the next one. */
        @Override
        public void startMethod(String name) {
            leader = Thread.currentThread();
            check();
        }

        @Override
        public void writeMessage(String message, Severity severity) {
            if (severity == Severity.WARN || severity == Severity.ERROR) {
                warnings.add(message);
            }
        }

        @Override
        public void writeMessage(String message, Severity severity, Throwable t) {
            writeMessage(message + (t == null ? "" : ": " + t), severity);
        }
    }

    /** Vineflower's mapping holds pairs (original line, 1-based output line). */
    static LineMap toLineMap(String src, int[] mapping) {
        int lines = (int) src.chars().filter(c -> c == '\n').count() + 1;
        if (mapping == null) {
            return new LineMap(new int[lines]);
        }
        int[][] pairs = new int[mapping.length / 2][];
        for (int i = 0; i + 1 < mapping.length; i += 2) {
            pairs[i / 2] = new int[]{mapping[i + 1], mapping[i]};
        }
        return LineMap.fromPairs(lines, pairs);
    }

    /**
     * Version of the bundled Vineflower. Kept as a constant: in a merged (fat) jar the package
     * manifest belongs to JavaLens, not to Vineflower. Update together with libs.versions.toml.
     */
    private static String readVersion() {
        return "1.12.0";
    }

    /** Collects output for the classes we asked for. */
    private static final class Capture implements IContextSource.IOutputSink {
        final Map<String, String> content = new HashMap<>();
        final Map<String, int[]> mapping = new HashMap<>();

        @Override
        public void begin() {
        }

        @Override
        public void acceptClass(String qualifiedName, String fileName, String text, int[] map) {
            content.put(qualifiedName, text);
            mapping.put(qualifiedName, map);
        }

        @Override
        public void acceptDirectory(String directory) {
        }

        @Override
        public void acceptOther(String path) {
        }

        @Override
        public void close() {
        }
    }

    /** The classes to decompile, held in memory. */
    private record MemorySource(String name, Map<String, byte[]> classes, Capture capture) implements IContextSource {
        @Override
        public String getName() {
            return name;
        }

        @Override
        public Entries getEntries() {
            List<Entry> entries = new ArrayList<>();
            for (String n : classes.keySet()) {
                entries.add(Entry.atBase(n));
            }
            return new Entries(entries, List.of(), List.of());
        }

        @Override
        public InputStream getInputStream(String resource) {
            String n = resource.endsWith(".class") ? resource.substring(0, resource.length() - 6) : resource;
            byte[] b = classes.get(n);
            return b == null ? null : new ByteArrayInputStream(b);
        }

        @Override
        public IOutputSink createOutputSink(IResultSaver saver) {
            return capture;
        }
    }

    /** Every other workspace class, resolved on demand by name. */
    private record LazyLibrary(ClassRequest request) implements IContextSource {
        @Override
        public String getName() {
            return "javalens-workspace";
        }

        @Override
        public Entries getEntries() {
            return Entries.EMPTY;
        }

        @Override
        public boolean isLazy() {
            return true;
        }

        @Override
        public byte[] getClassBytes(String className) {
            return request.provider().classBytes(className);
        }

        @Override
        public boolean hasClass(String className) {
            return request.provider().classBytes(className) != null;
        }

        @Override
        public InputStream getInputStream(String resource) {
            String n = resource.endsWith(".class") ? resource.substring(0, resource.length() - 6) : resource;
            byte[] b = request.provider().classBytes(n);
            return b == null ? null : new ByteArrayInputStream(b);
        }
    }

    private enum NoopSaver implements IResultSaver {
        INSTANCE;

        @Override
        public void saveFolder(String path) {
        }

        @Override
        public void copyFile(String source, String path, String entryName) {
        }

        @Override
        public void saveClassFile(String path, String qualifiedName, String entryName, String content, int[] mapping) {
        }

        @Override
        public void createArchive(String path, String archiveName, Manifest manifest) {
        }

        @Override
        public void saveDirEntry(String path, String archiveName, String entryName) {
        }

        @Override
        public void copyEntry(String source, String path, String archiveName, String entry) {
        }

        @Override
        public void saveClassEntry(String path, String archiveName, String qualifiedName, String entryName, String content) {
        }

        @Override
        public void closeArchive(String path, String archiveName) {
        }
    }
}

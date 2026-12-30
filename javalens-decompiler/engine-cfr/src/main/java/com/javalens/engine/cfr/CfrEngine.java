package com.javalens.engine.cfr;

import com.javalens.api.decompile.ClassRequest;
import com.javalens.api.decompile.DecompileResult;
import com.javalens.api.decompile.DecompilerEngine;
import com.javalens.api.decompile.LineMap;
import org.benf.cfr.reader.api.CfrDriver;
import org.benf.cfr.reader.api.ClassFileSource;
import org.benf.cfr.reader.api.OutputSinkFactory;
import org.benf.cfr.reader.api.SinkReturns;
import org.benf.cfr.reader.bytecode.analysis.parse.utils.Pair;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;

/** CFR: robust on unusual or obfuscated bytecode. First fallback after Vineflower. */
public final class CfrEngine implements DecompilerEngine {

    @Override
    public String id() {
        return "cfr";
    }

    @Override
    public String displayName() {
        return "CFR";
    }

    @Override
    public String version() {
        return "0.152";
    }

    @Override
    public int fallbackOrder() {
        return 20;
    }

    @Override
    public List<EngineOption> options() {
        return List.of(
                new EngineOption("decodelambdas", "Decode lambdas", "true", ""),
                new EngineOption("sugarenums", "Resugar enums", "true", ""),
                new EngineOption("sugarasserts", "Resugar asserts", "true", ""),
                new EngineOption("decodestringswitch", "Decode string switch", "true", ""),
                new EngineOption("renamedupmembers", "Rename duplicate members", "false", ""),
                new EngineOption("hidelangimports", "Hide java.lang imports", "true", ""),
                new EngineOption("comments", "Emit CFR comments", "false", ""));
    }

    @Override
    public DecompileResult decompile(ClassRequest request) throws Exception {
        long t0 = System.nanoTime();
        Map<String, byte[]> own = new HashMap<>();
        own.put(request.internalName(), request.bytes());
        own.putAll(request.innerClasses());

        StringBuilder java = new StringBuilder();
        List<String> warnings = new ArrayList<>();
        List<SinkReturns.LineNumberMapping> lineMaps = new ArrayList<>();

        ClassFileSource source = new ClassFileSource() {
            @Override
            public void informAnalysisRelativePathDetail(String usePath, String classFilePath) {
            }

            @Override
            public Collection<String> addJar(String jarPath) {
                return List.of();
            }

            @Override
            public String getPossiblyRenamedPath(String path) {
                return path;
            }

            @Override
            public Pair<byte[], String> getClassFileContent(String path) throws IOException {
                String n = path.endsWith(".class") ? path.substring(0, path.length() - 6) : path;
                byte[] b = own.get(n);
                if (b == null) {
                    b = request.provider().classBytes(n);
                }
                if (b == null) {
                    throw new IOException("No such class: " + n);
                }
                return Pair.make(b, path);
            }
        };

        OutputSinkFactory sinks = new OutputSinkFactory() {
            @Override
            public List<SinkClass> getSupportedSinks(SinkType sinkType, Collection<SinkClass> available) {
                if (sinkType == SinkType.LINENUMBER && available.contains(SinkClass.LINE_NUMBER_MAPPING)) {
                    return List.of(SinkClass.LINE_NUMBER_MAPPING);
                }
                if (sinkType == SinkType.JAVA && available.contains(SinkClass.DECOMPILED)) {
                    return List.of(SinkClass.DECOMPILED, SinkClass.STRING);
                }
                return List.of(SinkClass.STRING);
            }

            @Override
            @SuppressWarnings("unchecked")
            public <T> Sink<T> getSink(SinkType sinkType, SinkClass sinkClass) {
                return switch (sinkType) {
                    case JAVA -> sinkClass == SinkClass.DECOMPILED
                            ? x -> java.append(((SinkReturns.Decompiled) x).getJava())
                            : x -> java.append(x);
                    case LINENUMBER -> x -> {
                        if (x instanceof SinkReturns.LineNumberMapping m) {
                            lineMaps.add(m);
                        }
                    };
                    case EXCEPTION -> x -> warnings.add(String.valueOf(x instanceof SinkReturns.ExceptionMessage em
                            ? em.getMessage() : x));
                    default -> x -> {
                    };
                };
            }
        };

        Map<String, String> options = new HashMap<>();
        for (EngineOption o : options()) {
            options.put(o.key(), o.defaultValue());
        }
        options.put("trackbytecodeloc", "true");
        options.put("silent", "true");
        options.putAll(request.options());

        CfrDriver driver = new CfrDriver.Builder()
                .withOverrideClassFileSource(source)
                .withOutputSink(sinks)
                .withOptions(options)
                .build();
        driver.analyse(List.of(request.internalName() + ".class"));

        String src = java.toString();
        if (src.isBlank()) {
            throw new IllegalStateException("CFR produced no output for " + request.internalName()
                    + (warnings.isEmpty() ? "" : ": " + warnings.get(0)));
        }
        return new DecompileResult(id(), src, toLineMap(src, lineMaps), (System.nanoTime() - t0) / 1_000_000, warnings);
    }

    /** Joins CFR's two maps on bytecode offset: offset → output line and offset → original line. */
    static LineMap toLineMap(String src, List<SinkReturns.LineNumberMapping> maps) {
        int lines = (int) src.chars().filter(c -> c == '\n').count() + 1;
        List<int[]> pairs = new ArrayList<>();
        for (SinkReturns.LineNumberMapping m : maps) {
            NavigableMap<Integer, Integer> out = m.getMappings();
            NavigableMap<Integer, Integer> orig = m.getClassFileMappings();
            if (out == null || orig == null) {
                continue;
            }
            for (Map.Entry<Integer, Integer> e : out.entrySet()) {
                Map.Entry<Integer, Integer> o = orig.floorEntry(e.getKey());
                if (o != null) {
                    pairs.add(new int[]{e.getValue(), o.getValue()});
                }
            }
        }
        // Prefer the smallest original line for each output line.
        pairs.sort((a, b) -> a[0] != b[0] ? Integer.compare(a[0], b[0]) : Integer.compare(a[1], b[1]));
        return LineMap.fromPairs(lines, pairs.toArray(new int[0][]));
    }
}

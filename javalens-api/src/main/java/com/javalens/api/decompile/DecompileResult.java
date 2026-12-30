package com.javalens.api.decompile;

import java.util.List;

/**
 * Output of a {@link DecompilerEngine}.
 *
 * @param engineId engine that produced the source
 * @param source   the source text (Java, or disassembly for the bytecode engine)
 * @param lineMap  output line → original line
 * @param millis   time spent
 * @param warnings non-fatal problems, e.g. methods that could not be decompiled
 */
public record DecompileResult(String engineId, String source, LineMap lineMap, long millis, List<String> warnings) {
    public DecompileResult {
        warnings = List.copyOf(warnings);
        lineMap = lineMap == null ? LineMap.EMPTY : lineMap;
    }

    public DecompileResult withMillis(long ms) {
        return new DecompileResult(engineId, source, lineMap, ms, warnings);
    }
}

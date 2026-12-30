package com.javalens.api.decompile;

import java.util.List;

/**
 * A decompiler behind one contract. Engines are discovered with {@link java.util.ServiceLoader}
 * and must be safe to call from several threads.
 */
public interface DecompilerEngine {

    /** Stable id, e.g. {@code vineflower}. */
    String id();

    /** Name for menus, e.g. {@code Vineflower}. */
    String displayName();

    String version();

    /** Lower runs first in the default fallback chain. */
    int fallbackOrder();

    /** True when output is Java source; false for disassembly views. */
    default boolean producesJava() {
        return true;
    }

    /** Options the user can change, shown on the settings page. */
    default List<EngineOption> options() {
        return List.of();
    }

    DecompileResult decompile(ClassRequest request) throws Exception;

    /** A configurable engine option. */
    record EngineOption(String key, String label, String defaultValue, String description) {
    }
}

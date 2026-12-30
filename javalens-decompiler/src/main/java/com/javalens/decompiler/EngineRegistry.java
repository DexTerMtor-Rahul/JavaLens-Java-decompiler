package com.javalens.decompiler;

import com.javalens.api.decompile.DecompilerEngine;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.ServiceLoader;

/** Engines found with {@link ServiceLoader}, ordered by their fallback position. */
public final class EngineRegistry {
    private final List<DecompilerEngine> engines;

    public EngineRegistry(ClassLoader loader) {
        List<DecompilerEngine> list = new ArrayList<>();
        ServiceLoader.load(DecompilerEngine.class, loader).forEach(list::add);
        list.sort(Comparator.comparingInt(DecompilerEngine::fallbackOrder));
        this.engines = List.copyOf(list);
    }

    public EngineRegistry(List<DecompilerEngine> engines) {
        List<DecompilerEngine> list = new ArrayList<>(engines);
        list.sort(Comparator.comparingInt(DecompilerEngine::fallbackOrder));
        this.engines = List.copyOf(list);
    }

    public static EngineRegistry load() {
        return new EngineRegistry(EngineRegistry.class.getClassLoader());
    }

    public List<DecompilerEngine> all() {
        return engines;
    }

    /** Engines producing Java source, in fallback order. */
    public List<DecompilerEngine> javaEngines() {
        return engines.stream().filter(DecompilerEngine::producesJava).toList();
    }

    public Optional<DecompilerEngine> byId(String id) {
        return engines.stream().filter(e -> e.id().equals(id)).findFirst();
    }

    /** The default engine: the first Java engine, or the first engine of any kind. */
    public DecompilerEngine defaultEngine() {
        return javaEngines().stream().findFirst().orElse(engines.isEmpty() ? null : engines.get(0));
    }

    /** {@code preferred} first, then every other engine in fallback order. */
    public List<DecompilerEngine> chain(String preferred) {
        List<DecompilerEngine> out = new ArrayList<>();
        byId(preferred).ifPresent(out::add);
        for (DecompilerEngine e : engines) {
            if (!out.contains(e)) {
                out.add(e);
            }
        }
        return out;
    }
}

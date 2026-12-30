package com.javalens.api.decompile;

import java.util.Map;

/**
 * A request to decompile one outer class together with its inner classes.
 *
 * @param internalName outer class internal name, e.g. {@code com/acme/order/service/OrderService}
 * @param bytes        bytes of the outer class
 * @param innerClasses internal name → bytes for every inner/anonymous class of the outer class
 * @param provider     resolves any other class from the workspace
 * @param options      engine-specific option overrides
 */
public record ClassRequest(String internalName, byte[] bytes, Map<String, byte[]> innerClasses,
                           ClassBytesProvider provider, Map<String, String> options) {
    public ClassRequest {
        innerClasses = Map.copyOf(innerClasses);
        options = Map.copyOf(options);
        provider = provider == null ? ClassBytesProvider.NONE : provider;
    }

    public static ClassRequest of(String internalName, byte[] bytes) {
        return new ClassRequest(internalName, bytes, Map.of(), ClassBytesProvider.NONE, Map.of());
    }

    public String simpleName() {
        int i = internalName.lastIndexOf('/');
        return internalName.substring(i + 1);
    }
}

package com.javalens.api.decompile;

/** Resolves class bytes by internal name from the workspace, for engines that need context. */
@FunctionalInterface
public interface ClassBytesProvider {

    /** Bytes of {@code internalName} (e.g. {@code java/util/List}), or null when unknown. */
    byte[] classBytes(String internalName);

    ClassBytesProvider NONE = name -> null;
}

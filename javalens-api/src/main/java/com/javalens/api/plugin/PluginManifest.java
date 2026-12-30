package com.javalens.api.plugin;

/** Identity of a plugin jar, read from {@code META-INF/javalens-plugin.properties}. */
public record PluginManifest(String id, String name, String version, int apiVersion) {

    /** API version this build of JavaLens implements. */
    public static final int CURRENT_API_VERSION = 1;

    public boolean isCompatible() {
        return apiVersion == CURRENT_API_VERSION;
    }
}

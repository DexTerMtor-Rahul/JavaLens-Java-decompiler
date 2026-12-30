package com.javalens.core;

import com.javalens.api.plugin.PluginManifest;

import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.jar.JarFile;
import java.util.stream.Stream;

/**
 * Loads plugin jars from {@code ~/.javalens/plugins}. Each jar declares itself in
 * {@code META-INF/javalens-plugin.properties} (id, name, version, apiVersion) and contributes
 * engines, archive handlers and other SPIs through {@link java.util.ServiceLoader}.
 */
public final class PluginLoader {

    /** A discovered plugin and whether it was loaded. */
    public record Plugin(Path jar, PluginManifest manifest, boolean loaded, String problem) {
    }

    private final List<Plugin> plugins = new ArrayList<>();
    private final ClassLoader loader;

    public PluginLoader(Path dir, ClassLoader parent) {
        List<URL> urls = new ArrayList<>();
        if (dir != null && Files.isDirectory(dir)) {
            try (Stream<Path> s = Files.list(dir)) {
                for (Path jar : (Iterable<Path>) s.filter(p -> p.toString().endsWith(".jar")).sorted()::iterator) {
                    Plugin p = inspect(jar);
                    plugins.add(p);
                    if (p.loaded()) {
                        try {
                            urls.add(jar.toUri().toURL());
                        } catch (MalformedURLException e) {
                            // skip
                        }
                    }
                }
            } catch (IOException e) {
                // no plugins
            }
        }
        this.loader = urls.isEmpty() ? parent : new URLClassLoader("javalens-plugins", urls.toArray(URL[]::new), parent);
    }

    private static Plugin inspect(Path jar) {
        try (JarFile jf = new JarFile(jar.toFile())) {
            var e = jf.getEntry("META-INF/javalens-plugin.properties");
            if (e == null) {
                return new Plugin(jar, null, false, "missing META-INF/javalens-plugin.properties");
            }
            Properties p = new Properties();
            try (InputStream in = jf.getInputStream(e)) {
                p.load(in);
            }
            PluginManifest m = new PluginManifest(p.getProperty("id", jar.getFileName().toString()),
                    p.getProperty("name", p.getProperty("id", "")), p.getProperty("version", "0"),
                    Integer.parseInt(p.getProperty("apiVersion", "0").trim()));
            if (!m.isCompatible()) {
                return new Plugin(jar, m, false, "needs API " + m.apiVersion() + ", this build provides "
                        + PluginManifest.CURRENT_API_VERSION);
            }
            return new Plugin(jar, m, true, null);
        } catch (IOException | RuntimeException ex) {
            return new Plugin(jar, null, false, ex.toString());
        }
    }

    public ClassLoader classLoader() {
        return loader;
    }

    public List<Plugin> plugins() {
        return List.copyOf(plugins);
    }
}

package com.javalens.vfs;

import com.javalens.api.vfs.ArchiveFormat;
import com.javalens.api.vfs.Entry;

import java.io.IOException;
import java.net.URI;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A JDK runtime image read through the {@code jrt:/} file system. Entry paths are
 * {@code <module>/<package path>/<Class>.class}; each module is a class root.
 */
final class JrtArchive extends PathArchive {
    private final FileSystem fs;
    private final Map<String, String> moduleOfPackage = new ConcurrentHashMap<>();

    private JrtArchive(Vfs vfs, String name, String location, FileSystem fs, boolean owned) {
        super(vfs, name, location, ArchiveFormat.JRT, fs.getPath("/modules"), List.of(), owned ? fs : null);
        this.fs = fs;
        List<String> roots = new ArrayList<>();
        for (Entry module : root().children()) {
            roots.add(module.name() + "/");
        }
        setClassRoots(roots);
    }

    /** The runtime this JVM runs on. */
    static JrtArchive current(Vfs vfs) {
        FileSystem fs = FileSystems.getFileSystem(URI.create("jrt:/"));
        String v = System.getProperty("java.specification.version");
        return new JrtArchive(vfs, "JDK " + v + " runtime (jrt:/)", "jrt:/", fs, false);
    }

    /** Another JDK installation, given its home directory. */
    static JrtArchive of(Vfs vfs, Path javaHome) throws IOException {
        FileSystem fs = FileSystems.newFileSystem(URI.create("jrt:/"), Map.of("java.home", javaHome.toString()));
        String release = "JDK";
        Path rel = javaHome.resolve("release");
        if (Files.exists(rel)) {
            for (String line : Files.readAllLines(rel)) {
                if (line.startsWith("JAVA_VERSION=")) {
                    release = "JDK " + line.substring(13).replace("\"", "");
                }
            }
        }
        return new JrtArchive(vfs, release + " runtime (jrt:/)", javaHome.toString(), fs, true);
    }

    @Override
    public long contentHash() {
        // The runtime image is identified by its version and location; walking it would be slow.
        return (System.getProperty("java.runtime.version") + location()).hashCode() * 0x9E3779B97F4A7C15L;
    }

    @Override
    public Optional<Entry> findClass(String internalName) {
        int slash = internalName.lastIndexOf('/');
        String pkg = slash < 0 ? "" : internalName.substring(0, slash).replace('/', '.');
        String module = moduleOfPackage.computeIfAbsent(pkg, p -> {
            Path dir = fs.getPath("/packages", p);
            if (!Files.isDirectory(dir)) {
                return "";
            }
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
                for (Path m : ds) {
                    String n = m.getFileName().toString();
                    return n.endsWith("/") ? n.substring(0, n.length() - 1) : n;
                }
            } catch (IOException e) {
                return "";
            }
            return "";
        });
        if (module.isEmpty()) {
            return Optional.empty();
        }
        return find(module + "/" + internalName + ".class");
    }
}

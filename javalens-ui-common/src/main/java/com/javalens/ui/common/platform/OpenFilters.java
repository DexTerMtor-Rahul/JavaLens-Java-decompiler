package com.javalens.ui.common.platform;

import com.javalens.api.vfs.ArchiveExtensions;

import java.io.File;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** What the Open dialog offers and where it starts. */
public final class OpenFilters {
    /**
     * A choice in the dialog's list of file types.
     *
     * @param extensions without the dot
     */
    public record Filter(String label, List<String> extensions) {
        /** For example "Class files (*.class)"; a long list ends with "…". */
        public String text() {
            List<String> shown = extensions.stream().sorted().limit(12).map(e -> "*." + e).toList();
            return label + " (" + String.join(", ", shown) + (extensions.size() > shown.size() ? ", …" : "") + ")";
        }
    }

    private OpenFilters() {
    }

    /** The first one is selected at the start. */
    public static List<Filter> all() {
        List<String> archives = List.copyOf(ArchiveExtensions.all());
        List<String> logs = List.of("log", "out", "txt", "trace");
        Set<String> supported = new LinkedHashSet<>(archives);
        supported.addAll(List.of("class", "java"));
        supported.addAll(logs);
        supported.addAll(List.of("xml", "properties", "mf", "json", "yaml", "yml", "jsp", "html", "sql", "jimage"));
        return List.of(new Filter("All supported files", List.copyOf(supported)),
                new Filter("Java archives", archives),
                new Filter("Class files", List.of("class")),
                new Filter("Java sources", List.of("java")),
                new Filter("Logs and stack traces", logs));
    }

    /**
     * The folder of the last opened file whose folder still exists, or null. A drive such as
     * {@code D:\} has no folder above it, so it is the start itself.
     */
    public static File startFolder(List<String> recent) {
        for (String r : recent) {
            try {
                Path p = Path.of(r);
                File dir = (p.getParent() == null ? p : p.getParent()).toFile();
                if (dir.isDirectory()) {
                    return dir;
                }
            } catch (InvalidPathException e) {
                // from a settings file edited by hand
            }
        }
        return null;
    }
}

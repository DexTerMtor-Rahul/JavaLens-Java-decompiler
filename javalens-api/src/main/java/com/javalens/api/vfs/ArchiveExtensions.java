package com.javalens.api.vfs;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The file extensions treated as nested ZIP-based archives: one list for the VFS, the index and
 * the UI. Users can add their own (Settings › Files); those apply to archives opened afterwards.
 */
public final class ArchiveExtensions {
    /** Built-in Java archive types: JEE, OSGi, Axis2, Jenkins, NetBeans and JBoss variants included. */
    public static final List<String> BUILT_IN = List.of(
            "jar", "war", "ear", "rar", "aar", "jmod", "kar", "zip",
            "sar", "har", "par", "wab", "eba", "esa", "mar", "hpi", "jpi", "nbm");

    private static volatile Set<String> all = Set.copyOf(BUILT_IN);
    private static volatile int maxLength = 4;

    private ArchiveExtensions() {
    }

    /** Replaces the user's extra extensions (with or without a leading dot, any case). */
    public static void setExtra(Collection<String> extra) {
        Set<String> s = new LinkedHashSet<>(BUILT_IN);
        if (extra != null) {
            for (String e : extra) {
                String x = e == null ? "" : e.strip().toLowerCase(Locale.ROOT);
                while (x.startsWith(".") || x.startsWith("*")) {
                    x = x.substring(1);
                }
                if (!x.isEmpty() && x.chars().allMatch(c -> Character.isLetterOrDigit(c) || c == '_' || c == '-')) {
                    s.add(x);
                }
            }
        }
        int max = 0;
        for (String x : s) {
            max = Math.max(max, x.length());
        }
        maxLength = max;
        all = Set.copyOf(s);
    }

    /** Every recognised extension, built-in first. */
    public static Set<String> all() {
        return all;
    }

    /** True when the extension (no dot, any case) is an archive extension. */
    public static boolean isArchiveExtension(String ext) {
        return ext != null && ext.length() <= maxLength && all.contains(ext.toLowerCase(Locale.ROOT));
    }

    /** True when the file name or path ends in an archive extension. */
    public static boolean isArchiveName(String nameOrPath) {
        return isArchiveName(nameOrPath, nameOrPath.lastIndexOf('/') + 1);
    }

    /** As {@link #isArchiveName(String)} for the name starting at {@code nameStart}; no copies for long extensions. */
    public static boolean isArchiveName(String path, int nameStart) {
        int dot = path.lastIndexOf('.');
        if (dot < nameStart || path.length() - dot - 1 > maxLength || dot == path.length() - 1) {
            return false;
        }
        return all.contains(path.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

    /** The name without its archive extension, or the name itself. */
    public static String stripArchiveExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 && isArchiveName(name) ? name.substring(0, dot) : name;
    }
}

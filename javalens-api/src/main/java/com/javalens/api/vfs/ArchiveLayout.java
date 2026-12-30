package com.javalens.api.vfs;

import java.util.List;

/** Result of classifying an archive: its format and where classes live. */
public record ArchiveLayout(ArchiveFormat format, List<String> classRoots) {
    public ArchiveLayout {
        classRoots = List.copyOf(classRoots);
    }

    public static ArchiveLayout of(ArchiveFormat format, String... roots) {
        return new ArchiveLayout(format, List.of(roots));
    }
}

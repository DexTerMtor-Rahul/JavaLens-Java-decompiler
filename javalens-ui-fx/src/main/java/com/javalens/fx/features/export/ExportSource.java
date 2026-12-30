package com.javalens.fx.features.export;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.Entry;

import java.io.IOException;
import java.util.List;

/**
 * Something whose sources can be saved: an archive, or a folder or package of one.
 *
 * @param name    how it is called on the screen
 * @param archive where it is, or the archive around {@code nested}
 * @param nested  an archive that may not be open yet, or null
 * @param folders only these folders, each ending with {@code /}; empty for the whole archive
 */
record ExportSource(String name, Archive archive, Entry nested, List<String> folders) {
    static ExportSource of(Archive a) {
        return new ExportSource(a.name(), a, null, List.of());
    }

    /** Opens a nested archive, so not on the UI thread. */
    Archive open() throws IOException {
        return nested == null ? archive : archive.openNested(nested);
    }

    boolean isWhole() {
        return folders.isEmpty();
    }

    boolean same(ExportSource o) {
        return location().equals(o.location()) && folders.equals(o.folders);
    }

    private String location() {
        return archive.location() + (nested == null ? "" : "!/" + nested.path());
    }

    /** For the file or folder to write: "order-web-sources". */
    String fileName() {
        int dot = name.lastIndexOf('.');
        String plain = isWhole() && dot > 0 ? name.substring(0, dot) : name;
        return plain.replaceAll("[^\\p{L}\\p{N}._-]+", "-") + "-sources";
    }
}

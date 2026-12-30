package com.javalens.ui.common.editor;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.Entry;
import com.javalens.api.vfs.EntryKind;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * A text that stands for a file in an archive and is still true after a restart: bookmarks and the
 * last session are kept with it. For example {@code D:\app.ear!/web.war!/WEB-INF/web.xml}.
 */
public final class EntryKey {
    private static final String IN = "!/";

    private EntryKey() {
    }

    public static String of(Entry e) {
        return e.archive().location() + IN + e.path();
    }

    /** Finds the file again in the open archives, or null. Opens nested archives, so not for the UI thread. */
    public static Entry find(List<Archive> roots, String key) throws IOException {
        for (Archive root : roots) {
            if (key.startsWith(root.location() + IN)) {
                Entry e = below(root, key.substring(root.location().length() + IN.length()));
                if (e != null) {
                    return e;
                }
            }
        }
        return null;
    }

    private static Entry below(Archive a, String path) throws IOException {
        Optional<Entry> here = a.find(path);
        if (here.isPresent()) {
            return here.get().isDirectory() ? null : here.get();
        }
        for (int cut = path.indexOf(IN); cut >= 0; cut = path.indexOf(IN, cut + 1)) {
            Optional<Entry> nested = a.find(path.substring(0, cut));
            if (nested.isPresent() && nested.get().kind() == EntryKind.ARCHIVE) {
                Entry e = below(a.openNested(nested.get()), path.substring(cut + IN.length()));
                if (e != null) {
                    return e;
                }
            }
        }
        return null;
    }

    /** The archive's location, the part of the key before {@code !/}. */
    public static String location(String key) {
        return key.contains(IN) ? key.substring(0, key.indexOf(IN)) : key;
    }

    /** Name of the archive file on disk that a key belongs to, to tell the user what to open. */
    public static String archiveName(String key) {
        String location = location(key);
        return location.substring(Math.max(location.lastIndexOf('/'), location.lastIndexOf('\\')) + 1);
    }

    /** The package of a class, {@code com.acme}, or the folder a file is in, {@code WEB-INF/lib}. */
    public static String folder(Entry e) {
        String type = e.archive().internalNameOf(e);
        String path = type == null ? e.path() : type;
        String folder = path.substring(0, Math.max(0, path.lastIndexOf('/')));
        return type == null ? folder : folder.replace('/', '.');
    }
}

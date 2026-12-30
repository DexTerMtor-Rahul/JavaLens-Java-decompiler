package com.javalens.ui.common.search;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.Entry;
import com.javalens.index.query.SearchOptions;

import java.util.Comparator;
import java.util.List;

/**
 * Where to search.
 *
 * @param archive this archive and what is nested in it, or null for everything that is open
 * @param folders only these folders of it, each ending with {@code /}; empty for all of it
 * @param label   how the scope is called
 */
public record SearchScope(Archive archive, List<String> folders, String label) {
    public static final SearchScope EVERYWHERE = new SearchScope(null, List.of(), "Everywhere");

    public static SearchScope of(Archive a) {
        return new SearchScope(a, List.of(), a.name());
    }

    /** One folder, or the folders one package is spread over. */
    public static SearchScope of(Archive a, List<Entry> folders, String label) {
        List<String> paths = folders.stream().map(Entry::path).map(p -> p.isEmpty() || p.endsWith("/") ? p : p + "/").toList();
        return paths.contains("") ? of(a) : new SearchScope(a, paths, label);
    }

    /** One folder with all that is in it. A folder with classes is called like their package. */
    public static SearchScope of(Archive a, Entry folder) {
        String path = folder.path().endsWith("/") ? folder.path().substring(0, folder.path().length() - 1) : folder.path();
        String root = a.classRoots().stream().filter(r -> path.length() > r.length() && path.startsWith(r)).max(Comparator.comparingInt(String::length)).orElse(null);
        boolean isPackage = root != null && !path.startsWith("META-INF") && !path.startsWith("WEB-INF/lib");
        return of(a, List.of(folder), isPackage ? path.substring(root.length()).replace('/', '.') : path);
    }

    public SearchOptions options(int limit, boolean libraries) {
        return new SearchOptions(limit, libraries, archive, folders);
    }

    public boolean isEverywhere() {
        return archive == null;
    }

    /** The same place, however it is called. */
    public boolean same(SearchScope o) {
        return archive == o.archive && folders.equals(o.folders);
    }
}

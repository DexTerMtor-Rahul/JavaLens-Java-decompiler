package com.javalens.ui.common.search;

import com.javalens.core.Settings;
import com.javalens.index.query.ConstantPoolSearch;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** The last searches, newest first, kept in the settings. Scopes aren't: the archive can be closed next time. */
public final class SearchHistory {
    private static final int MOST = 20;

    private final Settings settings;

    public SearchHistory(Settings settings) {
        this.settings = settings;
    }

    public List<SearchRequest> all() {
        List<SearchRequest> out = new ArrayList<>();
        for (Settings.PastSearch p : settings.searchHistory) {
            if (p.text != null && !p.text.isBlank()) {
                out.add(SearchRequest.EMPTY.withText(p.text).withKind(SearchKind.of(p.kind)).withLibraries(settings.includeLibrariesInSearch)
                        .withWays(p.matchCase, p.wholeWord, p.regex, p.anyWord).withNames(names(settings), settings.poolDeclarations, settings.poolReferences));
            }
        }
        return out;
    }

    /** Puts a search at the top, once. Does nothing when the user wants no history. */
    public void add(SearchRequest r) {
        if (r.isBlank() || !settings.keepSearchHistory) {
            return;
        }
        Settings.PastSearch p = new Settings.PastSearch();
        p.text = r.text().strip();
        p.kind = r.kind().name();
        p.matchCase = r.matchCase();
        p.wholeWord = r.wholeWord();
        p.regex = r.regex();
        p.anyWord = r.anyWord();
        List<Settings.PastSearch> list = settings.searchHistory;
        list.removeIf(o -> o.text == null || o.text.equals(p.text) && p.kind.equals(o.kind));
        list.add(0, p);
        while (list.size() > MOST) {
            list.remove(list.size() - 1);
        }
    }

    public void clear() {
        settings.searchHistory.clear();
    }

    /** What References looks for, as it was left. Names that nobody knows are passed over. */
    public static Set<ConstantPoolSearch.Kind> names(Settings s) {
        Set<ConstantPoolSearch.Kind> out = EnumSet.noneOf(ConstantPoolSearch.Kind.class);
        for (ConstantPoolSearch.Kind k : ConstantPoolSearch.Kind.values()) {
            if (s.poolKinds != null && s.poolKinds.contains(k.name())) {
                out.add(k);
            }
        }
        return out.isEmpty() ? EnumSet.of(ConstantPoolSearch.Kind.TYPE, ConstantPoolSearch.Kind.METHOD) : out;
    }
}

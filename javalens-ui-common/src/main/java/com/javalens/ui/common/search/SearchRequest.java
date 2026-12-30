package com.javalens.ui.common.search;

import com.javalens.core.TextSearch;
import com.javalens.index.query.ConstantPoolSearch;
import com.javalens.index.query.Query;

import java.util.EnumSet;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Everything the search bar says.
 *
 * @param names        what References looks for: types, constructors, methods, fields, strings
 * @param declarations References also lists where a name is declared
 * @param references   References also lists where a name is used
 */
public record SearchRequest(String text, SearchKind kind, boolean matchCase, boolean wholeWord, boolean regex, boolean anyWord,
                            boolean libraries, SearchScope scope, Set<ConstantPoolSearch.Kind> names, boolean declarations,
                            boolean references) {
    public static final SearchRequest EMPTY = new SearchRequest("", SearchKind.ALL, false, false, false, false, true, SearchScope.EVERYWHERE,
            EnumSet.of(ConstantPoolSearch.Kind.TYPE, ConstantPoolSearch.Kind.METHOD), true, true);

    public SearchRequest {
        names = Set.copyOf(names);
        anyWord = anyWord && !regex; // a regular expression has a way of its own to say this
    }

    public SearchRequest withText(String t) {
        return new SearchRequest(t, kind, matchCase, wholeWord, regex, anyWord, libraries, scope, names, declarations, references);
    }

    public SearchRequest withKind(SearchKind k) {
        return new SearchRequest(text, k, matchCase, wholeWord, regex, anyWord, libraries, scope, names, declarations, references);
    }

    public SearchRequest withWays(boolean sameCase, boolean words, boolean expression, boolean any) {
        return new SearchRequest(text, kind, sameCase, words, expression, any, libraries, scope, names, declarations, references);
    }

    public SearchRequest withLibraries(boolean on) {
        return new SearchRequest(text, kind, matchCase, wholeWord, regex, anyWord, on, scope, names, declarations, references);
    }

    public SearchRequest withScope(SearchScope s) {
        return new SearchRequest(text, kind, matchCase, wholeWord, regex, anyWord, libraries, s, names, declarations, references);
    }

    public SearchRequest withNames(Set<ConstantPoolSearch.Kind> kinds, boolean declared, boolean used) {
        return new SearchRequest(text, kind, matchCase, wholeWord, regex, anyWord, libraries, scope, kinds, declared, used);
    }

    /** Nothing to look for. */
    public boolean isBlank() {
        return text.isBlank();
    }

    /** True when a search of this kind would find the same for both. */
    public boolean asksTheSame(SearchRequest o, SearchKind k) {
        return text.equals(o.text) && libraries == o.libraries && scope.same(o.scope)
                && (k == SearchKind.BYTECODE || k == SearchKind.REFERENCES
                || matchCase == o.matchCase && wholeWord == o.wholeWord && regex == o.regex && anyWord == o.anyWord)
                && (k != SearchKind.REFERENCES || names.equals(o.names) && declarations == o.declarations && references == o.references);
    }

    /** Names are matched as they are typed, abbreviated or in part, unless one of the switches asks for more. */
    private boolean isExact() {
        return matchCase || wholeWord || regex || anyWord;
    }

    /** The question for the index; {@code null} text kinds never get here. */
    public Query query(SearchKind k) {
        if (isExact()) {
            return Query.exact(text, k.symbols(), new Query.Ways(matchCase, wholeWord, regex, anyWord));
        }
        // Texts and file names hold dots and stars that mean nothing.
        return k == SearchKind.STRINGS || k == SearchKind.FILES ? Query.literal(text, k.symbols()) : Query.parse(text, k.symbols());
    }

    public TextSearch.Options code(int limit) {
        return new TextSearch.Options(text, matchCase, wholeWord, regex, libraries, scope.archive(), limit, anyWord, scope.folders());
    }

    /** Why the text can't be searched for, or null. */
    public String fault() {
        if (!regex || text.isEmpty()) {
            return null;
        }
        try {
            Pattern.compile(text);
            return null;
        } catch (PatternSyntaxException e) {
            return "Not a regular expression: " + e.getDescription();
        }
    }
}

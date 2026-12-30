package com.javalens.ui.common.search;

import com.javalens.api.vfs.ArchiveExtensions;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the words before the text say, for example {@code m:in:order-web.war placeOrder}.
 *
 * @param kind      the kind of result they ask for, or null
 * @param scopes    names of archives or packages after {@code in:}
 * @param text      what is left to look for
 * @param annotated {@code ann:}, which only the index can answer
 */
public record Prefixes(SearchKind kind, List<String> scopes, String text, boolean annotated) {
    private static final Pattern PREFIX = Pattern.compile("(c|class|t|type|m|method|f|field|s|str|string|num|number|r|res|resource|ann|annotation|"
            + "ref|usage|insn|op|in|scope):", Pattern.CASE_INSENSITIVE);

    public static Prefixes of(String text) {
        String rest = text.stripLeading();
        SearchKind kind = null;
        boolean annotated = false;
        List<String> scopes = new ArrayList<>();
        for (Matcher m = PREFIX.matcher(rest); m.lookingAt(); m = PREFIX.matcher(rest)) {
            rest = rest.substring(m.end());
            switch (m.group(1).toLowerCase(Locale.ROOT)) {
                case "c", "class", "t", "type" -> kind = SearchKind.TYPES;
                case "m", "method", "f", "field" -> kind = SearchKind.MEMBERS;
                case "s", "str", "string", "num", "number" -> kind = SearchKind.STRINGS;
                case "r", "res", "resource" -> kind = SearchKind.FILES;
                case "ref", "usage" -> kind = SearchKind.REFERENCES;
                case "insn", "op" -> kind = SearchKind.BYTECODE;
                case "ann", "annotation" -> annotated = true;
                default -> {
                    String[] parts = rest.split("\\s+", 2);
                    if (!parts[0].isEmpty()) {
                        scopes.add(parts[0].replace("\"", ""));
                    }
                    rest = parts.length > 1 ? parts[1] : "";
                }
            }
            rest = rest.stripLeading();
        }
        return new Prefixes(kind, scopes, scopes.isEmpty() && kind == null && !annotated ? text : rest, annotated);
    }

    /** True for the name of an archive, false for that of a package. */
    static boolean isArchive(String scope) {
        String s = scope.toLowerCase(Locale.ROOT);
        return ArchiveExtensions.isArchiveName(s) || s.contains("!") || s.contains("-");
    }
}

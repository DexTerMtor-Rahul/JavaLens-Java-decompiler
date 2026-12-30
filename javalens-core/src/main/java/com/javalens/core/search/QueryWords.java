package com.javalens.core.search;

import com.javalens.index.text.Words;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Works out which words of a Find in Files query must appear in a class file for its decompiled
 * source to contain a match. Only those are looked for in class files: decompiled Java also holds
 * text that no class file contains (keywords, primitive type names, punctuation, names the
 * decompiler makes up), so looking for the whole query there would miss real matches.
 *
 * <p>The answer is in disjunctive form: a file can match only if, for at least one branch, every
 * word of the branch occurs in it. One branch for a plain query, one per alternative for a
 * top-level regex alternation or "any of these words". {@code null} means nothing can be required
 * (for example {@code return null;}), so every class has to be decompiled.
 *
 * <p>Words are lower-cased (ASCII) and compared ignoring ASCII case even with Match case on: the
 * line grep checks the exact text, and a decompiler may change case when it names locals
 * ({@code ArrayList arrayList}). Every rule here only ever drops a word, which makes the filter
 * weaker, never wrong.
 */
public final class QueryWords {
    private QueryWords() {
    }

    /** Most words looked for per branch (the longest are kept). */
    static final int MAX_PER_BRANCH = 8;
    /** Most distinct words over all branches (one bit each in a {@code long} mask). */
    public static final int MAX_WORDS = 64;

    private static final Set<String> NEVER_IN_CLASS_FILES = Set.of(
            // keywords and literals
            "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const", "continue",
            "default", "do", "double", "else", "enum", "extends", "final", "finally", "float", "for", "goto", "if",
            "implements", "import", "instanceof", "int", "interface", "long", "native", "new", "package", "private",
            "protected", "public", "return", "short", "static", "strictfp", "super", "switch", "synchronized", "this",
            "throw", "throws", "transient", "try", "void", "volatile", "while", "true", "false", "null",
            // contextual keywords (var, records, sealed classes, module-info)
            "var", "yield", "record", "sealed", "permits", "non", "module", "exports", "requires", "opens", "to",
            "uses", "provides", "with", "transitive", "open",
            // text decompilers write without a constant behind it
            "override", "max_value", "min_value", "positive_infinity", "negative_infinity", "nan", "min_normal", "pi",
            "e", "math", "integer", "character", "object", "throwable", "length", "bl", "by",
            "decompiled", "cfr", "vf", "vineflower", "fernflower", "label", "lbl", "block");

    /** Lower-case letters then digits: {@code var1}, {@code string2}, {@code lbl17}, {@code arg0} (decompiler names). */
    private static boolean looksGenerated(String w) {
        int i = 0;
        int n = w.length();
        while (i < n && w.charAt(i) >= 'a' && w.charAt(i) <= 'z') {
            i++;
        }
        if (i == 0 || i == n) {
            return w.startsWith("arr") && i == n && n > 3; // CFR: arrstring, arrobject, arrn
        }
        for (int j = i; j < n; j++) {
            if (w.charAt(j) < '0' || w.charAt(j) > '9') {
                return false;
            }
        }
        return true;
    }

    /**
     * The branches for a query.
     *
     * @param anyTerm the text is several terms separated by {@code |} or new lines, any of which may match
     */
    public static List<String[]> branches(String text, boolean regex, boolean matchCase, boolean anyTerm) {
        List<List<String>> raw = new ArrayList<>();
        if (regex) {
            List<List<String>> pieces = regexPieces(text);
            if (pieces == null) {
                return null;
            }
            for (List<String> branch : pieces) {
                List<String> words = new ArrayList<>();
                for (String piece : branch) {
                    words.addAll(words(piece, matchCase));
                }
                raw.add(words);
            }
        } else if (anyTerm) {
            for (String term : terms(text)) {
                raw.add(words(term, matchCase));
            }
        } else {
            raw.add(words(text, matchCase));
        }
        if (raw.isEmpty()) {
            return null;
        }
        List<String[]> out = new ArrayList<>();
        Set<String> distinct = new LinkedHashSet<>();
        for (List<String> b : raw) {
            String[] kept = reduce(b);
            if (kept.length == 0) {
                return null; // this alternative can match anywhere
            }
            out.add(kept);
            distinct.addAll(List.of(kept));
        }
        if (distinct.size() > MAX_WORDS) {
            return null; // too many alternatives to look for in one pass: decompile everything
        }
        return out;
    }

    /** The terms of an "any of these words" query: split at {@code |} and new lines, trimmed, blanks dropped. */
    public static List<String> terms(String text) {
        List<String> out = new ArrayList<>();
        for (String t : text.split("[|\\r\\n]+")) {
            String s = t.strip();
            if (!s.isEmpty() && !out.contains(s)) {
                out.add(s);
            }
        }
        return out;
    }

    /** Distinct, without words contained in longer ones, longest first, at most {@link #MAX_PER_BRANCH}. */
    private static String[] reduce(List<String> words) {
        List<String> d = new ArrayList<>(new LinkedHashSet<>(words));
        d.sort(Comparator.comparingInt(String::length).reversed());
        List<String> kept = new ArrayList<>();
        for (String w : d) {
            boolean inside = false;
            for (String k : kept) {
                if (k.contains(w)) {
                    inside = true;
                    break;
                }
            }
            if (!inside) {
                kept.add(w);
            }
            if (kept.size() == MAX_PER_BRANCH) {
                break;
            }
        }
        return kept.toArray(new String[0]);
    }

    /**
     * Words of literal text that must be in a class file, lower-cased (ASCII). Escape sequences
     * ({@code \n}, {@code é}) are skipped, since the class file holds the character, not the
     * escape. Without Match case, letters outside ASCII that have case forms end a word (their
     * bytes differ between cases).
     */
    static List<String> words(String text, boolean matchCase) {
        List<String> out = new ArrayList<>();
        int n = text.length();
        int i = 0;
        while (i < n) {
            char c = text.charAt(i);
            if (!Words.isWordChar(c) || !matchCase && hasCaseForms(c)) {
                i++;
                continue;
            }
            int start = i;
            if (start > 0 && text.charAt(start - 1) == '\\') {
                start = skipEscape(text, start);
                i = start;
                if (i >= n || !Words.isWordChar(text.charAt(i))) {
                    continue;
                }
            }
            while (i < n && Words.isWordChar(text.charAt(i)) && (matchCase || !hasCaseForms(text.charAt(i)))) {
                i++;
            }
            if (i > start) {
                String w = Words.foldAscii(text.substring(start, i));
                if (keep(w)) {
                    out.add(w);
                }
            }
        }
        return out;
    }

    /** Position after the escape that starts at {@code i} (just after a backslash). */
    private static int skipEscape(String s, int i) {
        char c = s.charAt(i);
        if (c == 'u') {
            int j = i;
            while (j < s.length() && s.charAt(j) == 'u') {
                j++;
            }
            int hex = 0;
            while (hex < 4 && j < s.length() && Character.digit(s.charAt(j), 16) >= 0) {
                j++;
                hex++;
            }
            return j;
        }
        if (c >= '0' && c <= '7') {
            int j = i;
            while (j < s.length() && j < i + 3 && s.charAt(j) >= '0' && s.charAt(j) <= '7') {
                j++;
            }
            return j;
        }
        return i + 1;
    }

    /** Letters outside ASCII that a case-insensitive match may meet in another form (é/É, ß/ẞ). */
    private static boolean hasCaseForms(char c) {
        return c >= 128 && (Character.isLowerCase(c) || Character.isUpperCase(c) || Character.isTitleCase(c)
                || Character.toLowerCase(c) != c || Character.toUpperCase(c) != c);
    }

    private static boolean keep(String w) {
        if (w.isEmpty() || w.charAt(0) >= '0' && w.charAt(0) <= '9') {
            return false; // numbers may be instruction operands, not constants, and print in many forms
        }
        return !NEVER_IN_CLASS_FILES.contains(w) && !looksGenerated(w);
    }

    // ------------------------------------------------------------------ regex

    /**
     * Literal stretches of a regex that every match contains, per top-level alternative. Anything
     * in a group, a class, an escape class or under {@code ? * {0,…}} is left out. Returns null
     * for an alternative with nothing literal, which means no filter at all.
     */
    static List<List<String>> regexPieces(String r) {
        List<List<String>> branches = new ArrayList<>();
        List<String> pieces = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        int n = r.length();
        int i = 0;
        while (i < n) {
            char c = r.charAt(i);
            switch (c) {
                case '\\' -> {
                    if (i + 1 >= n) {
                        i = n;
                        break;
                    }
                    char d = r.charAt(i + 1);
                    if (d == 'Q') {
                        int e = r.indexOf("\\E", i + 2);
                        int end = e < 0 ? n : e;
                        cur.append(r, i + 2, end);
                        i = e < 0 ? n : e + 2;
                    } else if (Character.isLetterOrDigit(d)) {
                        end(cur, pieces);
                        i = skipRegexEscape(r, i + 1);
                        i = skipQuantifier(r, i);
                    } else {
                        cur.append(d);
                        i += 2;
                    }
                }
                case '[' -> {
                    end(cur, pieces);
                    i = skipQuantifier(r, skipClass(r, i));
                }
                case '(' -> {
                    end(cur, pieces);
                    i = skipQuantifier(r, skipGroup(r, i));
                }
                case '|' -> {
                    end(cur, pieces);
                    branches.add(pieces);
                    pieces = new ArrayList<>();
                    i++;
                }
                case '.', '^', '$' -> {
                    end(cur, pieces);
                    i = skipQuantifier(r, i + 1);
                }
                case '*', '?' -> {
                    dropLast(cur);
                    end(cur, pieces);
                    i = skipLazy(r, i + 1);
                }
                case '+' -> {
                    end(cur, pieces); // the character stays, but repeats break the stretch
                    i = skipLazy(r, i + 1);
                }
                case '{' -> {
                    int close = r.indexOf('}', i);
                    String body = close < 0 ? "" : r.substring(i + 1, close);
                    int min = parseMin(body);
                    if (min == 0) {
                        dropLast(cur);
                    }
                    end(cur, pieces);
                    i = close < 0 ? n : skipLazy(r, close + 1);
                }
                default -> {
                    cur.append(c);
                    i++;
                }
            }
        }
        end(cur, pieces);
        branches.add(pieces);
        return branches;
    }

    private static int parseMin(String body) {
        int comma = body.indexOf(',');
        String m = (comma < 0 ? body : body.substring(0, comma)).strip();
        try {
            return Integer.parseInt(m);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static void end(StringBuilder cur, List<String> pieces) {
        if (!cur.isEmpty()) {
            pieces.add(cur.toString());
            cur.setLength(0);
        }
    }

    private static void dropLast(StringBuilder cur) {
        if (!cur.isEmpty()) {
            cur.setLength(cur.length() - 1);
        }
    }

    private static int skipLazy(String r, int i) {
        return i < r.length() && (r.charAt(i) == '?' || r.charAt(i) == '+') ? i + 1 : i;
    }

    private static int skipQuantifier(String r, int i) {
        if (i >= r.length()) {
            return i;
        }
        char c = r.charAt(i);
        if (c == '*' || c == '?' || c == '+') {
            return skipLazy(r, i + 1);
        }
        if (c == '{') {
            int close = r.indexOf('}', i);
            return close < 0 ? r.length() : skipLazy(r, close + 1);
        }
        return i;
    }

    /** {@code i} is at the letter after a backslash; returns the position after the escape. */
    private static int skipRegexEscape(String r, int i) {
        char d = r.charAt(i);
        int n = r.length();
        switch (d) {
            case 'p', 'P', 'x', 'N' -> {
                if (i + 1 < n && r.charAt(i + 1) == '{') {
                    int close = r.indexOf('}', i);
                    return close < 0 ? n : close + 1;
                }
                return Math.min(n, d == 'x' ? i + 3 : i + 2);
            }
            case 'u' -> {
                return Math.min(n, i + 5);
            }
            case 'c' -> {
                return Math.min(n, i + 2);
            }
            case 'k' -> {
                int close = r.indexOf('>', i);
                return close < 0 ? n : close + 1;
            }
            case '0' -> {
                int j = i + 1;
                while (j < n && j < i + 4 && r.charAt(j) >= '0' && r.charAt(j) <= '7') {
                    j++;
                }
                return j;
            }
            default -> {
                int j = i + 1;
                if (Character.isDigit(d)) {
                    while (j < n && Character.isDigit(r.charAt(j))) {
                        j++;
                    }
                }
                return j;
            }
        }
    }

    /** {@code i} is at '['; returns the position after the matching ']'. */
    private static int skipClass(String r, int i) {
        int n = r.length();
        int depth = 0;
        int j = i;
        while (j < n) {
            char c = r.charAt(j);
            if (c == '\\') {
                j += 2;
                continue;
            }
            if (c == '[') {
                depth++;
                j++;
                if (j < n && r.charAt(j) == '^') {
                    j++;
                }
                if (j < n && r.charAt(j) == ']') {
                    j++; // a ']' first in a class is literal
                }
                continue;
            }
            if (c == ']') {
                depth--;
                j++;
                if (depth == 0) {
                    return j;
                }
                continue;
            }
            j++;
        }
        return n;
    }

    /** {@code i} is at '('; returns the position after the matching ')'. */
    private static int skipGroup(String r, int i) {
        int n = r.length();
        int depth = 0;
        int j = i;
        while (j < n) {
            char c = r.charAt(j);
            if (c == '\\') {
                if (j + 1 < n && r.charAt(j + 1) == 'Q') {
                    int e = r.indexOf("\\E", j + 2);
                    j = e < 0 ? n : e + 2;
                } else {
                    j += 2;
                }
                continue;
            }
            if (c == '[') {
                j = skipClass(r, j);
                continue;
            }
            if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
                if (depth == 0) {
                    return j + 1;
                }
            }
            j++;
        }
        return n;
    }

    /** For messages: the words as typed in a short list. */
    public static String describe(List<String[]> branches) {
        if (branches == null) {
            return "";
        }
        List<String> parts = new ArrayList<>();
        for (String[] b : branches) {
            parts.add(String.join(" + ", b));
        }
        return String.join(" | ", parts).toLowerCase(Locale.ROOT);
    }
}

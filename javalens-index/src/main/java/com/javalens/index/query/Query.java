package com.javalens.index.query;

import com.javalens.index.SymbolKind;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import java.util.stream.Collectors;

/**
 * A parsed search query. Syntax:
 * <ul>
 *   <li>plain text: {@code plcOrd}, {@code OrderService.placeOrder}</li>
 *   <li>kind filters: {@code c:} {@code m:} {@code f:} {@code str:} {@code num:} {@code res:}</li>
 *   <li>{@code ann:Transactional} – symbols annotated with a type; {@code ref:save} – call sites</li>
 *   <li>{@code in:order-web.war} or {@code in:com.acme.order} – scope by archive or package</li>
 *   <li>{@code insn:INVOKEVIRTUAL} – instruction search (run by the workspace, not the index)</li>
 *   <li>wildcards {@code get*Id}, regex {@code /get.*Id/}, quoted text {@code str:"SELECT "}</li>
 * </ul>
 */
public final class Query {

    public enum Mode { TEXT, WILDCARD, REGEX }

    public enum Special { NONE, ANNOTATED, REFERENCES, INSTRUCTIONS }

    private final String raw;
    private final String text;
    private final String ownerText;
    private final EnumSet<SymbolKind> kinds;
    private final List<String> scopes;
    private final Mode mode;
    private final Special special;
    private final Pattern regex;

    private Query(String raw, String text, String ownerText, EnumSet<SymbolKind> kinds, List<String> scopes, Mode mode,
                  Special special, Pattern regex) {
        this.raw = raw;
        this.text = text;
        this.ownerText = ownerText;
        this.kinds = kinds;
        this.scopes = List.copyOf(scopes);
        this.mode = mode;
        this.special = special;
        this.regex = regex;
    }

    public static final Set<SymbolKind> TYPES = EnumSet.of(SymbolKind.CLASS, SymbolKind.INTERFACE, SymbolKind.ENUM,
            SymbolKind.RECORD, SymbolKind.ANNOTATION);
    public static final Set<SymbolKind> MEMBERS = EnumSet.of(SymbolKind.METHOD, SymbolKind.CONSTRUCTOR, SymbolKind.FIELD);
    public static final Set<SymbolKind> RESOURCES = EnumSet.of(SymbolKind.RESOURCE, SymbolKind.TEXT);

    /** Default kinds: everything except constructors, which would duplicate their class (use {@code m:}). */
    public static final Set<SymbolKind> DEFAULT_KINDS = EnumSet.complementOf(EnumSet.of(SymbolKind.CONSTRUCTOR));

    public static Query parse(String input) {
        return parse(input, DEFAULT_KINDS);
    }

    /** Parses {@code input}; {@code defaultKinds} applies when the query has no kind filter. */
    public static Query parse(String input, Set<SymbolKind> defaultKinds) {
        return parse(input, defaultKinds, false);
    }

    /**
     * Free text: dots, {@code *} and {@code ?} are matched literally instead of meaning
     * owner.member or wildcards. Prefixes such as {@code in:} and {@code ref:} still apply.
     */
    public static Query literal(String input, Set<SymbolKind> defaultKinds) {
        return parse(input, defaultKinds, true);
    }

    /**
     * How a name has to match when "contains it, in any case, or abbreviates it" isn't exact enough.
     *
     * @param anyWord the text is several words separated by {@code |}; one of them is enough
     */
    public record Ways(boolean matchCase, boolean wholeWord, boolean regex, boolean anyWord) {
        public static final Ways LOOSE = new Ways(false, false, false, false);
    }

    /**
     * Prefixes such as {@code m:} and {@code in:} at the start apply as in {@link #parse}; what comes
     * after them is taken as it is and matched in exactly these ways.
     *
     * @throws PatternSyntaxException for a text that is no regular expression although {@code ways} says so
     */
    public static Query exact(String input, Set<SymbolKind> defaultKinds, Ways ways) {
        Query plain = parse(input, defaultKinds, false);
        if (plain.special != Special.NONE) {
            return plain; // ref:, ann: and insn: have a way of their own
        }
        String rest = input.stripLeading();
        StringBuilder prefixes = new StringBuilder();
        for (Matcher m = PREFIX.matcher(rest); m.lookingAt(); m = PREFIX.matcher(rest)) {
            boolean takesWord = m.group(1).equalsIgnoreCase("in") || m.group(1).equalsIgnoreCase("scope");
            int end = m.end();
            while (takesWord && end < rest.length() && !Character.isWhitespace(rest.charAt(end))) {
                end++;
            }
            prefixes.append(rest, 0, end).append(' ');
            rest = rest.substring(end).stripLeading();
        }
        Query q = parse(prefixes.toString(), defaultKinds, true);
        if (rest.isEmpty()) {
            return q;
        }
        List<String> words = ways.anyWord() && !ways.regex() ? Arrays.stream(rest.split("[|\\n]")).map(String::strip).filter(w -> !w.isEmpty()).toList()
                : List.of(rest);
        String core = words.stream().map(w -> ways.regex() ? w : escaped(w)).collect(Collectors.joining("|"));
        String re = ways.wholeWord() ? "(?<![\\w$])(?:" + core + ")(?![\\w$])" : core;
        Pattern p = Pattern.compile(re, ways.matchCase() ? 0 : Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        // The text is only read for literals that narrow the search down, so it is the core alone.
        return new Query(input, core, null, q.kinds, q.scopes, Mode.REGEX, Special.NONE, p);
    }

    private static final Pattern PREFIX = Pattern.compile("(c|class|t|type|m|method|f|field|s|str|string|num|number|r|res|resource|in|scope):", Pattern.CASE_INSENSITIVE);

    /** Like {@link Pattern#quote}, but {@link #literalHint} can read it. */
    private static String escaped(String s) {
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (c < 128 && !Character.isLetterOrDigit(c) && c != '_' && c != ' ' && c != '-') {
                sb.append('\\');
            }
            sb.append(c);
        }
        return sb.toString();
    }

    private static Query parse(String input, Set<SymbolKind> defaultKinds, boolean literalDefault) {
        String raw = input == null ? "" : input;
        EnumSet<SymbolKind> kinds = EnumSet.noneOf(SymbolKind.class);
        List<String> scopes = new ArrayList<>();
        Special special = Special.NONE;
        List<String> textParts = new ArrayList<>();
        boolean literalText = literalDefault;

        for (String tok : tokenize(raw)) {
            int colon = tok.indexOf(':');
            String key = colon > 0 ? tok.substring(0, colon).toLowerCase(Locale.ROOT) : "";
            String val = colon > 0 ? unquote(tok.substring(colon + 1)) : tok;
            switch (key) {
                case "c", "class", "t", "type" -> {
                    kinds.addAll(TYPES);
                    textParts.add(val);
                }
                case "m", "method" -> {
                    kinds.add(SymbolKind.METHOD);
                    kinds.add(SymbolKind.CONSTRUCTOR);
                    textParts.add(val);
                }
                case "f", "field" -> {
                    kinds.add(SymbolKind.FIELD);
                    textParts.add(val);
                }
                case "s", "str", "string" -> {
                    kinds.add(SymbolKind.STRING);
                    textParts.add(val);
                    literalText = true;
                }
                case "num", "number" -> {
                    kinds.add(SymbolKind.NUMBER);
                    textParts.add(val);
                    literalText = true;
                }
                case "r", "res", "resource" -> {
                    kinds.addAll(RESOURCES);
                    textParts.add(val);
                    literalText = true;
                }
                case "ann", "annotation" -> {
                    special = Special.ANNOTATED;
                    textParts.add(val.startsWith("@") ? val.substring(1) : val);
                }
                case "ref", "usage" -> {
                    special = Special.REFERENCES;
                    textParts.add(val);
                }
                case "insn", "op" -> {
                    special = Special.INSTRUCTIONS;
                    textParts.add(val);
                }
                case "in", "scope" -> scopes.add(val);
                default -> textParts.add(unquote(tok));
            }
        }
        if (kinds.isEmpty()) {
            kinds.addAll(defaultKinds);
        }
        String text = String.join(" ", textParts.stream().filter(s -> !s.isEmpty()).toList());
        if (!literalText) {
            text = text.strip();
        }

        Mode mode = Mode.TEXT;
        Pattern regex = null;
        if (text.length() >= 2 && text.startsWith("/") && text.endsWith("/")) {
            mode = Mode.REGEX;
            text = text.substring(1, text.length() - 1);
        } else if (!literalText && (text.contains("*") || text.contains("?"))) {
            mode = Mode.WILDCARD;
        }
        if (mode != Mode.TEXT) {
            try {
                String re = mode == Mode.REGEX ? text : wildcardToRegex(text);
                regex = Pattern.compile(re, Pattern.CASE_INSENSITIVE);
            } catch (PatternSyntaxException e) {
                mode = Mode.TEXT;
            }
        }

        String ownerText = null;
        boolean memberSearch = special == Special.NONE && mode == Mode.TEXT && !literalText;
        int dot = text.lastIndexOf('.');
        if (memberSearch && dot > 0 && dot < text.length() - 1 && !text.contains(" ")) {
            String before = text.substring(0, dot);
            String after = text.substring(dot + 1);
            if (Character.isUpperCase(before.charAt(before.lastIndexOf('.') + 1)) || !Character.isUpperCase(after.charAt(0))) {
                // OrderService.placeOrder → owner filter + member name
                ownerText = before;
                text = after;
                kinds.retainAll(MEMBERS);
                if (kinds.isEmpty()) {
                    kinds.addAll(MEMBERS);
                }
            } else {
                // com.acme.OrderService → package scope + type name
                scopes.add(before);
                text = after;
            }
        }
        return new Query(raw, text, ownerText, kinds, scopes, mode, special, regex);
    }

    private static List<String> tokenize(String s) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') {
                quoted = !quoted;
                cur.append(c);
            } else if (Character.isWhitespace(c) && !quoted) {
                if (!cur.isEmpty()) {
                    out.add(cur.toString());
                    cur.setLength(0);
                }
            } else {
                cur.append(c);
            }
        }
        if (!cur.isEmpty()) {
            out.add(cur.toString());
        }
        return out;
    }

    private static String unquote(String s) {
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
            return s.substring(1, s.length() - 1);
        }
        return s.replace("\"", "");
    }

    static String wildcardToRegex(String w) {
        StringBuilder sb = new StringBuilder();
        for (char c : w.toCharArray()) {
            switch (c) {
                case '*' -> sb.append(".*");
                case '?' -> sb.append('.');
                default -> sb.append(Pattern.quote(String.valueOf(c)));
            }
        }
        return sb.toString();
    }

    public String raw() {
        return raw;
    }

    /** Text to match against symbol names (after prefixes and owner split). */
    public String text() {
        return text;
    }

    /** Owner type filter from {@code Owner.member}, or null. */
    public String ownerText() {
        return ownerText;
    }

    public Set<SymbolKind> kinds() {
        return kinds;
    }

    public List<String> scopes() {
        return scopes;
    }

    public Mode mode() {
        return mode;
    }

    public Special special() {
        return special;
    }

    public Pattern regex() {
        return regex;
    }

    public boolean isEmpty() {
        return text.isEmpty() && special == Special.NONE;
    }

    /** Longest literal run in a wildcard or regex pattern, used for trigram pre-filtering. */
    public String literalHint() {
        if (mode == Mode.TEXT) {
            return text;
        }
        if (mode == Mode.REGEX && text.contains("|")) {
            return "";
        }
        String[] best = {""};
        StringBuilder cur = new StringBuilder();
        Runnable flush = () -> {
            if (cur.length() > best[0].length()) {
                best[0] = cur.toString();
            }
            cur.setLength(0);
        };
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (mode == Mode.REGEX && c == '\\') {
                flush.run();
                i++;
                continue;
            }
            if (c == '*' || c == '?' || (mode == Mode.REGEX && c == '{')) {
                if (mode == Mode.REGEX && !cur.isEmpty()) {
                    cur.setLength(cur.length() - 1); // the quantifier makes the previous char optional
                }
                flush.run();
                continue;
            }
            boolean lit = Character.isLetterOrDigit(c) || c == '_' || c == '-' || c == ' '
                    || (mode == Mode.WILDCARD && c == '.');
            if (lit) {
                cur.append(c);
            } else {
                flush.run();
            }
        }
        flush.run();
        return best[0];
    }

    @Override
    public String toString() {
        return raw;
    }
}

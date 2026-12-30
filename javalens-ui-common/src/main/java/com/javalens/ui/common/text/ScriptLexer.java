package com.javalens.ui.common.text;

import java.util.Locale;
import java.util.Set;

/** Colours languages made of words, strings, numbers and comments: SQL, JavaScript, CSS, shell scripts and the like. */
final class ScriptLexer {
    /**
     * What makes one of these languages.
     *
     * @param keywords    its words; lower case when {@code ignoreCase}
     * @param line        starts of a comment up to the end of the line
     * @param block       has comments between {@code /*} and {@code *}{@code /}
     * @param quotes      characters that open and close a string
     * @param marks       characters that start an annotation or a variable
     * @param keysByColon a name before ':' is a key
     */
    record Words(Set<String> keywords, boolean ignoreCase, String[] line, boolean block, String quotes, String marks, boolean keysByColon) {
        private static final Words JAVA = c("abstract assert boolean break byte case catch char class continue default do double else enum "
                + "extends final finally float for if implements import instanceof int interface long native new package private protected "
                + "public return short static super switch synchronized this throw throws transient try void volatile while true false null", "\"'", "@");
        private static final Words JAVASCRIPT = c("async await break case catch class const continue debugger default delete do else export "
                + "extends finally for from function if import in instanceof let new of return static super switch this throw try typeof var "
                + "void while with yield true false null undefined interface type enum implements private public readonly", "\"'`", "@");
        private static final Words GROOVY = c("as assert boolean break byte case catch char class continue def default do double else enum "
                + "extends final finally float for if implements import in instanceof int interface long new package private protected public "
                + "return short static super switch this throw throws trait try void while true false null", "\"'", "@");
        private static final Words KOTLIN = c("as break by class companion const constructor continue data do else enum false final for fun get "
                + "if import in init inline interface internal is lateinit null object open operator override package private protected public "
                + "return sealed set super suspend this throw true try typealias val var when where while", "\"'", "@");
        private static final Words SCALA = c("abstract case catch class def do else extends false final finally for forSome if implicit import "
                + "lazy match new null object override package private protected return sealed super this throw trait try true type val var "
                + "while with yield", "\"", "@");
        private static final Words PROTO = c("syntax package import option message enum service rpc returns stream repeated optional required "
                + "oneof map reserved extend double float int32 int64 uint32 uint64 sint32 sint64 fixed32 fixed64 bool string bytes true false", "\"'", "");
        private static final Words JSON = new Words(words("true false null"), false, new String[]{"//"}, true, "\"", "", true);
        private static final Words CSS = new Words(Set.of(), false, new String[0], true, "\"'", "@$", true);
        private static final Words SQL = new Words(words("add all alter and any as asc begin between body by case char check column commit "
                + "constraint create cross current cursor database date declare default delete desc distinct drop else elsif end exception "
                + "execute exists fetch for foreign from full function grant group having if in index inner insert integer into is join key "
                + "left like limit loop merge minus not null number of on open or order out outer over package partition primary procedure "
                + "raise references replace return returning revoke right rollback row rownum select sequence set show table then timestamp to "
                + "trigger truncate type union unique update using values varchar varchar2 view when where while with"),
                true, new String[]{"--"}, true, "'\"", "", false);
        private static final Words SHELL = new Words(words("if then else elif fi for while until do done case esac in function return exit "
                + "export local readonly set unset shift source echo cd test true false"), false, new String[]{"#"}, false, "\"'`", "$", false);
        private static final Words BATCH = new Words(words("if else for in do goto call set setlocal endlocal echo exit rem not exist defined "
                + "errorlevel shift pause cd start off on"), true, new String[]{"::", "rem "}, false, "\"", "%", false);
        private static final Words POWERSHELL = new Words(words("if else elseif for foreach while do until switch function param return try catch "
                + "finally throw begin process end in filter break continue"), true, new String[]{"#"}, false, "\"'", "$", false);
        private static final Words PYTHON = new Words(words("and as assert async await break class continue def del elif else except False finally "
                + "for from global if import in is lambda None nonlocal not or pass raise return True try while with yield"),
                false, new String[]{"#"}, false, "\"'", "@", false);
        private static final Words DOCKER = new Words(words("from run cmd label expose env add copy entrypoint volume user workdir arg onbuild "
                + "stopsignal healthcheck shell as"), true, new String[]{"#"}, false, "\"'", "$", false);

        private static Words c(String keywords, String quotes, String marks) {
            return new Words(words(keywords), false, new String[]{"//"}, true, quotes, marks, false);
        }

        private static Set<String> words(String all) {
            return Set.of(all.split(" "));
        }

        static Words of(Language l) {
            return switch (l) {
                case JAVASCRIPT -> JAVASCRIPT;
                case GROOVY -> GROOVY;
                case KOTLIN -> KOTLIN;
                case SCALA -> SCALA;
                case PROTO -> PROTO;
                case JSON -> JSON;
                case CSS -> CSS;
                case SQL -> SQL;
                case SHELL -> SHELL;
                case BATCH -> BATCH;
                case POWERSHELL -> POWERSHELL;
                case PYTHON -> PYTHON;
                case DOCKERFILE -> DOCKER;
                default -> JAVA;
            };
        }
    }

    private final String s;
    private final Tokens.Builder out;
    private final Words w;
    private int end;

    ScriptLexer(String text, Tokens.Builder out, Words words) {
        this.s = text;
        this.out = out;
        this.w = words;
    }

    void run(int from, int to) {
        end = to;
        int i = from;
        while (i < to) {
            char c = s.charAt(i);
            int e;
            if (c <= ' ') {
                i++;
            } else if (startsComment(i)) {
                e = s.indexOf('\n', i);
                i = add(i, e < 0 ? to : e, TokenKind.COMMENT);
            } else if (w.block && c == '/' && s.startsWith("/*", i)) {
                e = s.indexOf("*/", i + 2);
                i = add(i, e < 0 ? to : e + 2, TokenKind.COMMENT);
            } else if (w.quotes.indexOf(c) >= 0) {
                e = quoted(i, c);
                i = add(i, e, w.keysByColon && isKey(e) ? TokenKind.FIELD : TokenKind.STRING);
            } else if (c >= '0' && c <= '9' || c == '#' && w == Words.CSS && i + 1 < to && Character.digit(s.charAt(i + 1), 16) >= 0 && isHexColour(i + 1)) {
                e = i + 1;
                while (e < to && (Character.isLetterOrDigit(s.charAt(e)) || s.charAt(e) == '.' || s.charAt(e) == '%')) {
                    e++;
                }
                i = add(i, e, TokenKind.NUMBER);
            } else if (w.marks.indexOf(c) >= 0 && i + 1 < to && (isName(s.charAt(i + 1)) || s.charAt(i + 1) == '{')) {
                e = i + 1;
                while (e < to && (isName(s.charAt(e)) || s.charAt(e) == '{' || s.charAt(e) == '}' || w == Words.CSS && s.charAt(e) == '-')) {
                    e++;
                }
                i = add(i, c == '%' && e < to && s.charAt(e) == '%' ? e + 1 : e, TokenKind.ANNOTATION);
            } else if (isName(c)) {
                i = word(i);
            } else {
                i++;
            }
        }
    }

    private int add(int from, int to, TokenKind k) {
        int e = Math.min(to, end);
        out.add(from, e, k);
        return e;
    }

    private int word(int i) {
        int e = i + 1;
        while (e < end && (isName(s.charAt(e)) || w == Words.CSS && s.charAt(e) == '-')) {
            e++;
        }
        String word = s.substring(i, e);
        if (w.keywords.contains(w.ignoreCase ? word.toLowerCase(Locale.ROOT) : word)) {
            out.add(i, e, TokenKind.KEYWORD);
        } else if (w.keysByColon && isKey(e) && !(w == Words.CSS && isSelector(e))) {
            out.add(i, e, TokenKind.FIELD);
        }
        return e;
    }

    /** A line comment starts here; "#" and "rem" only count where a word can start. */
    private boolean startsComment(int i) {
        for (String l : w.line) {
            if (s.regionMatches(w.ignoreCase, i, l, 0, l.length())) {
                return l.length() == 2 && !Character.isLetter(l.charAt(0)) || i == 0 || s.charAt(i - 1) <= ' ';
            }
        }
        return false;
    }

    private int quoted(int from, char quote) {
        int i = from + 1;
        while (i < end) {
            char c = s.charAt(i);
            if (c == '\\' && w != Words.SQL && w != Words.BATCH) {
                i += 2;
            } else if (c == quote) {
                return i + 1;
            } else if (c == '\n' && quote != '`' && w != Words.SQL) {
                return i; // never closed; don't colour the rest of the file
            } else {
                i++;
            }
        }
        return end;
    }

    private boolean isKey(int e) {
        while (e < end && s.charAt(e) == ' ') {
            e++;
        }
        return e < end && s.charAt(e) == ':';
    }

    /** {@code a:hover {}: the colon belongs to a selector when a '{' comes before the next ';'. */
    private boolean isSelector(int e) {
        for (int i = e; i < end; i++) {
            char c = s.charAt(i);
            if (c == '{') {
                return true;
            }
            if (c == ';' || c == '}') {
                return false;
            }
        }
        return false;
    }

    private boolean isHexColour(int from) {
        int e = from;
        while (e < end && Character.digit(s.charAt(e), 16) >= 0) {
            e++;
        }
        int n = e - from;
        return (n == 3 || n == 4 || n == 6 || n == 8) && (e == end || !isName(s.charAt(e)));
    }

    private static boolean isName(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }
}

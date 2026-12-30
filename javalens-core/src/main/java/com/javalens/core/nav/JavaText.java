package com.javalens.core.nav;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Light lexical helpers over decompiled Java text: identifiers, qualifiers, imports. */
public final class JavaText {
    private static final Pattern IMPORT = Pattern.compile("^import\\s+(static\\s+)?([\\w.]+)(\\.\\*)?\\s*;", Pattern.MULTILINE);
    private static final Pattern PACKAGE = Pattern.compile("^package\\s+([\\w.]+)\\s*;", Pattern.MULTILINE);

    private JavaText() {
    }

    /** The identifier around {@code offset} as {@code [start, end)}, or null. */
    public static int[] identifierAt(String text, int offset) {
        if (offset < 0 || offset > text.length()) {
            return null;
        }
        int s = offset;
        while (s > 0 && Character.isJavaIdentifierPart(text.charAt(s - 1))) {
            s--;
        }
        int e = offset;
        while (e < text.length() && Character.isJavaIdentifierPart(text.charAt(e))) {
            e++;
        }
        if (s == e || !Character.isJavaIdentifierStart(text.charAt(s))) {
            return null;
        }
        return new int[]{s, e};
    }

    /** True when {@code offset} is inside a string literal or comment on its line (approximate). */
    public static boolean inStringOrComment(String text, int offset) {
        int ls = text.lastIndexOf('\n', Math.max(0, offset - 1)) + 1;
        boolean str = false;
        boolean chr = false;
        for (int i = ls; i < offset && i < text.length(); i++) {
            char c = text.charAt(i);
            if (str || chr) {
                if (c == '\\') {
                    i++;
                } else if (str && c == '"') {
                    str = false;
                } else if (chr && c == '\'') {
                    chr = false;
                }
            } else if (c == '"') {
                str = true;
            } else if (c == '\'') {
                chr = true;
            } else if (c == '/' && i + 1 < text.length() && text.charAt(i + 1) == '/') {
                return true;
            }
        }
        if (str || chr) {
            return true;
        }
        String line = text.substring(ls, Math.min(text.length(), offset)).stripLeading();
        return line.startsWith("*") || line.startsWith("/*");
    }

    /** The qualifier before {@code start} when preceded by a dot: {@code pricing} in {@code pricing.priceOf}. */
    public static String qualifierBefore(String text, int start) {
        int i = start - 1;
        while (i >= 0 && text.charAt(i) == ' ') {
            i--;
        }
        if (i < 0 || text.charAt(i) != '.') {
            return null;
        }
        i--;
        while (i >= 0 && text.charAt(i) == ' ') {
            i--;
        }
        if (i >= 0 && text.charAt(i) == ')') {
            return ")";
        }
        int e = i + 1;
        while (i >= 0 && (Character.isJavaIdentifierPart(text.charAt(i)) || text.charAt(i) == '.')) {
            i--;
        }
        return e > i + 1 ? text.substring(i + 1, e) : null;
    }

    /** True when the next non-blank character after {@code end} is '('. */
    public static boolean isCall(String text, int end) {
        int i = end;
        while (i < text.length() && text.charAt(i) == ' ') {
            i++;
        }
        return i < text.length() && text.charAt(i) == '(';
    }

    /** True when the identifier is preceded by {@code new}. */
    public static boolean afterNew(String text, int start) {
        int i = start - 1;
        while (i >= 0 && text.charAt(i) == ' ') {
            i--;
        }
        return i >= 2 && text.startsWith("new", i - 2) && (i - 3 < 0 || !Character.isJavaIdentifierPart(text.charAt(i - 3)));
    }

    public static String packageOf(String text) {
        Matcher m = PACKAGE.matcher(text);
        return m.find() ? m.group(1) : "";
    }

    /** Single-type imports: simple name → qualified name. */
    public static Map<String, String> imports(String text) {
        Map<String, String> out = new LinkedHashMap<>();
        Matcher m = IMPORT.matcher(text);
        while (m.find()) {
            if (m.group(1) == null && m.group(3) == null) {
                String q = m.group(2);
                out.put(q.substring(q.lastIndexOf('.') + 1), q);
            }
        }
        return out;
    }

    /** On-demand imports ({@code import a.b.*;}): the package or type names. */
    public static List<String> wildcardImports(String text) {
        List<String> out = new ArrayList<>();
        Matcher m = IMPORT.matcher(text);
        while (m.find()) {
            if (m.group(1) == null && m.group(3) != null) {
                out.add(m.group(2));
            }
        }
        return out;
    }

    /**
     * Declared type of a local variable, parameter or field named {@code var} visible before
     * {@code offset}: {@code BigDecimal total = …} → {@code BigDecimal}.
     */
    public static String declaredTypeOf(String text, String var, int offset) {
        int[] d = declarationBefore(text, var, offset);
        if (d != null) {
            return text.substring(d[0], d[1]);
        }
        return declaredTypeOfAnywhere(text, var, offset);
    }

    private static Pattern declarationPattern(String var) {
        return Pattern.compile("([A-Z][\\w$]*(?:\\.[A-Z][\\w$]*)*)(?:<[^;(){}=]*>)?(?:\\[\\])*\\s+" + Pattern.quote(var)
                + "\\s*[=;,):]");
    }

    /**
     * The nearest declaration of {@code var} before {@code offset}: {@code [typeStart, typeEnd]}
     * of its declared type, or null.
     */
    public static int[] declarationBefore(String text, String var, int offset) {
        Matcher m = declarationPattern(var).matcher(text);
        int[] best = null;
        while (m.find() && m.start() < offset) {
            best = new int[]{m.start(1), m.end(1)};
        }
        return best;
    }

    /**
     * Brace nesting depth at {@code offset}, skipping braces in strings, characters and comments:
     * 1 inside a top-level class body, 2 or more inside a method.
     */
    public static int braceDepth(String text, int offset) {
        int depth = 0;
        int n = Math.min(offset, text.length());
        for (int i = 0; i < n; i++) {
            char c = text.charAt(i);
            if (c == '"' || c == '\'') {
                char q = c;
                for (i++; i < n && text.charAt(i) != q && text.charAt(i) != '\n'; i++) {
                    if (text.charAt(i) == '\\') {
                        i++;
                    }
                }
            } else if (c == '/' && i + 1 < n && text.charAt(i + 1) == '/') {
                while (i < n && text.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '/' && i + 1 < n && text.charAt(i + 1) == '*') {
                int end = text.indexOf("*/", i + 2);
                i = end < 0 ? n : end + 1;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
            }
        }
        return depth;
    }

    /**
     * Number of arguments of the call whose '(' follows {@code end}, counting top-level commas;
     * -1 when the parentheses are not closed on the same statement.
     */
    public static int argumentCount(String text, int end) {
        int i = end;
        while (i < text.length() && text.charAt(i) == ' ') {
            i++;
        }
        if (i >= text.length() || text.charAt(i) != '(') {
            return -1;
        }
        int depth = 0;
        int commas = 0;
        boolean any = false;
        for (int j = i; j < text.length(); j++) {
            char c = text.charAt(j);
            if (c == '"' || c == '\'') {
                char q = c;
                for (j++; j < text.length() && text.charAt(j) != q && text.charAt(j) != '\n'; j++) {
                    if (text.charAt(j) == '\\') {
                        j++;
                    }
                }
                any = true;
            } else if (c == '(' || c == '[' || c == '{') {
                depth++;
            } else if (c == ')' || c == ']' || c == '}') {
                depth--;
                if (depth == 0) {
                    return any ? commas + 1 : 0;
                }
            } else if (c == ',' && depth == 1) {
                commas++;
            } else if (c == ';') {
                return -1;
            } else if (depth >= 1 && !Character.isWhitespace(c)) {
                any = true;
            }
        }
        return -1;
    }

    private static String declaredTypeOfAnywhere(String text, String var, int offset) {
        Matcher m = declarationPattern(var).matcher(text);
        return m.find() ? m.group(1) : null;
    }
}

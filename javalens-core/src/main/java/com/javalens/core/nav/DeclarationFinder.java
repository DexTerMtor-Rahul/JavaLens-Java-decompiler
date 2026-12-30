package com.javalens.core.nav;

import com.javalens.core.SourceDocument;
import com.javalens.index.Signatures;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds the line that declares a type or member in decompiled text. */
public final class DeclarationFinder {
    private DeclarationFinder() {
    }

    /**
     * 1-based output line of the declaration, or 0. Uses the original line number from the
     * index when the document has a line map, and text patterns otherwise.
     *
     * @param originalLine first code line of the member from the class file, or 0
     */
    public static int find(SourceDocument doc, String typeInternalName, String memberName, String memberDesc, int originalLine) {
        String[] lines = doc.lines();
        if (!doc.java()) {
            return findInBytecode(lines, memberName, memberDesc);
        }
        if (memberName == null) {
            return findType(lines, Signatures.simpleTypeName(typeInternalName));
        }
        String name = memberName.equals("<init>") ? Signatures.simpleTypeName(typeInternalName) : memberName;
        if (name.contains(".")) {
            name = name.substring(name.lastIndexOf('.') + 1);
        }
        boolean method = memberDesc == null || memberDesc.startsWith("(");
        int params = memberDesc != null && memberDesc.startsWith("(") ? Signatures.parameterTypes(memberDesc).size() : -1;
        // 1. Via the line map: the member's first statement, then search upward for the signature.
        if (originalLine > 0) {
            int out = doc.lineMap().outputLineOf(originalLine);
            for (int i = out - 1; out > 0 && i >= Math.max(0, out - 12); i--) {
                if (isDeclaration(lines[i], name, method, params)) {
                    return i + 1;
                }
            }
        }
        // 2. Text search for a declaration with the right arity.
        int fallback = 0;
        for (int i = 0; i < lines.length; i++) {
            if (isDeclaration(lines[i], name, method, params)) {
                return i + 1;
            }
            if (fallback == 0 && isDeclaration(lines[i], name, method, -1)) {
                fallback = i + 1;
            }
        }
        return fallback;
    }

    static int findType(String[] lines, String simple) {
        String s = simple.contains(".") ? simple.substring(simple.lastIndexOf('.') + 1) : simple;
        Pattern p = Pattern.compile("\\b(class|interface|enum|record|@interface)\\s+" + Pattern.quote(s) + "\\b");
        for (int i = 0; i < lines.length; i++) {
            if (p.matcher(lines[i]).find() && !lines[i].stripLeading().startsWith("//")) {
                return i + 1;
            }
        }
        return 0;
    }

    static boolean isDeclaration(String line, String name, boolean method, int params) {
        String l = line.strip();
        if (l.startsWith("//") || l.startsWith("*") || l.startsWith("return ") || l.startsWith("@")) {
            return false;
        }
        if (method) {
            Matcher m = Pattern.compile("(^|[\\s<>\\],])" + Pattern.quote(name) + "\\s*\\(([^)]*)\\)?").matcher(l);
            if (!m.find()) {
                return false;
            }
            String before = l.substring(0, m.start() + m.group(1).length()).strip();
            boolean decl;
            if (before.isEmpty()) {
                // "OrderService(…) {" is a package-private constructor; "validate(x);" is a call.
                decl = l.endsWith("{") || l.contains(") throws ");
            } else {
                // Modifiers, annotations and a return type only: no assignment, call or keyword.
                decl = DECL_PREFIX.matcher(before).matches() && !STATEMENT_START.matcher(before).find();
            }
            return decl && arityMatches(m.group(2), params);
        }
        Matcher m = Pattern.compile("\\s" + Pattern.quote(name) + "\\s*(=|;|,)").matcher(" " + l);
        if (!m.find()) {
            return false;
        }
        String before = (" " + l).substring(0, m.start()).strip();
        return !before.isEmpty() && !before.contains("=") && !before.contains("(") && !before.endsWith(".")
                && !before.startsWith("return");
    }

    private static final Pattern DECL_PREFIX = Pattern.compile("[\\w$<>\\[\\],.?@\\s]+");
    private static final Pattern STATEMENT_START = Pattern.compile(
            "^(return|throw|new|else|case|yield|assert)\\b|\\bnew\\s|\\.$");

    private static boolean arityMatches(String args, int params) {
        if (params < 0 || args == null) {
            return true;
        }
        String a = args.strip();
        if (a.isEmpty()) {
            return params == 0;
        }
        int depth = 0;
        int commas = 0;
        for (char c : a.toCharArray()) {
            if (c == '<') {
                depth++;
            } else if (c == '>') {
                depth--;
            } else if (c == ',' && depth == 0) {
                commas++;
            }
        }
        return commas + 1 == params;
    }

    static int findInBytecode(String[] lines, String memberName, String memberDesc) {
        if (memberName == null) {
            return 1;
        }
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i];
            if (l.startsWith("  ") && !l.startsWith("   ") && (l.contains(" " + memberName + "(") || l.contains(" " + memberName + " "))
                    && (memberDesc == null || l.contains(memberDesc))) {
                return i + 1;
            }
        }
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].startsWith("  ") && lines[i].contains(" " + memberName)) {
                return i + 1;
            }
        }
        return 0;
    }

    /** Output lines (1-based) that declare members, for code-vision hints: [line, memberIndex]. */
    public static List<int[]> memberLines(SourceDocument doc, List<String[]> members) {
        java.util.ArrayList<int[]> out = new java.util.ArrayList<>();
        for (int i = 0; i < members.size(); i++) {
            String[] m = members.get(i);
            int ln = find(doc, m[0], m[1], m[2], Integer.parseInt(m[3]));
            if (ln > 0) {
                out.add(new int[]{ln, i});
            }
        }
        return out;
    }
}

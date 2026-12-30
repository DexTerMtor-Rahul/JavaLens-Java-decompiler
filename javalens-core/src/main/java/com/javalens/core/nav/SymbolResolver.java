package com.javalens.core.nav;

import com.javalens.core.SourceDocument;
import com.javalens.core.Workspace;
import com.javalens.index.Signatures;
import com.javalens.index.Sym;
import com.javalens.index.SymbolKind;
import com.javalens.index.WorkspaceIndex;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Resolves an identifier in decompiled text to declarations, using the text's imports and
 * package plus the workspace index. The decompiler is not asked for a symbol map, so any engine's
 * output gets hyperlinks.
 */
public final class SymbolResolver {
    private final Workspace workspace;

    public SymbolResolver(Workspace workspace) {
        this.workspace = workspace;
    }

    /** Candidates for the identifier at {@code offset}; empty when nothing resolves. */
    public List<Target> resolve(SourceDocument doc, int offset) {
        String text = doc.text();
        int[] id = JavaText.identifierAt(text, offset);
        if (id == null || JavaText.inStringOrComment(text, id[0])) {
            return List.of();
        }
        String word = text.substring(id[0], id[1]);
        if (isKeyword(word)) {
            return List.of();
        }
        String qualifier = JavaText.qualifierBefore(text, id[0]);
        boolean call = JavaText.isCall(text, id[1]);
        boolean upper = Character.isUpperCase(word.charAt(0));
        Context ctx = new Context(doc, text);

        // Types: Foo, new Foo(…), Foo.bar, com.acme.Foo
        if (upper && (!call || JavaText.afterNew(text, id[0]))) {
            if (qualifier != null && !qualifier.equals(")") && Character.isLowerCase(qualifier.charAt(0))
                    && qualifier.contains(".")) {
                String fq = (qualifier + "." + word).replace('.', '/');
                if (exists(fq)) {
                    return List.of(typeTarget(fq));
                }
            }
            if (qualifier == null || qualifier.equals("this") || Character.isUpperCase(qualifier.charAt(0))) {
                String outerQualifier = qualifier != null && Character.isUpperCase(qualifier.charAt(0)) ? qualifier : null;
                String t = outerQualifier != null ? ctx.resolveType(outerQualifier) : null;
                if (t != null && exists(t + "$" + word)) {
                    return List.of(typeTarget(t + "$" + word));
                }
                if (outerQualifier == null) {
                    String type = ctx.resolveType(word);
                    if (type != null) {
                        return List.of(typeTarget(type));
                    }
                }
            }
        }

        // Members: qualifier decides the owner type.
        String owner = ownerFor(ctx, doc, qualifier, id[0], 0);

        // A variable (local, parameter or field) that is not called: go to its class, as JD-GUI does.
        if (!call && !upper) {
            String varType = null;
            if (qualifier == null || qualifier.equals("this")) {
                varType = "this".equals(qualifier) ? ctx.typeOfField(doc.internalName(), word) : ctx.typeOfVariable(word, id[0]);
            } else if (owner != null) {
                varType = ctx.typeOfField(owner, word);
            }
            if (varType != null && exists(varType)) {
                return List.of(typeTarget(varType));
            }
            if (varType != null && workspace.findClass(varType, doc.archive()).isPresent()) {
                return List.of(typeTarget(varType));
            }
            if (owner != null) {
                Optional<Sym> f = findMember(owner, word, false);
                if (f.isPresent()) {
                    return List.of(Target.of(f.get()));
                }
            }
            return List.of();
        }

        List<Target> out = new ArrayList<>();
        if (owner != null) {
            Optional<Sym> m = findMember(owner, word, call);
            if (m.isPresent()) {
                return List.of(Target.of(m.get()));
            }
            // Inherited from a JDK or unindexed class (e.g. Exception.getMessage from Throwable).
            String declaring = unindexedDeclarer(owner, word, call, doc);
            if (declaring != null) {
                return List.of(new Target(declaring, word, null, call ? SymbolKind.METHOD : SymbolKind.FIELD, null));
            }
        }
        // Fall back to members with this name in types the class imports, then anywhere.
        Set<Sym> seen = new LinkedHashSet<>();
        for (String imported : ctx.imports.values()) {
            findMember(imported.replace('.', '/'), word, call).ifPresent(seen::add);
        }
        if (seen.isEmpty()) {
            for (var hit : workspace.index().search((call ? "m:" : "") + word, new com.javalens.index.query.SearchOptions(20, true)).hits()) {
                Sym s = hit.sym();
                if (s.kind().isMember() && s.name().equals(word) && (call == s.kind().isMethod())) {
                    seen.add(s);
                }
            }
        }
        for (Sym s : seen) {
            out.add(Target.of(s));
        }
        return out;
    }

    /**
     * What Find Usages, Call Hierarchy and Copy Reference act on.
     *
     * @param sym  the indexed symbol
     * @param note why it is not the identifier itself, e.g. "type of local variable order"; null otherwise
     */
    public record UsageTarget(Sym sym, String note) {
    }

    /**
     * The symbol at {@code offset} for Find Usages: unlike {@link #resolve} (which takes a variable to
     * its class, as JD-GUI does for Ctrl+Click) a field gives the field, and a call gives the
     * overload with a matching argument count. A local variable or parameter gives its type, with
     * a note saying so. Null when nothing indexed is there.
     */
    public UsageTarget usageTarget(SourceDocument doc, int offset) {
        String text = doc.text();
        int[] id = JavaText.identifierAt(text, offset);
        if (id == null || JavaText.inStringOrComment(text, id[0])) {
            return null;
        }
        String word = text.substring(id[0], id[1]);
        if (isKeyword(word)) {
            return null;
        }
        String qualifier = JavaText.qualifierBefore(text, id[0]);
        boolean call = JavaText.isCall(text, id[1]);
        boolean upper = Character.isUpperCase(word.charAt(0));
        Context ctx = new Context(doc, text);
        if (!call && !upper) {
            String owner = ownerFor(ctx, doc, qualifier, id[0], 0);
            if (qualifier == null) {
                int[] decl = JavaText.declarationBefore(text, word, id[0]);
                if (decl != null && (JavaText.braceDepth(text, decl[0]) >= 2 || inParameterList(text, decl[0]))) {
                    // A local variable or parameter: report its type.
                    String declared = text.substring(decl[0], decl[1]);
                    String type = declared.contains(".") ? ctx.toInternal(declared) : ctx.resolveType(declared);
                    Optional<Sym> t = type == null ? Optional.empty() : workspace.index().findType(type);
                    return t.map(sym -> new UsageTarget(sym, "type of local variable " + word)).orElse(null);
                }
            }
            if (owner != null) {
                Optional<Sym> f = workspace.index().findMember(owner, word, null, x -> x.kind() == SymbolKind.FIELD);
                if (f.isPresent()) {
                    return new UsageTarget(f.get(), null);
                }
            }
        } else if (call && !(upper && JavaText.afterNew(text, id[0]))) {
            String owner = ownerFor(ctx, doc, qualifier, id[0], 0);
            if (owner != null) {
                Sym m = overload(owner, word, JavaText.argumentCount(text, id[1]));
                if (m != null) {
                    return new UsageTarget(m, null);
                }
            }
        } else if (upper && call) {
            // new Foo(a, b): the constructor with that many arguments, else the type.
            String type = ctx.resolveType(word);
            if (type != null) {
                Sym ctor = overload(type, "<init>", JavaText.argumentCount(text, id[1]));
                if (ctor != null) {
                    return new UsageTarget(ctor, null);
                }
            }
        }
        for (Target t : resolve(doc, offset)) {
            if (t.sym() != null) {
                return new UsageTarget(t.sym(), null);
            }
        }
        return null;
    }

    /** True when {@code offset} sits inside an unclosed {@code (} of the current declaration: a parameter. */
    private static boolean inParameterList(String text, int offset) {
        int depth = 0;
        for (int i = offset - 1; i >= 0; i--) {
            char c = text.charAt(i);
            if (c == ')') {
                depth++;
            } else if (c == '(') {
                if (depth == 0) {
                    return true;
                }
                depth--;
            } else if (c == ';' || c == '{' || c == '}') {
                return false;
            }
        }
        return false;
    }

    /** The method {@code name} of {@code owner} (or a super type) with {@code args} parameters; the first when ambiguous. */
    private Sym overload(String owner, String name, int args) {
        WorkspaceIndex idx = workspace.index();
        List<Sym> all = new ArrayList<>();
        List<String> types = new ArrayList<>();
        types.add(owner);
        types.addAll(idx.allSupertypes(owner));
        for (String t : types) {
            Optional<Sym> type = idx.findType(t);
            if (type.isEmpty()) {
                continue;
            }
            for (Sym m : idx.members(type.get())) {
                if (m.kind().isMethod() && m.jvmName().equals(name)) {
                    all.add(m);
                }
            }
            if (!all.isEmpty()) {
                break; // nearest declaring type wins
            }
        }
        if (all.isEmpty()) {
            return null;
        }
        if (args >= 0) {
            for (Sym m : all) {
                if (Signatures.parameterTypes(m.desc()).size() == args) {
                    return m;
                }
            }
        }
        return all.get(0);
    }

    /**
     * Owner type of a member access from its qualifier: the current class for none, this or
     * super; a type for {@code Foo.}; a variable's type for {@code foo.}; and the return type of
     * the previous call for chains like {@code a.b().c()}.
     */
    private String ownerFor(Context ctx, SourceDocument doc, String qualifier, int start, int depth) {
        String text = doc.text();
        if (qualifier == null || qualifier.equals("this") || qualifier.equals("super")) {
            String owner = doc.internalName();
            if ("super".equals(qualifier)) {
                List<String[]> sup = workspace.index().supertypesOf(owner);
                for (String[] s : sup) {
                    if (s[1].equals("extends")) {
                        return s[0];
                    }
                }
            }
            return owner;
        }
        if (qualifier.equals(")")) {
            return depth > 8 ? null : returnTypeOfPreviousCall(ctx, doc, text, start, depth);
        }
        String q = qualifier.startsWith("this.") ? qualifier.substring(5) : qualifier;
        if (q.contains(".")) {
            // a.b.c: resolve step by step (fields of fields), or a qualified type name.
            String[] parts = q.split("\\.");
            String cur = Character.isUpperCase(parts[0].charAt(0)) ? ctx.resolveType(parts[0]) : ctx.typeOfVariable(parts[0], start);
            if (cur == null && Character.isLowerCase(parts[0].charAt(0))) {
                String fq = q.replace('.', '/');
                return exists(fq) ? fq : null;
            }
            for (int i = 1; i < parts.length && cur != null; i++) {
                String nested = cur + "$" + parts[i];
                cur = Character.isUpperCase(parts[i].charAt(0)) && exists(nested) ? nested : ctx.typeOfField(cur, parts[i]);
            }
            return cur;
        }
        return Character.isUpperCase(q.charAt(0)) ? ctx.resolveType(q) : ctx.typeOfVariable(q, start);
    }

    /** For {@code x.foo(…).bar}, the type {@code foo} returns (or the type of {@code new Foo(…)}). */
    private String returnTypeOfPreviousCall(Context ctx, SourceDocument doc, String text, int start, int depth) {
        int i = start - 1;
        while (i >= 0 && text.charAt(i) != '.') {
            i--;
        }
        i--;
        while (i >= 0 && text.charAt(i) == ' ') {
            i--;
        }
        if (i < 0 || text.charAt(i) != ')') {
            return null;
        }
        int level = 0;
        for (; i >= 0; i--) {
            char c = text.charAt(i);
            if (c == ')') {
                level++;
            } else if (c == '(' && --level == 0) {
                break;
            }
        }
        int nameEnd = i;
        while (nameEnd > 0 && text.charAt(nameEnd - 1) == ' ') {
            nameEnd--;
        }
        int nameStart = nameEnd;
        while (nameStart > 0 && Character.isJavaIdentifierPart(text.charAt(nameStart - 1))) {
            nameStart--;
        }
        if (nameStart == nameEnd) {
            return null;
        }
        String name = text.substring(nameStart, nameEnd);
        if (JavaText.afterNew(text, nameStart)) {
            return ctx.resolveType(name);
        }
        String prevQualifier = JavaText.qualifierBefore(text, nameStart);
        String prevOwner = ownerFor(ctx, doc, prevQualifier, nameStart, depth + 1);
        if (prevOwner == null) {
            return null;
        }
        Optional<Sym> m = findMember(prevOwner, name, true);
        if (m.isEmpty() || m.get().desc() == null) {
            return null;
        }
        return objectType(m.get().desc().substring(m.get().desc().indexOf(')') + 1));
    }

    /**
     * Walks from {@code owner} up through super classes and interfaces that are not in the index
     * (JDK classes, read from their bytes) and returns the first that declares {@code name}.
     */
    private String unindexedDeclarer(String owner, String name, boolean method, SourceDocument doc) {
        java.util.ArrayDeque<String> todo = new java.util.ArrayDeque<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        todo.add(owner);
        while (!todo.isEmpty() && seen.size() < 64) {
            String t = todo.poll();
            if (!seen.add(t)) {
                continue;
            }
            if (exists(t)) {
                for (String[] s : workspace.index().supertypesOf(t)) {
                    todo.add(s[0]);
                }
                continue;
            }
            byte[] bytes = workspace.classBytes(t, doc.archive());
            if (bytes == null) {
                continue;
            }
            boolean[] found = {false};
            String[] supers = {null};
            java.util.List<String> itfs = new java.util.ArrayList<>();
            new org.objectweb.asm.ClassReader(bytes).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                @Override
                public void visit(int v, int a, String n, String sig, String sup, String[] interfaces) {
                    supers[0] = sup;
                    if (interfaces != null) {
                        itfs.addAll(java.util.List.of(interfaces));
                    }
                }

                @Override
                public org.objectweb.asm.MethodVisitor visitMethod(int a, String n, String d, String s, String[] e) {
                    if (method && n.equals(name)) {
                        found[0] = true;
                    }
                    return null;
                }

                @Override
                public org.objectweb.asm.FieldVisitor visitField(int a, String n, String d, String s, Object v) {
                    if (!method && n.equals(name)) {
                        found[0] = true;
                    }
                    return null;
                }
            }, org.objectweb.asm.ClassReader.SKIP_CODE | org.objectweb.asm.ClassReader.SKIP_DEBUG);
            if (found[0]) {
                return t;
            }
            if (supers[0] != null) {
                todo.add(supers[0]);
            }
            todo.addAll(itfs);
        }
        return null;
    }

    /** Internal name of an object (or object array) descriptor, else null. */
    static String objectType(String desc) {
        if (desc == null) {
            return null;
        }
        String d = desc;
        while (d.startsWith("[")) {
            d = d.substring(1);
        }
        return d.startsWith("L") && d.endsWith(";") ? d.substring(1, d.length() - 1) : null;
    }

    private Optional<Sym> findMember(String owner, String name, boolean call) {
        WorkspaceIndex idx = workspace.index();
        if (call) {
            Optional<Sym> m = idx.findMember(owner, name, null, s -> s.kind().isMethod());
            if (m.isPresent()) {
                return m;
            }
            if (name.equals(Signatures.simpleTypeName(owner))) {
                return idx.findMember(owner, "<init>", null);
            }
            return Optional.empty();
        }
        Optional<Sym> f = idx.findMember(owner, name, null, s -> s.kind() == SymbolKind.FIELD);
        return f.isPresent() ? f : idx.findMember(owner, name, null, s -> s.kind().isMethod());
    }

    /** A type target carrying its index symbol when the type is indexed. */
    private Target typeTarget(String internalName) {
        return workspace.index().findType(internalName).map(Target::of).orElseGet(() -> Target.type(internalName));
    }

    private boolean exists(String internalName) {
        return workspace.index().findType(internalName).isPresent();
    }

    private static boolean isKeyword(String w) {
        return switch (w) {
            case "public", "private", "protected", "static", "final", "class", "interface", "enum", "record", "void",
                    "int", "long", "boolean", "byte", "char", "short", "float", "double", "return", "new", "this",
                    "super", "if", "else", "for", "while", "do", "switch", "case", "default", "try", "catch", "finally",
                    "throw", "throws", "extends", "implements", "import", "package", "null", "true", "false", "var",
                    "abstract", "synchronized", "volatile", "transient", "native", "instanceof", "break", "continue",
                    "assert", "yield", "sealed", "permits" -> true;
            default -> false;
        };
    }

    /** Name resolution context of one document. */
    private final class Context {
        final SourceDocument doc;
        final String text;
        final Map<String, String> imports;
        final List<String> wildcards;
        final String pkg;

        Context(SourceDocument doc, String text) {
            this.doc = doc;
            this.text = text;
            this.imports = JavaText.imports(text);
            this.wildcards = JavaText.wildcardImports(text);
            this.pkg = JavaText.packageOf(text).replace('.', '/');
        }

        /** Internal name for a simple type name as seen from this document, or null. */
        String resolveType(String simple) {
            String q = imports.get(simple);
            if (q != null) {
                return toInternal(q);
            }
            // Nested in this class or its outer classes.
            String cur = doc.internalName();
            String nested = cur + "$" + simple;
            if (exists(nested)) {
                return nested;
            }
            if (Signatures.simpleTypeName(cur).equals(simple)) {
                return cur;
            }
            String same = pkg.isEmpty() ? simple : pkg + "/" + simple;
            if (exists(same) || workspace.findClass(same, doc.archive()).isPresent()) {
                return same;
            }
            for (String w : wildcards) {
                String cand = w.replace('.', '/') + "/" + simple;
                if (exists(cand) || workspace.findClass(cand, doc.archive()).isPresent()) {
                    return cand;
                }
            }
            String lang = "java/lang/" + simple;
            if (workspace.findClass(lang, doc.archive()).isPresent()) {
                return lang;
            }
            // Inherited nested types.
            for (String sup : workspace.index().allSupertypes(cur)) {
                if (exists(sup + "$" + simple)) {
                    return sup + "$" + simple;
                }
            }
            return null;
        }

        /** "a.b.Outer.Inner" → "a/b/Outer$Inner" when the nested form exists. */
        String toInternal(String qualified) {
            String plain = qualified.replace('.', '/');
            if (exists(plain) || workspace.findClass(plain, doc.archive()).isPresent()) {
                return plain;
            }
            String s = plain;
            int i;
            while ((i = s.lastIndexOf('/')) > 0) {
                s = s.substring(0, i) + "$" + s.substring(i + 1);
                if (exists(s)) {
                    return s;
                }
            }
            return plain;
        }

        /**
         * Type of a local, parameter or field named {@code var}: the nearest declaration before
         * {@code offset} in the text wins (locals shadow fields), then fields of this class and its
         * super classes from the index.
         */
        String typeOfVariable(String var, int offset) {
            String declared = JavaText.declaredTypeOf(text, var, offset);
            if (declared != null) {
                String t = declared.contains(".") ? toInternal(declared) : resolveType(declared);
                if (t != null) {
                    return t;
                }
            }
            return typeOfField(doc.internalName(), var);
        }

        /** Declared type of field {@code name} in {@code owner} or its super types, or null. */
        String typeOfField(String owner, String name) {
            Optional<Sym> f = workspace.index().findMember(owner, name, null, s -> s.kind() == SymbolKind.FIELD);
            if (f.isPresent() && f.get().kind() == SymbolKind.FIELD) {
                return objectType(f.get().desc());
            }
            return null;
        }
    }
}

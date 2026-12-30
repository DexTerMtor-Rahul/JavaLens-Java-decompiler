package com.javalens.ui.common.editor;

import com.javalens.api.vfs.Archive;
import com.javalens.core.nav.Target;
import com.javalens.index.Signatures;
import com.javalens.index.Sym;
import com.javalens.index.SymbolKind;
import com.javalens.index.WorkspaceIndex;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** How a class, method or field is written, and what belongs to it. */
public final class Symbols {
    /** Shown when a command needs a name and the caret isn't on one. */
    public static final String NO_SYMBOL = "No class, method or field here. Put the caret on a name.";

    private static final Pattern BYTECODE_MEMBER = Pattern.compile("(?:INVOKE\\w*|[GP]ET(?:FIELD|STATIC))\\s+([\\w/$]+)\\.([\\w$<>]+)\\s*(\\S*)");
    private static final Pattern BYTECODE_TYPE = Pattern.compile("(?:NEW|CHECKCAST|INSTANCEOF|ANEWARRAY)\\s+([\\w/$]+)");

    private Symbols() {
    }

    /** {@code OrderService}, {@code placeOrder()}, {@code total}. */
    public static String shortName(Sym s) {
        if (s.kind().isType()) {
            return s.name();
        }
        if (s.kind() == SymbolKind.CONSTRUCTOR) {
            return Signatures.simpleTypeName(s.owner()) + "()";
        }
        return s.kind().isMethod() ? s.name() + "()" : s.name();
    }

    /** With parameters and result, as in a list of members. */
    public static String signature(Sym s) {
        if (s.kind().isType()) {
            return s.name();
        }
        String suffix = Signatures.typeSuffix(s);
        return Signatures.nameWithParams(s) + (suffix.isEmpty() ? "" : " : " + suffix);
    }

    /** {@code com.acme.OrderService#placeOrder}, which finds it again in an IDE or a search. */
    public static String reference(Sym s) {
        String owner = Signatures.javaName(s.owner());
        return s.kind().isType() ? owner : owner + "#" + s.name();
    }

    /** {@code com.acme.OrderService.placeOrder(OrderRequest)}: with the package, also for a member. */
    public static String qualified(Sym s) {
        return s.kind().isMember() ? Signatures.javaName(s.owner()) + "." + Signatures.nameWithParams(s) : Signatures.qualified(s);
    }

    /** The type a symbol is about: the type itself, a field's type when it is indexed, otherwise the owner. */
    public static String typeOf(WorkspaceIndex index, Sym s) {
        if (s.kind() == SymbolKind.FIELD && s.desc() != null) {
            String d = s.desc().replaceFirst("^\\[+", "");
            if (d.startsWith("L") && d.endsWith(";")) {
                String t = d.substring(1, d.length() - 1);
                if (index.findType(t).isPresent()) {
                    return t;
                }
            }
        }
        return s.owner();
    }

    /** Methods that implement or override a method, or the sub types of a type or of a field's type. */
    public static List<Target> implementations(WorkspaceIndex index, Sym s) {
        List<Target> out = new ArrayList<>();
        if (s.kind().isMethod()) {
            index.implementations(s).forEach(m -> out.add(Target.of(m)));
        } else {
            index.allSubtypes(typeOf(index, s)).forEach(t -> index.findType(t).ifPresent(x -> out.add(Target.of(x))));
        }
        return out;
    }

    /** What an instruction names: the called method, the field, the class it creates. */
    public static Optional<Sym> inInstruction(WorkspaceIndex index, String line) {
        Matcher m = BYTECODE_MEMBER.matcher(line);
        if (m.find()) {
            return index.findMember(m.group(1), m.group(2), m.group(3).startsWith("(") ? m.group(3) : null);
        }
        Matcher t = BYTECODE_TYPE.matcher(line);
        return t.find() ? index.findType(t.group(1)) : Optional.empty();
    }

    /** Class and name, as in a chain of calls: {@code OrderService.placeOrder}, {@code new Order}, or only the class. */
    public static String withClass(Sym s) {
        String type = Signatures.simpleTypeName(s.owner());
        return s.kind().isType() ? type : s.kind() == SymbolKind.CONSTRUCTOR ? "new " + type : type + "." + s.name();
    }

    /** The same class or member in an index that was read again, rather from the archive it was in. Null when it is gone. */
    public static Sym again(WorkspaceIndex index, Sym s) {
        Sym type = type(index, s.owner(), s.archive().archive());
        if (type == null || s.kind().isType()) {
            return type;
        }
        return index.members(type).stream().filter(m -> m.jvmName().equals(s.jvmName()) && m.desc().equals(s.desc())).findFirst().orElse(null);
    }

    /** The class of this name in one archive, or else in any other: many jars hold the same classes. Null when none has it. */
    public static Sym type(WorkspaceIndex index, String internalName, Archive in) {
        List<Sym> all = index.findTypes(internalName);
        return all.stream().filter(s -> s.archive().archive() == in).findFirst().orElse(all.isEmpty() ? null : all.get(0));
    }

    /** The name a target has in the text, to select it there. */
    public static String nameInText(Target t) {
        String n = t.memberName() == null || "<init>".equals(t.memberName()) ? Signatures.simpleTypeName(t.internalName()) : t.memberName();
        return n.substring(n.lastIndexOf('.') + 1);
    }

    /**
     * What is known about a name, for the card under the pointer.
     *
     * @param sym null when it is not in the index
     */
    public record Info(String title, String detail, String from, Sym sym) {
    }

    public static Info info(List<Target> targets) {
        Target t = targets.get(0);
        Sym s = t.sym();
        String more = targets.size() > 1 ? targets.size() + " candidates" : null;
        if (s == null) {
            return new Info(t.label(), t.kind().name().toLowerCase(Locale.ROOT) + " · not in the index (JDK or a missing library)", more, null);
        }
        String kind = s.kind().name().toLowerCase(Locale.ROOT);
        String from = s.archive().name() + (s.line() > 0 ? " · line " + s.line() : "") + (more == null ? "" : " · " + more);
        return s.kind().isType() ? new Info(Signatures.javaName(s.owner()), kind, from, s)
                : new Info(signature(s), kind + " in " + Signatures.javaName(s.owner()), from, s);
    }
}

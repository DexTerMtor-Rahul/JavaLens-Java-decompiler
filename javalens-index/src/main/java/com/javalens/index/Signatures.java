package com.javalens.index;

import java.util.ArrayList;
import java.util.List;

/** Formats descriptors and names for display: {@code placeOrder(OrderRequest) : Order}. */
public final class Signatures {
    private Signatures() {
    }

    /** {@code com/acme/Foo$Bar} → {@code Foo.Bar}. */
    public static String simpleTypeName(String internalName) {
        if (internalName == null) {
            return "";
        }
        String s = internalName.substring(internalName.lastIndexOf('/') + 1);
        return s.replace('$', '.');
    }

    /** {@code com/acme/Foo$Bar} → {@code com.acme.Foo.Bar}. */
    public static String javaName(String internalName) {
        return internalName == null ? "" : internalName.replace('/', '.').replace('$', '.');
    }

    /** {@code com/acme/Foo} → {@code com.acme}. */
    public static String packageName(String internalName) {
        if (internalName == null) {
            return "";
        }
        int i = internalName.lastIndexOf('/');
        return i < 0 ? "" : internalName.substring(0, i).replace('/', '.');
    }

    /** Simple names of parameter types: {@code (Ljava/lang/String;I)V} → [String, int]. */
    public static List<String> parameterTypes(String methodDesc) {
        List<String> out = new ArrayList<>();
        if (methodDesc == null || !methodDesc.startsWith("(")) {
            return out;
        }
        int i = 1;
        while (i < methodDesc.length() && methodDesc.charAt(i) != ')') {
            int[] end = new int[1];
            out.add(typeName(methodDesc, i, end));
            i = end[0];
        }
        return out;
    }

    /** Simple name of the return type, or of a field type. */
    public static String returnType(String desc) {
        if (desc == null) {
            return "";
        }
        int i = desc.startsWith("(") ? desc.indexOf(')') + 1 : 0;
        return typeName(desc, i, new int[1]);
    }

    /** Simple type name of the descriptor at {@code i}; {@code end[0]} receives the next index. */
    public static String typeName(String d, int i, int[] end) {
        int dims = 0;
        while (d.charAt(i) == '[') {
            dims++;
            i++;
        }
        String base;
        char c = d.charAt(i);
        if (c == 'L') {
            int semi = d.indexOf(';', i);
            base = simpleTypeName(d.substring(i + 1, semi));
            i = semi + 1;
        } else {
            base = switch (c) {
                case 'Z' -> "boolean";
                case 'B' -> "byte";
                case 'C' -> "char";
                case 'S' -> "short";
                case 'I' -> "int";
                case 'J' -> "long";
                case 'F' -> "float";
                case 'D' -> "double";
                case 'V' -> "void";
                default -> String.valueOf(c);
            };
            i++;
        }
        end[0] = i;
        return base + "[]".repeat(dims);
    }

    /** {@code placeOrder(OrderRequest)} for methods, the name for others. */
    public static String nameWithParams(Sym s) {
        if (s.kind().isMethod()) {
            return s.name() + "(" + String.join(", ", parameterTypes(s.desc())) + ")";
        }
        return s.name();
    }

    /** Type shown after a member: return type for methods, field type for fields. */
    public static String typeSuffix(Sym s) {
        return switch (s.kind()) {
            case METHOD -> returnType(s.desc());
            case FIELD -> returnType(s.desc());
            default -> "";
        };
    }

    /** {@code OrderService.placeOrder(OrderRequest)} or {@code com.acme.OrderService}. */
    public static String qualified(Sym s) {
        if (s.kind().isType()) {
            return javaName(s.owner());
        }
        if (s.kind().isMember()) {
            return simpleTypeName(s.owner()) + "." + nameWithParams(s);
        }
        return s.name();
    }
}

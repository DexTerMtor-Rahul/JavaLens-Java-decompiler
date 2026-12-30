package com.javalens.core.nav;

import com.javalens.index.Sym;
import com.javalens.index.SymbolKind;

/**
 * Where navigation should go: a type, optionally a member in it. {@code sym} is set when the
 * target is in the index; JDK classes resolve without it.
 *
 * @param internalName declaring type
 * @param memberName   JVM member name, or null for the type itself
 * @param memberDesc   member descriptor, or null when unknown
 * @param kind         symbol kind
 * @param sym          index symbol, or null
 */
public record Target(String internalName, String memberName, String memberDesc, SymbolKind kind, Sym sym) {

    public static Target of(Sym s) {
        if (s.kind().isType()) {
            return new Target(s.owner(), null, null, s.kind(), s);
        }
        return new Target(s.owner(), s.jvmName(), s.desc(), s.kind(), s);
    }

    public static Target type(String internalName) {
        return new Target(internalName, null, null, SymbolKind.CLASS, null);
    }

    public boolean isType() {
        return memberName == null;
    }

    public String label() {
        String t = internalName.replace('/', '.').replace('$', '.');
        return memberName == null ? t : t + "." + memberName;
    }
}

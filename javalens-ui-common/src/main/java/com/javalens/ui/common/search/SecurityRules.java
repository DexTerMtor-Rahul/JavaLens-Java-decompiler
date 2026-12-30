package com.javalens.ui.common.search;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Calls worth a look when code is reviewed: what they are called → the instruction to look for. */
public final class SecurityRules {
    /** Most results of one rule. */
    public static final int LIMIT = 500;
    public static final Map<String, String> ALL;

    static {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("Runtime.exec", "java.lang.Runtime.exec");
        m.put("ProcessBuilder", "java.lang.ProcessBuilder.<init>");
        m.put("Reflection: Method.invoke", "java.lang.reflect.Method.invoke");
        m.put("Reflection: Class.forName", "java.lang.Class.forName");
        m.put("Class loading: defineClass", ".defineClass");
        m.put("URLClassLoader", "java.net.URLClassLoader.<init>");
        m.put("Sockets", "java.net.Socket.<init>");
        m.put("Server sockets", "java.net.ServerSocket.<init>");
        m.put("Crypto: Cipher", "javax.crypto.Cipher.getInstance");
        m.put("Native code: System.load", "java.lang.System.load");
        m.put("Deserialisation: readObject", "java.io.ObjectInputStream.readObject");
        m.put("Script engines", "javax.script.ScriptEngine.eval");
        m.put("JNDI lookup", "javax.naming.Context.lookup");
        ALL = Collections.unmodifiableMap(m);
    }

    private SecurityRules() {
    }
}

package com.javalens.index;

/** JVM access flags plus JavaLens-specific bits stored in the symbol {@code flags} column. */
public final class Flags {
    private Flags() {
    }

    public static final int PUBLIC = 0x0001;
    public static final int PRIVATE = 0x0002;
    public static final int PROTECTED = 0x0004;
    public static final int STATIC = 0x0008;
    public static final int FINAL = 0x0010;
    public static final int BRIDGE = 0x0040;
    public static final int VARARGS = 0x0080;
    public static final int INTERFACE = 0x0200;
    public static final int ABSTRACT = 0x0400;
    public static final int SYNTHETIC = 0x1000;
    public static final int ANNOTATION = 0x2000;
    public static final int ENUM = 0x4000;
    public static final int DEPRECATED = 0x20000;

    /** Hidden from search: synthetic, bridge, lambda bodies, anonymous classes. */
    public static final int HIDDEN = 1 << 28;
    /** Type is nested in another type. */
    public static final int NESTED = 1 << 29;

    public static boolean has(int flags, int bit) {
        return (flags & bit) != 0;
    }

    public static String visibility(int flags) {
        if (has(flags, PUBLIC)) {
            return "public";
        }
        if (has(flags, PROTECTED)) {
            return "protected";
        }
        if (has(flags, PRIVATE)) {
            return "private";
        }
        return "package";
    }
}

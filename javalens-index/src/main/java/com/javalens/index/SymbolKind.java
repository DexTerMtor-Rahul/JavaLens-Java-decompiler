package com.javalens.index;

/** Kinds of symbols in the index. The ordinal is persisted; only append new values. */
public enum SymbolKind {
    CLASS('C'),
    INTERFACE('I'),
    ENUM('E'),
    RECORD('R'),
    ANNOTATION('@'),
    METHOD('m'),
    CONSTRUCTOR('m'),
    FIELD('f'),
    /** A string constant used in code. */
    STRING('S'),
    /** A numeric constant used in code. */
    NUMBER('#'),
    /** A non-class file, e.g. {@code web.xml}. */
    RESOURCE('X'),
    /** One line of a text resource, e.g. {@code order.timeout=30s} in a properties file. */
    TEXT('P');

    private static final SymbolKind[] VALUES = values();
    private final char badge;

    SymbolKind(char badge) {
        this.badge = badge;
    }

    public static SymbolKind of(int ordinal) {
        return VALUES[ordinal];
    }

    /** Letter shown in the kind badge. */
    public char badge() {
        return badge;
    }

    public boolean isType() {
        return this == CLASS || this == INTERFACE || this == ENUM || this == RECORD || this == ANNOTATION;
    }

    public boolean isMember() {
        return this == METHOD || this == CONSTRUCTOR || this == FIELD;
    }

    public boolean isMethod() {
        return this == METHOD || this == CONSTRUCTOR;
    }

    public boolean isLiteral() {
        return this == STRING || this == NUMBER;
    }

    public boolean isResource() {
        return this == RESOURCE || this == TEXT;
    }
}

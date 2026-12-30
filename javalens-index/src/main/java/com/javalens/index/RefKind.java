package com.javalens.index;

/** Kinds of code references. The ordinal is persisted; only append new values. */
public enum RefKind {
    /** INVOKE* or a method handle (lambda, method reference). */
    CALL,
    FIELD_READ,
    FIELD_WRITE,
    /** NEW of a type. */
    NEW,
    /** CHECKCAST, INSTANCEOF, ANEWARRAY or a class literal. */
    TYPE_USE,
    /** The source symbol is annotated with the owner type. */
    ANNOTATION,
    /**
     * The owner type appears in a declaration: field type, parameter or return type, throws,
     * catch, local variable type, generic argument or annotation value.
     */
    TYPE_REF,
    /**
     * Named in a configuration file (web.xml, ejb-jar.xml, Spring XML, MANIFEST, services…). Found
     * at query time from indexed text lines; never stored in a segment.
     */
    CONFIG;

    private static final RefKind[] VALUES = values();

    public static RefKind of(int ordinal) {
        return VALUES[ordinal];
    }
}

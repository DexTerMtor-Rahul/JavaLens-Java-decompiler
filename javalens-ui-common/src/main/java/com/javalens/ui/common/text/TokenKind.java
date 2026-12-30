package com.javalens.ui.common.text;

/** What a piece of code is, for colouring. Each kind has one colour in every palette. */
public enum TokenKind {
    KEYWORD,
    STRING,
    NUMBER,
    COMMENT,
    ANNOTATION,
    /** A field read or written through {@code this}. */
    FIELD,
    /** The name of a method where it is declared. */
    METHOD_DECL,
    /** A class or interface name. */
    TYPE,
    /** A line JavaLens added above a member ("3 usages"); not part of the source. */
    HINT
}

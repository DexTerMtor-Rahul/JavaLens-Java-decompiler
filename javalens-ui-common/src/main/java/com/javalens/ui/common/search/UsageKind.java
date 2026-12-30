package com.javalens.ui.common.search;

import com.javalens.index.Usage;

/** In which way something is used, to look at one of them at a time. */
public enum UsageKind {
    CALL("Calls", "call"),
    NEW("New", "new"),
    READ("Reads", "read"),
    WRITE("Writes", "write"),
    DECLARED("Declared as", "declared"),
    CAST("Casts", "cast or class literal"),
    ANNOTATION("Annotations", "annotation"),
    EXTENDS("Subtypes", "extends"),
    CONFIG("Configuration", "configuration");

    private final String title;
    private final String label;

    UsageKind(String title, String label) {
        this.title = title;
        this.label = label;
    }

    /** For a chip. */
    public String title() {
        return title;
    }

    /** For a row. */
    public String label() {
        return label;
    }

    public static UsageKind of(Usage u) {
        if (u.kind() == null) {
            return EXTENDS;
        }
        return switch (u.kind()) {
            case CALL -> CALL;
            case NEW -> NEW;
            case FIELD_READ -> READ;
            case FIELD_WRITE -> WRITE;
            case TYPE_REF -> DECLARED;
            case TYPE_USE -> CAST;
            case ANNOTATION -> ANNOTATION;
            case CONFIG -> CONFIG;
        };
    }
}

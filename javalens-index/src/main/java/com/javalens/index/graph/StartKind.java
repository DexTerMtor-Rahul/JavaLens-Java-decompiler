package com.javalens.index.graph;

/** Why a chain of calls begins at a method, in the order they are shown. */
public enum StartKind {
    /** Called by a web container or framework for a request. */
    WEB("Web"),
    /** {@code public static void main(String[])}. */
    MAIN("Main method"),
    /** Called by a container for a message, a timer, or as a bean. */
    CONTAINER("EJB, messages, timers"),
    /** Nobody calls it, but its class is named in a configuration file. */
    CONFIG("Named in a configuration file"),
    /** Nobody calls it, but it overrides something that Java or a library calls. */
    OUTSIDE("Called by Java or a framework"),
    /** A static initialiser. */
    LOADING("When the class loads"),
    /** Nobody in the open archives calls it. */
    NONE("No caller found"),
    /** Only called by methods that it leads to itself. */
    CIRCLE("Only in a circle");

    private final String label;

    StartKind(String label) {
        this.label = label;
    }

    /** Title over the starting points of this kind. */
    public String label() {
        return label;
    }
}

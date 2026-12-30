package com.javalens.fx.components.code;

/** Which numbers stand beside the lines. Text without original numbers always shows its own. */
public enum LineNumbers {
    BOTH, DECOMPILED, ORIGINAL;

    boolean original() {
        return this != DECOMPILED;
    }

    boolean decompiled() {
        return this != ORIGINAL;
    }
}

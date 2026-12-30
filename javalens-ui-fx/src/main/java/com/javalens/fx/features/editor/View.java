package com.javalens.fx.features.editor;

/** The ways to look at a file. Which ones there are depends on the file. */
enum View {
    SOURCE("Source", "showSource"),
    TEXT("Text", "showSource"),
    IMAGE("Image", "showSource"),
    PREVIEW("Preview", "showPreview"),
    BYTECODE("Bytecode", "showBytecode"),
    HEX("Hex", "showHex");

    final String label;
    /** The command that shows it. */
    final String command;

    View(String label, String command) {
        this.label = label;
        this.command = command;
    }

    /** The view with the name that a session remembers, or null. */
    static View named(String name) {
        for (View v : values()) {
            if (v.name().equals(name)) {
                return v;
            }
        }
        return null;
    }
}

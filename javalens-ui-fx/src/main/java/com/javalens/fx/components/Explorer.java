package com.javalens.fx.components;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Shows a file in the file manager of the system. */
public final class Explorer {
    private Explorer() {
    }

    /** Opens the folder of a file with the file selected. False when that isn't possible. */
    public static boolean show(Path p) {
        if (!Files.exists(p)) {
            return false;
        }
        try {
            // The comma belongs to explorer's own syntax, so the path is a part of the same argument.
            new ProcessBuilder("explorer.exe", "/select," + p.toAbsolutePath()).start();
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}

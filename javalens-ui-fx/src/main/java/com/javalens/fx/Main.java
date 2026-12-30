package com.javalens.fx;

import com.javalens.core.JavaLensHome;
import com.javalens.ui.common.platform.SingleInstance;
import javafx.application.Application;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Starts the JavaFX desktop UI. A second start hands its files to the window that is open already.
 * This class doesn't extend Application, because Java then asks for JavaFX as a module.
 */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) {
        // Its own file: the Swing UI has "instance.port" and both can run at the same time.
        SingleInstance instance = new SingleInstance(JavaLensHome.defaultHome().root().resolve("instance-fx.port"));
        boolean alone = !Boolean.getBoolean("javalens.newInstance");
        if (alone && instance.send(files(List.of(args)))) {
            return;
        }
        // Only the packaged app has JavaFX's libraries beside it. Else they are unpacked, into the folder of JavaLens.
        if (System.getProperty("javafx.cachedir") == null) {
            System.setProperty("javafx.cachedir", JavaLensHome.defaultHome().root().resolve("javafx").toString());
        }
        JavaLensFx.instance = alone ? instance : null;
        Application.launch(JavaLensFx.class, args);
    }

    static List<Path> files(List<String> args) {
        List<Path> files = new ArrayList<>();
        for (String a : args) {
            try {
                files.add(Path.of(a));
            } catch (InvalidPathException e) {
                System.err.println("Not a file name: " + a);
            }
        }
        return files;
    }
}

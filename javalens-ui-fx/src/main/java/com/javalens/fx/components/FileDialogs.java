package com.javalens.fx.components;

import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import java.io.File;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/** The file dialogs of Windows itself, which people already know. They block until they are closed. */
public final class FileDialogs {
    /**
     * A choice in the list of file types.
     *
     * @param patterns for example {@code *.jar}
     */
    public record Type(String label, List<String> patterns) {
    }

    private static final Deque<File> ANSWERS = new ArrayDeque<>();

    private FileDialogs() {
    }

    /** The next dialog is not shown and answers this, for tests and pictures. */
    public static void answerNext(File f) {
        ANSWERS.add(f);
    }

    /** Asks for one or more files; an empty list when nothing was chosen. {@code start} may be null. */
    public static List<File> open(Window owner, String title, File start, List<Type> types) {
        FileChooser c = new FileChooser();
        c.setTitle(title);
        c.setInitialDirectory(start);
        for (Type t : types) {
            c.getExtensionFilters().add(new FileChooser.ExtensionFilter(t.label(), t.patterns()));
        }
        c.getExtensionFilters().add(new FileChooser.ExtensionFilter("All files", "*.*"));
        List<File> chosen = ANSWERS.isEmpty() ? c.showOpenMultipleDialog(owner) : List.of(ANSWERS.remove());
        return chosen == null ? List.of() : chosen;
    }

    /** Asks for a folder; null when none was chosen. */
    public static File folder(Window owner, String title, File start) {
        DirectoryChooser c = new DirectoryChooser();
        c.setTitle(title);
        c.setInitialDirectory(start);
        return ANSWERS.isEmpty() ? c.showDialog(owner) : ANSWERS.remove();
    }

    /**
     * Asks where to write a file; null when nothing was chosen. The name always ends as {@code type}
     * says, and Windows has asked before a file that exists is chosen.
     *
     * @param type its first pattern gives the ending
     */
    public static File save(Window owner, String title, File start, String name, Type type) {
        FileChooser c = new FileChooser();
        c.setTitle(title);
        c.setInitialDirectory(start);
        c.setInitialFileName(name);
        c.getExtensionFilters().add(new FileChooser.ExtensionFilter(type.label(), type.patterns()));
        File f = ANSWERS.isEmpty() ? c.showSaveDialog(owner) : ANSWERS.remove();
        String ending = type.patterns().get(0).substring(1);
        if (f == null || f.getName().toLowerCase(Locale.ROOT).endsWith(ending)) {
            return f;
        }
        File full = new File(f.getPath() + ending);
        return full.exists() ? save(owner, title, full.getParentFile(), full.getName(), type) : full;
    }
}

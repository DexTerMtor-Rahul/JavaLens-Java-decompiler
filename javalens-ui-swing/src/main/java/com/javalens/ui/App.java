package com.javalens.ui;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.Entry;
import com.javalens.core.JavaLens;
import com.javalens.core.SourceDocument;
import com.javalens.core.nav.Target;
import com.javalens.index.Sym;

import javax.swing.JFrame;
import java.util.List;

/** What views may ask of the main window. Implemented by {@link MainFrame}. */
public interface App {

    JavaLens lens();

    JFrame frame();

    /** Engine id used for new tabs. */
    String engine();

    /** Opens an entry (class, resource or nested archive) in an editor tab. */
    void openEntry(Entry entry);

    /** Opens an entry and moves the caret to a line of the shown text. */
    void openEntryAtLine(Entry entry, int line);

    /** Opens a class and moves the caret to an original (class-file) line via the line map. */
    void openClassAtOriginalLine(String internalName, Archive context, int originalLine);

    /** Opens a class at an original line and highlights every match of {@code highlight} in its source. */
    default void openClassHighlighted(String internalName, Archive context, int originalLine, java.util.regex.Pattern highlight) {
        openClassAtOriginalLine(internalName, context, originalLine);
    }

    /** Highlights every match of {@code p} in the active class editor (once it has loaded). */
    default void highlightInCurrentEditor(java.util.regex.Pattern p) {
    }

    /** Shows the Find window's Search mode (JD-GUI style declarations and references) for {@code text}. */
    default void searchPool(String text) {
    }

    /** Opens the declaration of a symbol. */
    void openSym(Sym sym);

    /** Opens a navigation target; asks the user when there are several. */
    void openTargets(List<Target> targets, java.awt.Component anchor);

    void findUsages(Sym sym);

    /** Find in Files: searches decompiled sources and text resources; {@code scope} null means every archive. */
    default void findInFiles(String text, Archive scope) {
    }

    void showTypeHierarchy(String internalName);

    void showCallHierarchy(Sym method);

    /** Opens Search Everywhere on a tab (All, Classes, Members, …) with optional text. */
    void searchEverywhere(String tab, String text);

    /** Opens the engine compare screen for a class. */
    void compare(SourceDocument doc, int sourceLine);

    void log(String text);

    /** Tells the user something briefly (a toast above the status bar) and logs it. */
    default void notify(String text) {
        log(text);
    }

    /** Runs a main-window action by id (as its menu item or shortcut would). */
    default void runAction(String id) {
    }

    /** Asks before something leaves the computer; true when the user agrees. */
    default boolean confirm(String title, String message) {
        return javax.swing.JOptionPane.showConfirmDialog(frame(), message, title, javax.swing.JOptionPane.OK_CANCEL_OPTION)
                == javax.swing.JOptionPane.OK_OPTION;
    }

    /** Records the current location in back/forward history. */
    void markNavigation();

    /** The next file opened goes to the other editor group (Ctrl+Enter in Search Everywhere). */
    default void openNextInSplit() {
    }

    /** Shows the editor's right-click menu at {@code (x, y)} in {@code invoker}; {@code hint} is the clicked hint or null. */
    default void showEditorMenu(java.awt.Component invoker, int x, int y, com.javalens.ui.editor.SourceView.Hint hint) {
    }
}

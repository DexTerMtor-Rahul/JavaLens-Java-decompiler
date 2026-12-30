package com.javalens.fx.workbench;

import com.javalens.core.SourceDocument;
import com.javalens.index.Sym;
import com.javalens.ui.common.editor.Members;

/** An editor over Java code, for features that follow it, such as Structure. */
public interface ClassEditor extends Editor {
    /** The code, or null while it is being read. */
    SourceDocument document();

    /** What it declares; {@link Members#NONE} until that is known. */
    Members members();

    /** The class could not be read, so its code and members will not come. */
    boolean isUnreadable();

    /** Line of the caret in the Java code, from 1. */
    int line();

    /** The class, method or field the caret is on, or null. */
    Sym symbol();
}

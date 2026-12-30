package com.javalens.ui.common.project;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.Entry;

import java.util.List;

/** One row of the project tree. Two nodes for the same thing are equal, so a tree can be rebuilt around them. */
public sealed interface ProjectNode {

    /** An opened file or folder. */
    record ArchiveNode(Archive archive) implements ProjectNode {
    }

    /** The Java runtime JavaLens itself runs on. */
    record JdkNode() implements ProjectNode {
    }

    /** A class root or library folder of the Packages layout. */
    record GroupNode(Archive archive, Entry dir, String label, String extra, boolean classRoot) implements ProjectNode {
    }

    /**
     * A folder, or several where each holds only the next.
     *
     * @param dir       the innermost of them
     * @param isPackage it leads to classes, so it is named like a package
     */
    record FolderNode(Archive archive, Entry dir, String label, String extra, boolean isPackage) implements ProjectNode {
    }

    /** A package of the Packages layout. It can be spread over several folders. */
    record PackageNode(Archive archive, String name, List<Entry> dirs) implements ProjectNode {
    }

    /**
     * A file. One that is an archive has children of its own.
     *
     * @param label shown instead of its name, or null
     */
    record FileNode(Entry entry, String label) implements ProjectNode {
    }

    /** Something to say about the place, for example that an archive can't be opened. */
    record NoteNode(String text) implements ProjectNode {
    }
}

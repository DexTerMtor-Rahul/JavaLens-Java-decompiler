package com.javalens.api.vfs;

import java.util.Collection;

/** What an {@link com.javalens.api.spi.ArchiveHandler} may inspect to classify an archive. */
public interface ArchiveProbe {

    /** File name of the archive, e.g. {@code app.war}; may have any extension. */
    String fileName();

    /** All entry paths (directories end with '/'). */
    Collection<String> entryNames();

    boolean hasEntry(String path);

    boolean hasPrefix(String prefix);

    /** The first bytes of the archive data. */
    byte[] header();
}

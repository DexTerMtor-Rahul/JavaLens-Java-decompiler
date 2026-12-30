package com.javalens.api.spi;

import com.javalens.api.vfs.ArchiveLayout;
import com.javalens.api.vfs.ArchiveProbe;

import java.util.Optional;

/**
 * Classifies a ZIP-based archive by its content (markers such as {@code WEB-INF/}) and declares
 * where its classes live. Discovered with {@link java.util.ServiceLoader}; the handler with the
 * highest {@link #priority()} that matches wins.
 */
public interface ArchiveHandler {

    String id();

    /** Higher runs first. Specific formats (EAR, WAR, Boot) should beat generic ones (ZIP). */
    int priority();

    Optional<ArchiveLayout> detect(ArchiveProbe probe);
}

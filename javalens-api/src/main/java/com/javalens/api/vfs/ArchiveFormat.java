package com.javalens.api.vfs;

/** Container formats JavaLens understands. */
public enum ArchiveFormat {
    CLASS("Class"),
    JAR("JAR"),
    SPRING_BOOT("Boot JAR"),
    WAR("WAR"),
    EAR("EAR"),
    RAR("RAR"),
    AAR("AAR"),
    JMOD("JMOD"),
    KAR("KAR"),
    ZIP("ZIP"),
    DIRECTORY("Folder"),
    JRT("JDK runtime"),
    /** A single non-archive file (a .java source, a log, an XML file…) opened on its own. */
    FILE("File");

    private final String label;

    ArchiveFormat(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}

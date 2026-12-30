package com.javalens.ui.common.platform;

/** Something a command can depend on, with the sentence people see when it isn't so. */
public enum ContextKey {
    ARCHIVE_OPEN("Open an archive first"),
    RECENT_ARCHIVE("Nothing was opened before"),
    TAB_OPEN("No tab is open"),
    FILE_OPEN("Open a file first"),
    CLASS_OPEN("Open a class first"),
    TWO_TABS("There is no other open file"),
    CAN_GO_BACK("There is nowhere to go back to"),
    CAN_GO_FORWARD("There is nowhere to go forward to"),
    CLOSED_TAB("No tab was closed yet"),
    VIEW_FOCUSED("No panel is active"),
    INDEXING("Nothing is being indexed"),
    INDEX_INCOMPLETE("Everything is indexed");

    private final String reason;

    ContextKey(String reason) {
        this.reason = reason;
    }

    public String reason() {
        return reason;
    }
}

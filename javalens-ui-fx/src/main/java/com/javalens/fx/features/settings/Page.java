package com.javalens.fx.features.settings;

/** The pages of the settings, in the order they are listed. The tab can also be opened at one of them. */
enum Page {
    APPEARANCE("Appearance", "sun"), EDITOR("Editor", "code"), ENGINES("Decompiler", "engine"), SEARCH("Search and Index", "search"),
    FILES("Files", "file"), SOURCES("Original Sources", "external"), STORAGE("Storage", "memory"), KEYMAP("Keymap", "keyboard"),
    PLUGINS("Plugins", "package");

    final String title;
    final String icon;

    Page(String title, String icon) {
        this.title = title;
        this.icon = icon;
    }

    /** The page with this name, or null. */
    static Page of(String name) {
        for (Page p : values()) {
            if (p.name().equals(name)) {
                return p;
            }
        }
        return null;
    }
}

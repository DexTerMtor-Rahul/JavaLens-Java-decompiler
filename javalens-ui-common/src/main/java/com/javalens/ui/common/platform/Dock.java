package com.javalens.ui.common.platform;

/** A side of the window that holds views. */
public enum Dock {
    LEFT("Left", 320, 180), RIGHT("Right", 340, 180),
    /** Shows one view at a time, with a tab for each. The sides show all that are open, one above the other. */
    BOTTOM("Bottom", 320, 120);

    private final String label;
    private final int normal;
    private final int least;

    Dock(String label, int normal, int least) {
        this.label = label;
        this.normal = normal;
        this.least = least;
    }

    public String label() {
        return label;
    }

    /** Size at the start and after a double-click on its edge, in pixels. */
    public int normal() {
        return normal;
    }

    public int least() {
        return least;
    }

    public boolean isTabbed() {
        return this == BOTTOM;
    }
}

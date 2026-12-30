package com.javalens.fx.components;

import javafx.scene.control.Label;

/** Text in the sizes and weights the design allows. */
public final class Texts {
    private Texts() {
    }

    private static Label label(String text, String style) {
        Label l = new Label(text);
        if (style != null) {
            l.getStyleClass().add(style);
        }
        return l;
    }

    /** 20 px: the one title of a page. */
    public static Label page(String text) {
        return label(text, "jl-page");
    }

    /** 16 px: a dialog's title. */
    public static Label dialog(String text) {
        return label(text, "jl-dialog-title");
    }

    /** 14 px: panel headers and cards. */
    public static Label title(String text) {
        return label(text, "jl-title");
    }

    public static Label body(String text) {
        return label(text, null);
    }

    public static Label strong(String text) {
        return label(text, "jl-strong");
    }

    public static Label muted(String text) {
        return label(text, "jl-muted");
    }

    /** 12 px, muted: help under a control, counts, times. */
    public static Label caption(String text) {
        return label(text, "jl-caption");
    }

    /** What went wrong, under the control it is about. */
    public static Label fault(String text) {
        return label(text, "jl-fault");
    }

    /** Heading over a group of rows, controls or menu items. */
    public static Label section(String text) {
        return label(text, "jl-section");
    }

    public static Label code(String text) {
        return label(text, "jl-code");
    }

    /** The same text, over several lines when there is no room for one. */
    public static Label wrapped(Label l) {
        l.setWrapText(true);
        l.setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
        return l;
    }

    /** A number for people: 12,345. */
    public static String count(long n) {
        return String.format(java.util.Locale.ENGLISH, "%,d", n);
    }

    /** "1 match", "62 matches". */
    public static String count(long n, String one, String many) {
        return count(n) + " " + (n == 1 ? one : many);
    }
}

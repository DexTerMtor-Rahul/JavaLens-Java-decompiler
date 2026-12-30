package com.javalens.fx.components;

import com.javalens.ui.common.icons.Glyph;
import javafx.scene.Node;

/** What a chip, bar or toast says about the state of things. It has a colour and an icon, never a colour alone. */
public enum Tone {
    INFO("info", Glyph.Tone.ACTIVE),
    SUCCESS("check", Glyph.Tone.SUCCESS),
    WARNING("warning", Glyph.Tone.WARNING),
    DANGER("error", Glyph.Tone.DANGER);

    private final String icon;
    private final Glyph.Tone glyph;

    Tone(String icon, Glyph.Tone glyph) {
        this.icon = icon;
        this.glyph = glyph;
    }

    String style() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    /** Its icon, for a row. */
    public Glyph glyph() {
        return Glyph.icon(icon, glyph);
    }

    Icon icon() {
        return new Icon(icon, glyph);
    }

    Icon icon(int size) {
        return new Icon(icon, size, glyph);
    }

    <N extends Node> N on(N node) {
        node.getStyleClass().add(style());
        return node;
    }
}

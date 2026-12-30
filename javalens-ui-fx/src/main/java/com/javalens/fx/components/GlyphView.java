package com.javalens.fx.components;

import com.javalens.ui.common.icons.Glyph;
import com.javalens.ui.common.theme.DesignTokens;
import javafx.scene.layout.StackPane;
import javafx.scene.text.Text;

import java.util.Locale;

/** Draws a {@link Glyph}: a line icon or a letter badge, 16 px. Reused by list rows, so it can change. */
public final class GlyphView extends StackPane {
    private Icon icon;
    private StackPane badge;
    private final Text letter = new Text();
    private String kind = "";
    private Glyph shown;

    public GlyphView() {
        setMinSize(DesignTokens.ICON, DesignTokens.ICON);
        setPrefSize(DesignTokens.ICON, DesignTokens.ICON);
        setMaxSize(DesignTokens.ICON, DesignTokens.ICON);
        setMouseTransparent(true);
    }

    public GlyphView(Glyph g) {
        this();
        show(g);
    }

    public void show(Glyph g) {
        if (g == null || g.equals(shown)) {
            return;
        }
        shown = g;
        switch (g) {
            case Glyph.Line l -> {
                if (icon == null) {
                    icon = new Icon(l.name(), l.tone());
                } else {
                    icon.show(l.name(), l.tone());
                }
                getChildren().setAll(icon);
            }
            case Glyph.Badge b -> {
                if (badge == null) {
                    letter.getStyleClass().add("text");
                    badge = new StackPane(letter);
                    badge.getStyleClass().add("jl-badge");
                }
                letter.setText(b.letter());
                badge.getStyleClass().remove(kind);
                // BADGE_CLASS -> kind-class
                kind = b.color().name().toLowerCase(Locale.ROOT).replace("badge_", "kind-");
                badge.getStyleClass().add(kind);
                getChildren().setAll(badge);
            }
        }
    }
}

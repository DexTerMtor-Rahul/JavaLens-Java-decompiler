package com.javalens.fx.components;

import com.javalens.ui.common.icons.Glyph;
import com.javalens.ui.common.theme.DesignTokens;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;

/**
 * Looks like a search field, but opens the search. It says in its middle what is searched; the key
 * that does the same is at its end while there is room.
 */
public final class SearchBox extends Button {
    private final Label text = Texts.muted("Search");
    private final HBox middle = new HBox(new Icon("search", Glyph.Tone.MUTED), text);
    private final HBox keys;

    public SearchBox(String shortcut, String tip, Runnable action) {
        getStyleClass().add("jl-search-box");
        middle.getStyleClass().add("jl-search-box-text");
        keys = shortcut == null ? new HBox() : Chips.keys(shortcut);
        keys.setMaxWidth(USE_PREF_SIZE);
        StackPane body = new StackPane(middle, keys);
        StackPane.setAlignment(keys, Pos.CENTER_RIGHT);
        setGraphic(body);
        setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        setAccessibleText("Search");
        setOnAction(e -> action.run());
        Tips.set(this, tip, shortcut);
        body.prefWidthProperty().bind(widthProperty().subtract(2 * DesignTokens.SPACE_2));
    }

    /** What is searched, for example the open archive; null when nothing is open. */
    public void setPlace(String name) {
        text.setText(name == null ? "Search" : "Search " + name);
        requestLayout();
    }

    @Override
    protected void layoutChildren() {
        // The text is in the middle, so what the keys take at one end is missing at the other as well.
        keys.setVisible(getWidth() >= middle.prefWidth(-1) + 2 * (keys.prefWidth(-1) + DesignTokens.SPACE_3));
        super.layoutChildren();
    }
}

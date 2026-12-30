package com.javalens.fx.features.editor;

import com.javalens.fx.components.PictureView;
import com.javalens.fx.components.SearchField;
import com.javalens.fx.components.Texts;
import com.javalens.ui.common.editor.Place;
import com.javalens.ui.common.text.TextFinder;
import javafx.scene.image.Image;

import java.util.function.BooleanSupplier;

/** A picture. */
final class ImagePane extends Pane {
    private final PictureView picture;
    private final String size;

    ImagePane(FileEditor editor, Image image, int bytes) {
        this(editor, new PictureView(editor.entry.name(), image), (int) image.getWidth() + " × " + (int) image.getHeight() + " px · " + Texts.count(bytes, "byte", "bytes"));
    }

    private ImagePane(FileEditor editor, PictureView picture, String size) {
        super(editor, View.IMAGE, picture);
        this.picture = picture;
        this.size = size;
        picture.setOnZoom(() -> kit.editors().caretMoved(editor));
        ready();
    }

    @Override
    void look() {
        picture.repaint();
    }

    @Override
    void zoom(int step) {
        picture.zoom(step);
    }

    @Override
    String position() {
        return size + " · " + picture.percent() + "%";
    }

    @Override
    Place.Left here() {
        return new Place.Left(view.name(), 1, 1, 1, 0);
    }

    @Override
    void arrive(Place p) {
    }

    @Override
    void askWhere() {
    }

    @Override
    String cannotAskWhere() {
        return "A picture has no lines";
    }

    @Override
    String cannotFind() {
        return "A picture has no text";
    }

    @Override
    SearchField.Match[] ways() {
        return new SearchField.Match[0];
    }

    @Override
    String findPrompt() {
        return "";
    }

    @Override
    String selectedForFind() {
        return "";
    }

    @Override
    int findFrom() {
        return 0;
    }

    @Override
    TextFinder.Matches search(TextFinder.Query q, BooleanSupplier stop) {
        return NO_MATCHES;
    }

    @Override
    void mark(TextFinder.Matches m, int current) {
    }

    @Override
    void reveal(int from, int to) {
    }
}

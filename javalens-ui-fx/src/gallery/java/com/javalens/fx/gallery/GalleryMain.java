package com.javalens.fx.gallery;

import javafx.application.Application;

/** Starts {@link Gallery}. Kept apart because JavaFX refuses a main class that is an Application on the class path. */
public final class GalleryMain {
    private GalleryMain() {
    }

    public static void main(String[] args) {
        Application.launch(Gallery.class, args);
    }
}

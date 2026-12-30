package com.javalens.fx.components;

import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.layout.HBox;

/** One running task: what it is, how far it is, and a way to stop it. */
public final class ProgressRow extends HBox {
    private final Label detail = Texts.caption("");
    private final ProgressBar bar = new ProgressBar(ProgressBar.INDETERMINATE_PROGRESS);

    public ProgressRow(String name, Runnable stop) {
        getStyleClass().add("jl-progress");
        bar.setPrefWidth(120);
        bar.setMinWidth(48);
        bar.setAccessibleText(name);
        detail.setMinWidth(USE_PREF_SIZE);
        getChildren().addAll(new Label(name), bar, detail);
        if (stop != null) {
            getChildren().add(Buttons.icon("close", "Stop: " + name, stop));
        }
    }

    /**
     * @param fraction 0 to 1, or negative when it is not known
     * @param more     for example "1,204 of 3,010 classes"
     */
    public void set(double fraction, String more) {
        bar.setProgress(fraction < 0 ? ProgressBar.INDETERMINATE_PROGRESS : fraction);
        detail.setText(more == null ? "" : more);
    }
}

package com.javalens.fx.workbench;

import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.Popups;
import com.javalens.fx.components.ProgressRow;
import com.javalens.fx.components.StatusBar;
import com.javalens.ui.common.platform.Tasks;
import com.javalens.ui.common.theme.DesignTokens;
import javafx.animation.PauseTransition;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import javafx.util.Duration;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The bottom line: the last message, what runs in the background with a way to stop it, and the
 * facts that features add. Work that ends within a moment is not shown at all.
 */
final class StatusLine {
    private final StatusBar bar = new StatusBar();
    private final Label message = StatusBar.message("");
    private final HBox running = new HBox();
    private final Button others;
    private final Tasks tasks;
    private final PauseTransition forget = new PauseTransition(Duration.millis(DesignTokens.STATUS_MS));
    private final Map<Tasks.Task, ProgressRow> rows = new HashMap<>();
    private final Set<Tasks.Task> waiting = new HashSet<>();
    private final VBox all = new VBox();
    private Popup popup;

    StatusLine(Tasks tasks) {
        this.tasks = tasks;
        message.setMinWidth(0);
        message.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(message, Priority.ALWAYS);
        running.setMinWidth(Region.USE_PREF_SIZE);
        others = Buttons.quiet("", null, this::showAll);
        all.getStyleClass().add("jl-task-list");
        bar.addLeft(message);
        bar.addLeft(running);
        forget.setOnFinished(e -> message.setText(""));
        tasks.onChange(this::refresh);
    }

    StatusBar node() {
        return bar;
    }

    void add(StatusBar.Segment s) {
        bar.addRight(s);
    }

    void message(String text) {
        message.setText(text);
        forget.playFromStart();
    }

    private void refresh() {
        List<Tasks.Task> now = tasks.running();
        rows.keySet().retainAll(now);
        for (Tasks.Task t : now) {
            if (!rows.containsKey(t) && waiting.add(t)) {
                PauseTransition p = new PauseTransition(Duration.millis(DesignTokens.LOADING_DELAY_MS));
                p.setOnFinished(e -> {
                    waiting.remove(t);
                    if (tasks.running().contains(t)) {
                        rows.put(t, new ProgressRow(t.name(), t.canStop() ? t::stop : null));
                        refresh();
                    }
                });
                p.play();
            }
        }
        rows.forEach((t, row) -> row.set(t.fraction(), t.isStopped() ? "stopping…" : t.detail()));
        List<Tasks.Task> visible = now.stream().filter(rows::containsKey).toList();
        boolean list = popup != null && popup.isShowing() && visible.size() > 1;
        if (!list && popup != null) {
            popup.hide();
        }
        if (visible.isEmpty()) {
            running.getChildren().clear();
        } else if (list) {
            running.getChildren().setAll(others);
            all.getChildren().setAll(visible.stream().map(rows::get).toList());
        } else {
            running.getChildren().setAll(rows.get(visible.get(0)));
            if (visible.size() > 1) {
                running.getChildren().add(others);
            }
        }
        others.setText(list ? visible.size() + " tasks" : "+" + (visible.size() - 1));
        others.setAccessibleText(visible.size() + " tasks are running. Show all.");
    }

    private void showAll() {
        if (popup != null && popup.isShowing()) {
            popup.hide();
            return;
        }
        popup = Popups.above(all, others);
        popup.setOnHidden(e -> {
            all.getChildren().clear();
            refresh();
        });
        refresh();
    }
}

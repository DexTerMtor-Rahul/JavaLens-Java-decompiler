package com.javalens.fx.features.help;

import com.javalens.core.MemoryReport;
import com.javalens.core.TaskScheduler;
import com.javalens.fx.components.Buttons;
import com.javalens.fx.components.Dialog;
import com.javalens.fx.components.Fields;
import com.javalens.fx.components.Logo;
import com.javalens.fx.components.Rows;
import com.javalens.fx.components.StatusBar;
import com.javalens.fx.components.Texts;
import com.javalens.fx.workbench.Contribution;
import com.javalens.fx.workbench.Workbench;
import com.javalens.ui.common.platform.Command;
import com.javalens.ui.common.platform.Command.Menu;
import com.javalens.ui.common.platform.Messages;
import com.javalens.ui.common.platform.Services;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

/** About, the memory report and the memory in the status bar. */
public final class HelpContribution implements Contribution {
    private static final String VERSION = "0.1.0";
    private static final int MEMORY_SECONDS = 3;

    private Workbench workbench;
    private Services services;

    @Override
    public void contribute(Workbench w) {
        workbench = w;
        services = w.services();
        services.commands().add(
                Command.of("memoryReport", "Memory Report…", this::memoryReport).icon("memory").in(Menu.TOOLS, 40, 1),
                Command.of("about", "About JavaLens", this::about).icon("info").in(Menu.HELP, 90, 1));

        StatusBar.Segment memory = StatusBar.Segment.action(memory(), "Memory in use. Click for a report", () -> services.commands().run("memoryReport"));
        w.addStatus(memory);
        Timeline tick = new Timeline();
        tick.getKeyFrames().add(new KeyFrame(Duration.seconds(MEMORY_SECONDS), e -> {
            if (w.root().getScene() != null && w.root().getScene().getWindow().isShowing()) {
                memory.setText(memory());
            } else {
                tick.stop(); // the window is closed
            }
        }));
        tick.setCycleCount(Animation.INDEFINITE);
        tick.play();
    }

    private static String memory() {
        Runtime r = Runtime.getRuntime();
        return (r.totalMemory() - r.freeMemory()) / 1_000_000 + " MB";
    }

    private void memoryReport() {
        services.tasks().run("Measuring memory", TaskScheduler.Priority.NAVIGATE, t -> MemoryReport.build(services.lens(), true))
                .whenComplete((text, error) -> services.ui().execute(() -> {
                    if (error != null) {
                        services.messages().error("The memory report failed: " + Messages.reason(error), error);
                    } else {
                        workbench.ask(new Dialog("Memory report", Fields.report("Memory report", text)).wide().cancel("Close")
                                .primary("Copy", () -> Rows.copy(text)));
                    }
                }));
    }

    private void about() {
        String engines = String.join(", ", services.lens().engines().all().stream().map(e -> e.displayName() + " " + e.version()).toList());
        VBox facts = new VBox(Texts.body("Java decompiler and code browser"), Texts.strong("Developed by Rahul Raj"),
                Texts.wrapped(Texts.muted("Engines: " + engines)),
                Texts.muted("Java " + System.getProperty("java.version") + "  ·  JavaFX " + System.getProperty("javafx.version")));
        facts.getStyleClass().add("jl-about");
        HBox body = new HBox(new Logo(), facts);
        body.getStyleClass().add("jl-welcome-head");
        workbench.ask(new Dialog("JavaLens " + VERSION, body).primary("Close", () -> { }));
    }
}

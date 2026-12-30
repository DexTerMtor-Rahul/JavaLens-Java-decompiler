package com.javalens.fx.features.editor;

import com.javalens.core.JavaLens;
import com.javalens.core.TaskScheduler.Priority;
import com.javalens.fx.components.Dialog;
import com.javalens.fx.components.Rows;
import com.javalens.fx.components.Texts;
import com.javalens.fx.workbench.CommandMenus;
import com.javalens.fx.workbench.EditorArea;
import com.javalens.fx.workbench.Workbench;
import com.javalens.ui.common.editor.ClassFacts;
import com.javalens.ui.common.platform.Messages;
import com.javalens.ui.common.platform.Services;
import com.javalens.ui.common.theme.DesignTokens;
import javafx.scene.layout.VBox;

import java.util.concurrent.Callable;
import java.util.function.Consumer;

/** What all editors work with. */
final class Kit {
    final Workbench workbench;
    final Services services;
    final JavaLens lens;
    final EditorLook look;
    /** The user closed the bar with the facts about a class; it stays away until the next start. */
    boolean factsHidden;

    Kit(Workbench w) {
        workbench = w;
        services = w.services();
        lens = services.lens();
        look = new EditorLook(services);
    }

    EditorArea editors() {
        return workbench.editors();
    }

    CommandMenus menus() {
        return workbench.menus();
    }

    /** A hint about the last click or key. */
    void hint(String text) {
        services.messages().hint(text);
    }

    void copy(String text) {
        Rows.copy(text);
        hint("Copied: " + text);
    }

    /** Before anything is sent for the first time, the user says yes to it. The answer is remembered; no is not. */
    void askForDownload(Runnable yes) {
        String host = ClassFacts.host(lens.settings());
        VBox body = new VBox(DesignTokens.SPACE_3,
                Texts.wrapped(Texts.body("JavaLens can look for the sources of this library at " + host + ".")),
                Texts.wrapped(Texts.body("Only the Maven coordinates of the library are sent or, when it has none, the SHA-1 checksum of its jar. "
                        + "In-house packages are never looked up.")),
                Texts.wrapped(Texts.muted("You can change this in Settings › Sources.")));
        workbench.ask(new Dialog("Download original sources?", body).cancel("Cancel").primary("Download", () -> {
            services.preferences().change(s -> s.mavenSources = true);
            yes.run();
        }));
    }

    /** Works in the background and goes on with the result on the UI thread. A failure is reported. */
    <T> void later(Priority p, Callable<T> work, Consumer<T> then) {
        later(p, work, then, e -> services.messages().error("Something went wrong: " + Messages.reason(e), e));
    }

    <T> void later(Priority p, Callable<T> work, Consumer<T> then, Consumer<Throwable> failed) {
        services.later(p, work, then, failed);
    }
}

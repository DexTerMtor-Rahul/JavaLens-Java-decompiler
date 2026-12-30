package com.javalens.fx;

import com.javalens.fx.components.code.CodeView;
import com.javalens.testkit.SampleArchives;
import com.javalens.ui.common.platform.Session;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class ZenModeTest {
    @TempDir
    Path tmp;

    @Test
    void onlyTheCodeIsLeftUntilEsc() throws Exception {
        Path ear = SampleArchives.writeOrderServiceEar(tmp.resolve("order-service.ear"));
        Fx.run(() -> {
            try (App app = new App(tmp.resolve("home")).open(ear)) {
                CodeView v = app.code("OrderService.class");
                app.run("tw.bookmarks");
                app.run("closeTab");
                app.run("reopenClosedTab");
                Fx.await("the class is back", () -> app.code() != null);
                var open = app.services.layout().state().open;
                app.run("zenMode");
                assertThat(app.stage.isFullScreen()).isTrue();
                assertThat(app.services.layout().state().open).isEmpty();
                assertThat(App.has("Back")).as("the menu row").isFalse();
                App.awaitText("Zen mode. Esc or Ctrl+Alt+Z brings everything back.");
                assertThat(app.services.commands().get("zenMode").isOn()).isTrue();

                app.run("copyQualifiedName");
                app.run("splitRight");
                Fx.await("the other half", () -> app.code() != v);
                app.run("find");
                Fx.press(App.focus(), KeyCode.ESCAPE);
                assertThat(app.stage.isFullScreen()).as("Esc closed the find bar").isTrue();
                Fx.press(App.focus(), KeyCode.ESCAPE);
                app.layout();
                assertThat(app.stage.isFullScreen()).isFalse();
                assertThat(app.services.layout().state().open).isEqualTo(open);
                assertThat(App.has("Back")).isTrue();
            }
        });
    }

    @Test
    void theNextStartHasThePanelsAgain() throws Exception {
        Path ear = SampleArchives.writeOrderServiceEar(tmp.resolve("order-service.ear"));
        Fx.run(() -> {
            try (App app = new App(tmp.resolve("home")).open(ear)) {
                var open = app.services.layout().state().open;
                double width = app.stage.getWidth();
                app.run("zenMode");
                app.run("exit");
                var saved = new Session(tmp.resolve("home").resolve("session.json")).last();
                assertThat(saved.layout.open).isEqualTo(open).isNotEmpty();
                assertThat(saved.window.width).isEqualTo(width);
            }
        });
    }
}

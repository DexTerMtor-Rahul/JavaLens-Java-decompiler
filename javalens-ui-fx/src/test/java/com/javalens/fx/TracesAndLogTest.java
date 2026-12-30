package com.javalens.fx;

import com.javalens.fx.components.code.CodeView;
import com.javalens.testkit.SampleArchives;
import com.javalens.ui.common.platform.Messages.Level;
import javafx.scene.Node;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TracesAndLogTest {
    private static final String TRACE = """
            java.lang.IllegalArgumentException: Order has no items
            \tat java.base/java.util.Objects.a(Objects.java:1)
            \tat java.base/java.util.Objects.b(Objects.java:1)
            \tat java.base/java.util.Objects.c(Objects.java:1)
            \tat java.base/java.util.Objects.d(Objects.java:1)
            \tat com.acme.order.service.OrderService.validate(OrderService.java:30)
            \tat com.acme.order.service.OrderService.placeOrder(OrderService.java:22)
            \tat weblogic.Work.run(Work.java:7)
            Caused by: java.io.IOException: disk
            \tat com.acme.order.api.OrderController.create(OrderController.java:20)
            \t... 3 more
            """;
    @TempDir
    static Path tmp;
    static Path ear;
    Path home;

    @BeforeAll
    static void archives() throws IOException {
        ear = SampleArchives.writeOrderServiceEar(tmp.resolve("order-service.ear"));
    }

    @BeforeEach
    void ownHome(TestInfo t) {
        home = tmp.resolve(t.getTestMethod().orElseThrow().getName());
    }

    private static void copy(String text) {
        ClipboardContent c = new ClipboardContent();
        c.putString(text);
        Clipboard.getSystemClipboard().setContent(c);
    }

    private static TreeView<?> traces() {
        return (TreeView<?>) App.visible().stream().filter(n -> n instanceof TreeView && "Stack traces".equals(n.getAccessibleText())).findFirst()
                .orElseThrow(() -> new AssertionError("No stack traces"));
    }

    @Test
    void aPastedTraceLeadsToTheLines() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                copy("nothing special");
                app.run("pasteTrace");
                assertThat(App.says("Copy a stack trace and paste it here.")).isTrue();
                App.awaitText("has no stack trace");
                copy(TRACE);
                Fx.click(App.visible().stream().filter(n -> n instanceof javafx.scene.control.Button b && "Paste Stack Trace".equals(b.getText())).findFirst().orElseThrow());
                App.awaitText("IllegalArgumentException: Order has no items");
                app.layout();
                assertThat(App.says("4 calls in classes that aren't open")).isTrue();
                assertThat(App.says("Caused by: IOException: disk")).isTrue();
                assertThat(App.says("3 more as above")).isTrue();
                assertThat(App.says("Work.run")).as("one call alone is not folded").isTrue();

                Fx.press(traces(), KeyCode.ENTER); // the first call into an open class is selected
                CodeView v = app.code();
                Fx.await("the line that threw", () -> v.document().lines().line(v.caretLine()).contains("throw new IllegalArgumentException"));
                app.run("tw.traces");
                Fx.press(traces(), KeyCode.DOWN);
                Fx.press(traces(), KeyCode.ENTER);
                Fx.await("the call of the method above", () -> "validate".equals(v.selectedText()));
            }
        });
    }

    @Test
    void removedTracesCanComeBack() {
        Fx.run(() -> {
            try (App app = new App(home).open(ear)) {
                copy(TRACE);
                app.run("pasteTrace");
                App.awaitText("IllegalArgumentException");
                copy("java.lang.Error: other\n\tat a.B.c(B.java:1)");
                app.run("pasteTrace");
                App.awaitText("Error: other");
                app.layout();
                assertThat(traces().getRoot().getChildren()).hasSize(2);
                Fx.press(traces(), KeyCode.DELETE);
                assertThat(traces().getRoot().getChildren()).hasSize(1);
                app.layout();
                assertThat(App.says("Error: other")).isFalse();
                Fx.await("Undo", () -> App.has("Undo"));
                app.layout();
                Fx.click(App.find("Undo"));
                app.layout();
                assertThat(traces().getRoot().getChildren()).hasSize(2);
            }
        });
    }

    private static boolean logHas(int rows) {
        return App.visible().stream().anyMatch(n -> n instanceof ListView<?> l && "Log".equals(n.getAccessibleText()) && l.getItems().size() == rows);
    }

    private static ListView<?> log() {
        return (ListView<?>) App.visible().stream().filter(n -> n instanceof ListView && "Log".equals(n.getAccessibleText())).findFirst()
                .orElseThrow(() -> new AssertionError("The log shows no rows"));
    }

    private static MenuItem choice(String text) {
        MenuButton b = (MenuButton) App.visible().stream().filter(n -> n instanceof MenuButton && String.valueOf(n.getAccessibleText()).startsWith("Which messages"))
                .findFirst().orElseThrow();
        b.show();
        List<MenuItem> items = List.copyOf(b.getItems());
        b.hide();
        return App.item(items, text);
    }

    @Test
    void theLogCanShowOnlyProblems() {
        Fx.run(() -> {
            try (App app = new App(home)) {
                app.services.messages().log(Level.INFO, "all fine", null);
                app.services.messages().log(Level.WARNING, "a warning", null);
                app.run("tw.log");
                app.services.messages().log(Level.ERROR, "an error", null);
                Fx.await("three", () -> logHas(3));
                App.pick(choice("Warnings and errors"));
                assertThat(log().getItems()).hasSize(2);
                app.services.messages().log(Level.INFO, "still fine", null);
                app.services.messages().log(Level.ERROR, "another", null);
                Fx.await("the new error", () -> logHas(3));
                App.pick(choice("Errors"));
                assertThat(log().getItems()).hasSize(2);
                app.services.messages().clear();
                App.awaitText("No errors.");
                app.services.messages().log(Level.INFO, "fine again", null);
                app.layout();
                Fx.click(App.find("Show all messages"));
                Fx.await("everything", () -> logHas(1));
            }
        });
    }

    @Test
    void theLogStaysWhereTheUserReads() {
        Fx.run(() -> {
            try (App app = new App(home)) {
                for (int i = 0; i < 100; i++) {
                    app.services.messages().log(Level.INFO, "message " + i, null);
                }
                app.run("tw.log");
                Fx.await("the rows", () -> log().getItems().size() >= 100);
                app.layout();
                assertThat(App.says("message 99")).as("starts at the end").isTrue();
                log().scrollTo(10);
                app.layout();
                app.services.messages().log(Level.INFO, "a new one", null);
                Fx.await("the new row", () -> log().getItems().size() >= 101);
                app.layout();
                assertThat(App.says("message 10")).isTrue();
                assertThat(App.says("a new one")).isFalse();
                log().scrollTo(log().getItems().size() - 1);
                app.layout();
                app.services.messages().log(Level.INFO, "the newest", null);
                App.awaitText("the newest");
            }
        });
    }
}

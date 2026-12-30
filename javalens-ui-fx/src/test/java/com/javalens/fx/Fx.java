package com.javalens.fx;

import com.javalens.fx.theme.AppTheme;
import com.javalens.ui.common.theme.ThemePalette;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.robot.Robot;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** JavaFX without a screen: windows are drawn into memory, so nothing appears on the desktop. */
public final class Fx {
    private static final List<Throwable> FAILURES = new ArrayList<>();

    static {
        System.setProperty("glass.platform", "Monocle");
        System.setProperty("monocle.platform", "Headless");
        System.setProperty("prism.order", "sw");
        // Not the default folder in the user's profile.
        System.setProperty("javafx.cachedir", Path.of("build/javafx").toAbsolutePath().toString());
        Platform.startup(() -> Thread.currentThread().setUncaughtExceptionHandler((t, e) -> FAILURES.add(e)));
        Platform.setImplicitExit(false);
    }

    private Fx() {
    }

    /** Runs a test on the FX thread. Errors thrown by event handlers and layout fail it too. */
    public static void run(ThrowingRunnable r) {
        call(() -> {
            FAILURES.clear();
            AppTheme.apply(ThemePalette.DEFAULT, false, true);
            try {
                r.run();
            } finally {
                List.copyOf(Window.getWindows()).forEach(Window::hide);
            }
            if (!FAILURES.isEmpty()) {
                throw new AssertionError("A handler failed", FAILURES.get(0));
            }
            return null;
        });
    }

    public interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static <T> T call(Callable<T> c) {
        CompletableFuture<T> f = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                f.complete(c.call());
            } catch (Throwable t) {
                f.completeExceptionally(t);
            }
        });
        try {
            return f.get(60, TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException e) {
            if (e.getCause() instanceof Error err) {
                throw err;
            }
            throw new AssertionError(e.getCause());
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    /** Puts a node in a window and lays it out. */
    public static Stage show(Parent root, double width, double height) {
        Stage s = new Stage();
        s.setScene(new Scene(root, width, height));
        s.show();
        layout(root);
        return s;
    }

    public static void layout(Node n) {
        Parent root = n.getScene().getRoot();
        root.applyCss();
        root.layout();
        // Lists make their rows in the first pass and place them in the second.
        root.applyCss();
        root.layout();
    }

    /** Lets waiting events, animations and {@code runLater} calls run until something is true. */
    public static void await(String what, BooleanSupplier done) {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (!done.getAsBoolean()) {
            if (System.nanoTime() > end) {
                throw new AssertionError("Did not happen within 20 s: " + what);
            }
            Object key = new Object();
            Platform.runLater(() -> Platform.exitNestedEventLoop(key, null));
            Platform.enterNestedEventLoop(key);
        }
    }

    // ------------------------------------------------------------------ input

    public static void press(Node target, KeyCode key, KeyCode... held) {
        List<KeyCode> h = List.of(held);
        for (var type : List.of(KeyEvent.KEY_PRESSED, KeyEvent.KEY_RELEASED)) {
            Event.fireEvent(target, new KeyEvent(type, "", "", key, h.contains(KeyCode.SHIFT), h.contains(KeyCode.CONTROL),
                    h.contains(KeyCode.ALT), false));
        }
    }

    public static void type(Node target, String text) {
        for (char c : text.toCharArray()) {
            Event.fireEvent(target, new KeyEvent(KeyEvent.KEY_TYPED, String.valueOf(c), "", KeyCode.UNDEFINED, false, false, false, false));
        }
    }

    public static void click(Node target) {
        click(target, 1, false);
    }

    public static void click(Node target, int times, boolean control) {
        for (int n = 1; n <= times; n++) {
            for (var type : List.of(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED)) {
                Event.fireEvent(target, mouse(type, target, MouseButton.PRIMARY, n, control));
            }
        }
    }

    /** A mouse event at a point of the target, counted from its top left corner. */
    public static void mouseAt(javafx.event.EventType<MouseEvent> type, Node target, double x, double y, MouseButton button, int clicks,
                               KeyCode... held) {
        List<KeyCode> h = List.of(held);
        var at = target.localToScene(x, y);
        var screen = target.localToScreen(x, y);
        boolean down = type == MouseEvent.MOUSE_PRESSED || type == MouseEvent.MOUSE_DRAGGED;
        Event.fireEvent(target, new MouseEvent(type, at.getX(), at.getY(), screen.getX(), screen.getY(), button, clicks,
                h.contains(KeyCode.SHIFT), h.contains(KeyCode.CONTROL), h.contains(KeyCode.ALT), false, down && button == MouseButton.PRIMARY,
                false, down && button == MouseButton.SECONDARY, false, false, true, new PickResult(target, at.getX(), at.getY())));
    }

    public static void clickAt(Node target, double x, double y, int clicks, KeyCode... held) {
        for (int n = 1; n <= clicks; n++) {
            mouseAt(MouseEvent.MOUSE_PRESSED, target, x, y, MouseButton.PRIMARY, n, held);
            mouseAt(MouseEvent.MOUSE_RELEASED, target, x, y, MouseButton.PRIMARY, n, held);
            mouseAt(MouseEvent.MOUSE_CLICKED, target, x, y, MouseButton.PRIMARY, n, held);
        }
    }

    /**
     * Drags with the mouse of the screen in memory, from the middle of a node to a point of another
     * one given as parts of its width and height. Drag and drop has an event loop of its own, so the
     * steps come from a timer.
     */
    public static void drag(Node from, Node to, double x, double y) {
        Robot mouse = new Robot();
        Point2D start = from.localToScreen(from.getLayoutBounds().getCenterX(), from.getLayoutBounds().getCenterY());
        Point2D end = to.localToScreen(to.getLayoutBounds().getWidth() * x, to.getLayoutBounds().getHeight() * y);
        Deque<Runnable> steps = new ArrayDeque<>(List.of(
                () -> mouse.mouseMove(start),
                () -> mouse.mousePress(MouseButton.PRIMARY),
                () -> mouse.mouseMove(start.add(12, 0)),
                () -> mouse.mouseMove(start.midpoint(end)),
                () -> mouse.mouseMove(end.subtract(2, 0)),
                () -> mouse.mouseMove(end),
                () -> mouse.mouseRelease(MouseButton.PRIMARY)));
        int[] rest = {3};
        Object done = new Object();
        Timeline timer = new Timeline(new KeyFrame(Duration.millis(40), e -> {
            if (!steps.isEmpty()) {
                steps.poll().run();
            } else if (rest[0]-- == 0) {
                Platform.exitNestedEventLoop(done, null);
            }
        }));
        timer.setCycleCount(Animation.INDEFINITE);
        timer.play();
        Platform.enterNestedEventLoop(done); // one loop for all of it, or the loop of the drag would end the wrong one
        timer.stop();
    }

    public static MouseEvent mouse(javafx.event.EventType<MouseEvent> type, Node target, MouseButton button, int clicks, boolean control) {
        var middle = target.localToScene(target.getLayoutBounds().getCenterX(), target.getLayoutBounds().getCenterY());
        double x = middle.getX(); // an event without a source counts from the scene
        double y = middle.getY();
        var screen = target.localToScreen(target.sceneToLocal(middle));
        boolean down = type == MouseEvent.MOUSE_PRESSED;
        return new MouseEvent(type, x, y, screen == null ? 0 : screen.getX(), screen == null ? 0 : screen.getY(), button, clicks,
                false, control, false, false, down && button == MouseButton.PRIMARY, down && button == MouseButton.MIDDLE,
                false, false, false, true, new PickResult(target, x, y));
    }
}

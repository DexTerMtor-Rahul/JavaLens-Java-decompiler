package com.javalens.fx;

import com.javalens.core.JavaLens;
import javafx.stage.Stage;

/** Ends the process for certain: a task that hangs must not leave it behind without a window. */
final class Shutdown {
    private static final long CLOSE_MS = 1500;
    private static final long AT_MOST_MS = 4000;

    private Shutdown() {
    }

    static void exit(Stage stage, JavaLens lens) {
        stage.hide();
        daemon("javalens-exit-watchdog", () -> {
            sleep(AT_MOST_MS);
            Runtime.getRuntime().halt(0); // a shutdown hook hangs
        }).start();
        new Thread(() -> {
            Thread closer = daemon("javalens-close", () -> {
                try {
                    lens.close();
                } catch (Throwable e) {
                    // Ending anyway: settings are saved, and caches are written as they fill.
                }
            });
            closer.start();
            try {
                closer.join(CLOSE_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            System.exit(0);
        }, "javalens-exit").start();
    }

    private static Thread daemon(String name, Runnable r) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        return t;
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}

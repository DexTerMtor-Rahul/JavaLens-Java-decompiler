package com.javalens.ui.common.platform;

import com.javalens.core.JavaLens;
import com.javalens.core.JavaLensHome;
import com.javalens.core.TaskScheduler.Priority;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** Background work, messages, history, the Open dialog's start and the single window. */
class SmallServicesTest {
    @TempDir
    Path dir;

    // ------------------------------------------------------------------ background work

    @Test
    void backgroundWorkGoesOnOnTheUiThread() throws Exception {
        BlockingQueue<Runnable> ui = new LinkedBlockingQueue<>();
        try (JavaLens lens = new JavaLens(new JavaLensHome(dir.resolve("home")), false)) {
            Services services = Services.of(lens, ui::add);
            List<String> got = new ArrayList<>();
            services.later(Priority.NAVIGATE, () -> "found", got::add, e -> got.add("failed"));
            ui.poll(10, TimeUnit.SECONDS).run();
            services.<String>later(Priority.NAVIGATE, () -> {
                throw new IOException("the disk is gone");
            }, got::add, e -> got.add(Messages.reason(e)));
            ui.poll(10, TimeUnit.SECONDS).run();
            assertThat(got).hasSize(2).startsWith("found");
            assertThat(got.get(1)).contains("the disk is gone");
        }
    }

    @Test
    void nothingBeginsAndNothingFailsWhileJavaLensCloses() {
        List<Object> told = new ArrayList<>();
        JavaLens lens = new JavaLens(new JavaLensHome(dir.resolve("home")), false);
        Services services = Services.of(lens, Runnable::run);
        lens.close();
        services.later(Priority.NAVIGATE, () -> "too late", told::add, told::add);
        assertThat(told).isEmpty();
    }

    // ------------------------------------------------------------------ history

    @Test
    void backAndForwardGoThroughThePlaces() {
        NavigationHistory<String> h = new NavigationHistory<>();
        assertThat(h.back()).isNull();
        h.visit("a:1");
        h.visit("b:1");
        h.visit("b:1");
        h.moved("b:9");
        h.visit("c:1");
        assertThat(h.back()).as("where the caret was when b was left").isEqualTo("b:9");
        assertThat(h.back()).isEqualTo("a:1");
        assertThat(h.canGoBack()).isFalse();
        assertThat(h.forward()).isEqualTo("b:9");
        h.visit("d:1");
        assertThat(h.canGoForward()).as("a new way starts here").isFalse();
        assertThat(h.back()).isEqualTo("b:9");
    }

    @Test
    void placesOfAClosedArchiveAreForgotten() {
        NavigationHistory<String> h = new NavigationHistory<>();
        List.of("x1", "a", "x2", "b", "x3").forEach(h::visit);
        h.forget(p -> p.startsWith("x"));
        assertThat(h.current()).isNull();
        assertThat(h.back()).isEqualTo("b");
        assertThat(h.back()).isEqualTo("a");
        assertThat(h.canGoBack()).isFalse();
    }

    @Test
    void theHistoryDoesNotGrowForEver() {
        NavigationHistory<Integer> h = new NavigationHistory<>();
        for (int i = 0; i < 500; i++) {
            h.visit(i);
        }
        int steps = 0;
        while (h.back() != null) {
            steps++;
        }
        assertThat(steps).isEqualTo(100);
    }

    // ------------------------------------------------------------------ messages

    @Test
    void everyMessageIsInTheLogAndOnlySomeAreLoud() {
        Messages m = new Messages(Runnable::run);
        List<String> seen = new ArrayList<>();
        m.add(new Messages.Listener() {
            @Override
            public void status(String text) {
                seen.add("status " + text);
            }

            @Override
            public void toast(Messages.Level level, String text, Messages.Action action) {
                seen.add(level + " " + text);
            }
        });
        m.status("opened");
        m.log(Messages.Level.WARNING, "one jar is broken", null);
        m.error("Cannot open x", new IOException("bad header"));
        m.hint("Open a class first");
        assertThat(seen).containsExactly("status opened", "ERROR Cannot open x", "status Open a class first");
        assertThat(m.entries()).extracting(Messages.Entry::text).containsExactly("opened", "one jar is broken", "Cannot open x");
        assertThat(m.entries().get(2).details()).contains("bad header").contains("at com.javalens");
        for (int i = 0; i < 1000; i++) {
            m.status("n" + i);
        }
        assertThat(m.entries()).hasSize(400);
        m.clear();
        assertThat(m.entries()).isEmpty();
    }

    @Test
    void reasonsAreInWords() {
        assertThat(Messages.reason(new CompletionException(new NoSuchFileException("D:\\x.jar")))).isEqualTo("The file does not exist");
        assertThat(Messages.reason(new CompletionException(new IOException("not a ZIP file")))).isEqualTo("not a ZIP file");
        assertThat(Messages.reason(new IllegalStateException())).isEqualTo("IllegalStateException");
    }

    // ------------------------------------------------------------------ open dialog

    @Test
    void theOpenDialogStartsWhereTheLastFileWas() throws IOException {
        Path jar = Files.writeString(dir.resolve("a.jar"), "");
        assertThat(OpenFilters.startFolder(List.of(jar.toString()))).isEqualTo(dir.toFile());
        assertThat(OpenFilters.startFolder(List.of(dir.resolve("gone/b.jar").toString(), "bad\0name", jar.toString()))).isEqualTo(dir.toFile());
        assertThat(OpenFilters.startFolder(List.of())).isNull();
        // The old Open dialog failed when the last thing opened was a whole drive.
        File drive = dir.getRoot().toFile();
        assertThat(OpenFilters.startFolder(List.of(drive.toString()))).isEqualTo(drive);
        assertThat(OpenFilters.all().get(0).text()).startsWith("All supported files (*.").endsWith(", …)");
        assertThat(OpenFilters.all().get(2).text()).isEqualTo("Class files (*.class)");
    }

    // ------------------------------------------------------------------ single window

    @Test
    void aSecondStartPassesItsFilesOn() throws Exception {
        Path port = dir.resolve("home/instance.port");
        SingleInstance first = new SingleInstance(port);
        assertThat(first.send(List.of(dir))).as("nobody is there yet").isFalse();
        BlockingQueue<List<Path>> got = new LinkedBlockingQueue<>();
        first.listen(got::add);
        for (int i = 0; i < 100 && !Files.exists(port); i++) {
            Thread.sleep(20);
        }
        Path umlaut = dir.resolve("Prüfung 1.ear");
        assertThat(new SingleInstance(port).send(List.of(umlaut, dir))).isTrue();
        assertThat(got.poll(5, TimeUnit.SECONDS)).containsExactly(umlaut, dir);
        assertThat(new SingleInstance(port).send(List.of())).as("only to bring the window to the front").isTrue();
        assertThat(got.poll(5, TimeUnit.SECONDS)).isEmpty();
    }

    @Test
    void anOldPortFileDoesNotStopTheStart() throws IOException {
        Path port = Files.writeString(dir.resolve("instance.port"), "1");
        assertThat(new SingleInstance(port).send(List.of())).isFalse();
        Files.writeString(port, "not a number");
        assertThat(new SingleInstance(port).send(List.of())).isFalse();
    }
}

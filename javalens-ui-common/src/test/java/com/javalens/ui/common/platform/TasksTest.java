package com.javalens.ui.common.platform;

import com.javalens.core.TaskScheduler;
import com.javalens.core.TaskScheduler.Priority;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class TasksTest {
    private final TaskScheduler scheduler = new TaskScheduler(2);

    @AfterEach
    void close() {
        scheduler.close();
    }

    @Test
    void manyReportsArriveAsOne() {
        Deque<Runnable> ui = new ArrayDeque<>();
        Tasks tasks = new Tasks(scheduler, ui::add);
        int[] told = {0};
        tasks.onChange(() -> told[0]++);
        Tasks.Task t = tasks.start("Indexing", () -> { });
        for (int i = 1; i <= 1000; i++) {
            t.report(i, 1000, i + " of 1000");
        }
        assertThat(ui).hasSize(1);
        ui.poll().run();
        assertThat(told[0]).isEqualTo(1);
        assertThat(t.fraction()).isEqualTo(1);
        t.end();
        t.end();
        assertThat(ui).as("the end is reported again, but once").hasSize(1);
        assertThat(tasks.running()).isEmpty();
    }

    @Test
    void workIsShownWhileItRunsAndCanBeStopped() throws Exception {
        Tasks tasks = new Tasks(scheduler, Runnable::run);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch ended = new CountDownLatch(1);
        CompletableFuture<String> f = tasks.run("Export", Priority.SEARCH, t -> {
            started.countDown();
            while (!t.isStopped()) {
                Thread.onSpinWait();
            }
            ended.countDown();
            return "too late";
        });
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(tasks.running()).extracting(Tasks.Task::name).containsExactly("Export");
        tasks.running().get(0).stop();
        assertThat(ended.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(f).isCancelled();
    }

    @Test
    void cancellingTheResultStopsTheWork() throws Exception {
        Tasks tasks = new Tasks(scheduler, Runnable::run);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch ended = new CountDownLatch(1);
        CompletableFuture<String> f = tasks.run("Export", Priority.SEARCH, t -> {
            started.countDown();
            while (!t.isStopped()) {
                Thread.onSpinWait();
            }
            ended.countDown();
            return "too late";
        });
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
        f.cancel(false);
        assertThat(ended.await(5, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void whileJavaLensClosesATaskEndsAtOnce() {
        Tasks tasks = new Tasks(scheduler, Runnable::run);
        scheduler.close();
        assertThat(tasks.run("Export", Priority.SEARCH, t -> "too late")).isCancelled();
        assertThat(tasks.running()).isEmpty();
    }

    @Test
    void aFailureIsPassedOnAndTheTaskGoesAway() throws Exception {
        CountDownLatch gone = new CountDownLatch(1);
        Tasks tasks = new Tasks(scheduler, Runnable::run);
        tasks.onChange(() -> {
            if (tasks.running().isEmpty()) {
                gone.countDown();
            }
        });
        CompletableFuture<Object> f = tasks.run("Export", Priority.SEARCH, t -> {
            throw new java.io.IOException("disk full");
        });
        assertThat(f).failsWithin(java.time.Duration.ofSeconds(5)).withThrowableThat().withMessageContaining("disk full");
        assertThat(gone.await(5, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void anUnknownTotalHasNoFraction() {
        Tasks.Task t = new Tasks(scheduler, Runnable::run).start("Reading", null);
        assertThat(t.fraction()).isEqualTo(-1);
        t.report(3, 0, null);
        assertThat(t.fraction()).isEqualTo(-1);
        assertThat(t.detail()).isEmpty();
        assertThat(t.canStop()).isFalse();
        t.stop();
        assertThat(t.isStopped()).isFalse();
    }
}

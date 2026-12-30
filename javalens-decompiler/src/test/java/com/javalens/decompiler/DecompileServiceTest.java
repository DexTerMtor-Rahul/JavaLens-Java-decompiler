package com.javalens.decompiler;

import com.javalens.api.decompile.ClassBytesProvider;
import com.javalens.api.decompile.ClassRequest;
import com.javalens.api.decompile.DecompileResult;
import com.javalens.api.decompile.DecompilerEngine;
import com.javalens.testkit.SampleArchives;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DecompileServiceTest {

    static Map<String, byte[]> classes;
    static ClassRequest orderService;

    @BeforeAll
    static void compile() {
        Map<String, String> src = new HashMap<>();
        src.putAll(SampleArchives.stubSourcesPublic());
        src.putAll(SampleArchives.orderSourcesPublic());
        classes = SampleArchives.compile(src);
        ClassBytesProvider provider = n -> classes.get(n + ".class");
        orderService = new ClassRequest("com/acme/order/service/OrderService",
                classes.get("com/acme/order/service/OrderService.class"), Map.of(), provider, Map.of());
    }

    @Test
    void registryFindsAllThreeEnginesInFallbackOrder() {
        EngineRegistry reg = EngineRegistry.load();
        assertThat(reg.all()).extracting(DecompilerEngine::id).containsExactly("vineflower", "cfr", "bytecode");
        assertThat(reg.defaultEngine().id()).isEqualTo("vineflower");
    }

    @Test
    void everyEngineDecompilesAndMapsLines() throws Exception {
        try (DecompileService svc = new DecompileService(EngineRegistry.load(), DecompileCache.memoryOnly())) {
            for (String engine : List.of("vineflower", "cfr", "bytecode")) {
                DecompileResult r = svc.decompileWith(orderService, engine).result();
                String[] lines = r.source().split("\n", -1);
                assertThat(r.source()).as(engine).contains("placeOrder");
                // "validate(request);" is line 22 of the original source: the map must find it.
                int out = r.lineMap().outputLineOf(22);
                assertThat(out).as(engine + " output line for original 22").isGreaterThan(0);
                String text = lines[out - 1];
                if (engine.equals("bytecode")) {
                    assertThat(text).as(engine).containsAnyOf("LINENUMBER 22", "ALOAD", "INVOKE");
                } else {
                    assertThat(text).as(engine + " line " + out).contains("validate(");
                    // Original line 25: "return repository.save(order);"
                    assertThat(lines[r.lineMap().outputLineOf(25) - 1]).as(engine).contains("save(");
                }
            }
        }
    }

    @Test
    void vineflowerResolvesWorkspaceTypesForImports() throws Exception {
        try (DecompileService svc = new DecompileService(EngineRegistry.load(), DecompileCache.memoryOnly())) {
            String src = svc.decompileWith(orderService, "vineflower").result().source();
            assertThat(src).contains("import jakarta.transaction.Transactional;", "@Transactional", "@Service",
                    "public Order placeOrder(OrderRequest request)");
        }
    }

    @Test
    void fallsBackWhenAnEngineFailsOrTimesOut() {
        DecompilerEngine broken = new FakeEngine("broken", 1, () -> {
            throw new IllegalStateException("boom");
        });
        DecompilerEngine slow = new FakeEngine("slow", 2, () -> {
            Thread.sleep(5_000);
            return null;
        });
        DecompilerEngine good = new FakeEngine("good", 3, () -> new DecompileResult("good", "class X {}", null, 0, List.of()));
        try (DecompileService svc = new DecompileService(new EngineRegistry(List.of(broken, slow, good)),
                DecompileCache.memoryOnly(), 200, 2)) {
            DecompileService.Outcome o = svc.decompile(orderService, "broken");
            assertThat(o.engine().id()).isEqualTo("good");
            assertThat(o.fellBack()).isTrue();
            assertThat(o.failures()).hasSize(2);
            assertThat(o.failures().get(0)).contains("boom");
            assertThat(o.failures().get(1)).contains("timed out");
        }
    }

    @Test
    void secondRequestIsServedFromDiskCache(@TempDir Path dir) throws Exception {
        try (DecompileService svc = new DecompileService(EngineRegistry.load(), new DecompileCache(dir, 1 << 20))) {
            assertThat(svc.decompile(orderService, "cfr").fromCache()).isFalse();
        }
        try (DecompileService svc = new DecompileService(EngineRegistry.load(), new DecompileCache(dir, 1 << 20))) {
            DecompileService.Outcome o = svc.decompile(orderService, "cfr");
            assertThat(o.fromCache()).isTrue();
            assertThat(o.result().lineMap().outputLineOf(22)).isGreaterThan(0);
        }
    }

    @Test
    void theBudgetCountsOnlyTheTimeAnEngineRunsNotTheTimeQueued() throws Exception {
        // One worker, 300 ms budget, 200 ms per class: four classes asked for at once queue behind
        // each other for up to 600 ms, yet none of them ran longer than its budget.
        DecompilerEngine steady = new FakeEngine("steady", 1, () -> {
            Thread.sleep(200);
            return new DecompileResult("steady", "class X {}", null, 0, List.of());
        });
        try (DecompileService svc = new DecompileService(new EngineRegistry(List.of(steady)), DecompileCache.memoryOnly(), 300, 1)) {
            List<java.util.concurrent.CompletableFuture<DecompileService.Outcome>> all = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                ClassRequest r = new ClassRequest("X" + i, new byte[]{(byte) i}, Map.of(), n -> null, Map.of());
                all.add(java.util.concurrent.CompletableFuture.supplyAsync(() -> svc.decompile(r, "steady")));
            }
            for (var f : all) {
                DecompileService.Outcome o = f.get(10, java.util.concurrent.TimeUnit.SECONDS);
                assertThat(o.engine().id()).isEqualTo("steady");
                assertThat(o.failures()).isEmpty();
                assertThat(o.result().millis()).isLessThan(300);
            }
        }
    }

    @Test
    void anEngineThatTimedOutOnAClassIsNotWaitedForAgain(@TempDir Path dir) throws Exception {
        java.util.concurrent.atomic.AtomicInteger slowRuns = new java.util.concurrent.atomic.AtomicInteger();
        DecompilerEngine slow = new FakeEngine("slow", 1, () -> {
            slowRuns.incrementAndGet();
            Thread.sleep(5_000);
            return null;
        });
        DecompilerEngine good = new FakeEngine("good", 2, () -> new DecompileResult("good", "class X {}", null, 0, List.of()));
        EngineRegistry reg = new EngineRegistry(List.of(slow, good));
        ClassRequest large = new ClassRequest("Large", new byte[100_000], Map.of(), n -> null, Map.of());
        try (DecompileService svc = new DecompileService(reg, new DecompileCache(dir, 1 << 20), 200, 2)) {
            assertThat(svc.decompile(large, "slow").failures()).singleElement().asString().contains("timed out");
            long t0 = System.nanoTime();
            DecompileService.Outcome again = svc.decompile(large, "slow");
            assertThat((System.nanoTime() - t0) / 1_000_000).isLessThan(150); // straight to the cached fallback
            assertThat(again.fromCache()).isTrue();
            assertThat(again.failures()).singleElement().asString().contains("timed out");
            assertThat(slowRuns).hasValue(1);
        }
        // Remembered across restarts, but a bigger budget gets a new try.
        try (DecompileService svc = new DecompileService(reg, new DecompileCache(dir, 1 << 20), 200, 2)) {
            assertThat(svc.decompile(large, "slow").engine().id()).isEqualTo("good");
            assertThat(slowRuns).hasValue(1);
            svc.setBudgetMillis(300);
            svc.decompile(large, "slow");
            assertThat(slowRuns).hasValue(2);
            svc.decompile(large, "slow", 400, () -> false); // and so does a user who asks for it
            assertThat(slowRuns).hasValue(3);
            // A small class ran out of time because the computer was busy. That is over after a restart.
            svc.decompile(orderService, "slow");
            svc.decompile(orderService, "slow");
            assertThat(slowRuns).hasValue(4);
        }
        try (DecompileService svc = new DecompileService(reg, new DecompileCache(dir, 1 << 20), 200, 2)) {
            svc.decompile(orderService, "slow");
            assertThat(slowRuns).hasValue(5);
        }
    }

    @Test
    void oneEngineAloneGetsMoreTimeWhenTheUserWants() throws Exception {
        DecompilerEngine slow = new FakeEngine("slow", 1, () -> {
            Thread.sleep(600);
            return new DecompileResult("slow", "class X {}", null, 0, List.of());
        });
        try (DecompileService svc = new DecompileService(new EngineRegistry(List.of(slow)), DecompileCache.memoryOnly(), 200, 2)) {
            assertThatThrownBy(() -> svc.decompileWith(orderService, "slow")).isInstanceOf(java.util.concurrent.TimeoutException.class);
            assertThatThrownBy(() -> svc.decompileWith(orderService, "slow", 5_000, () -> true)).isInstanceOf(java.util.concurrent.CancellationException.class);
            assertThat(svc.decompileWith(orderService, "slow", 5_000, () -> false).result().source()).isEqualTo("class X {}");
            assertThat(svc.decompileWith(orderService, "slow").fromCache()).isTrue();
        }
    }

    @Test
    void aUserWhoStopsWaitingLeavesNoFailureBehind() {
        java.util.concurrent.atomic.AtomicInteger runs = new java.util.concurrent.atomic.AtomicInteger();
        DecompilerEngine slow = new FakeEngine("slow", 1, () -> {
            if (runs.incrementAndGet() == 1) {
                Thread.sleep(20_000);
            }
            return new DecompileResult("slow", "class X {}", null, 0, List.of());
        });
        try (DecompileService svc = new DecompileService(new EngineRegistry(List.of(slow)), DecompileCache.memoryOnly(), 5_000, 1)) {
            long t0 = System.nanoTime();
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> svc.decompile(orderService, "slow", 60_000, () -> runs.get() > 0))
                    .isInstanceOf(java.util.concurrent.CancellationException.class);
            assertThat((System.nanoTime() - t0) / 1_000_000).isLessThan(3_000);
            assertThat(svc.decompile(orderService, "slow").failures()).isEmpty();
        }
    }

    /** Some engines can't be stopped. The next class must not wait until they are done, and they must not pile up. */
    @Test
    void anEngineThatDoesNotStopHoldsUpNobody() throws Exception {
        java.util.concurrent.CountDownLatch end = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger runs = new java.util.concurrent.atomic.AtomicInteger();
        DecompilerEngine stubborn = new FakeEngine("stubborn", 1, () -> {
            runs.incrementAndGet();
            while (end.getCount() > 0) {
                Thread.onSpinWait();
            }
            return new DecompileResult("stubborn", "class X {}", null, 0, List.of());
        });
        DecompilerEngine good = new FakeEngine("good", 2, () -> new DecompileResult("good", "class X {}", null, 0, List.of()));
        try (DecompileService svc = new DecompileService(new EngineRegistry(List.of(stubborn, good)), DecompileCache.memoryOnly(), 100, 1)) {
            for (int i = 0; i < 4; i++) {
                long t0 = System.nanoTime();
                DecompileService.Outcome o = svc.decompile(new ClassRequest("X" + i, new byte[]{(byte) i}, Map.of(), n -> null, Map.of()), "stubborn");
                assertThat(o.engine().id()).isEqualTo("good");
                assertThat(o.failures()).singleElement().asString().contains(i < 2 ? "timed out" : "still busy");
                assertThat((System.nanoTime() - t0) / 1_000_000).as("class " + i).isLessThan(1_000);
            }
            assertThat(runs).hasValue(2);
            end.countDown();
            ClassRequest next = new ClassRequest("Y", new byte[]{9}, Map.of(), n -> null, Map.of());
            long until = System.nanoTime() + 5_000_000_000L;
            while (!svc.decompile(next, "stubborn").engine().id().equals("stubborn") && System.nanoTime() < until) {
                Thread.sleep(20);
            }
            assertThat(svc.decompile(next, "stubborn").engine().id()).as("it is used again once it is free").isEqualTo("stubborn");
        } finally {
            end.countDown();
        }
    }

    @Test
    void vineflowerStopsWhenItsTimeIsOver() throws Exception {
        StringBuilder src = new StringBuilder("package big;\npublic class Big {\n");
        for (int m = 0; m < 150; m++) {
            src.append("  int m").append(m).append("(int a, int b) {\n");
            for (int i = 0; i < 60; i++) {
                src.append("    if (a > ").append(i).append(") { b += a * ").append(i).append("; } else { for (int k = 0; k < a; k++) { b -= k; } }\n");
            }
            src.append("    return b;\n  }\n");
        }
        byte[] big = SampleArchives.compile(Map.of("big/Big.java", src.append("}\n").toString())).get("big/Big.class");
        try (DecompileService svc = new DecompileService(EngineRegistry.load(), DecompileCache.memoryOnly(), 150, 1)) {
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> svc.decompileWith(new ClassRequest("big/Big", big, Map.of(), n -> null, Map.of()), "vineflower"))
                    .isInstanceOf(java.util.concurrent.TimeoutException.class);
            // up to 3 s on a computer that is not busy; the whole class takes over 50 s
            long until = System.nanoTime() + 20_000_000_000L;
            while (vineflowerWorks() && System.nanoTime() < until) {
                Thread.sleep(50);
            }
            assertThat(vineflowerWorks()).isFalse();
        }
    }

    private static boolean vineflowerWorks() {
        return Thread.getAllStackTraces().values().stream().flatMap(java.util.Arrays::stream)
                .anyMatch(f -> f.getClassName().startsWith("org.jetbrains.java.decompiler"));
    }

    @Test
    void whenEveryEngineFailsTheReasonOfEachIsKnown() {
        DecompilerEngine one = new FakeEngine("one", 1, () -> {
            throw new IllegalStateException("boom");
        });
        DecompilerEngine two = new FakeEngine("two", 2, () -> {
            throw new IllegalStateException("bang");
        });
        try (DecompileService svc = new DecompileService(new EngineRegistry(List.of(one, two)), DecompileCache.memoryOnly(), 200, 2)) {
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> svc.decompile(orderService, "two"))
                    .isInstanceOfSatisfying(DecompileService.NoEngineException.class, e -> {
                        assertThat(e.failures()).hasSize(2);
                        assertThat(e.failures().get(0)).startsWith("two failed").contains("bang");
                        assertThat(e.failures().get(1)).startsWith("one failed").contains("boom");
                    });
        }
    }

    interface Body {
        DecompileResult run() throws Exception;
    }

    record FakeEngine(String id, int fallbackOrder, Body body) implements DecompilerEngine {
        @Override
        public String displayName() {
            return id;
        }

        @Override
        public String version() {
            return "1";
        }

        @Override
        public DecompileResult decompile(ClassRequest request) throws Exception {
            return body.run();
        }
    }

    @SuppressWarnings("unused")
    private static List<String> lines(String s) {
        return new ArrayList<>(List.of(s.split("\n")));
    }
}

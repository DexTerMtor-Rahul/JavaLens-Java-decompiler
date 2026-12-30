package com.javalens.core;

import com.javalens.api.vfs.Archive;
import com.javalens.index.WorkspaceIndex;
import com.javalens.testkit.SampleArchives;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TextSearchTest {

    @TempDir
    static Path tmp;
    static JavaLens lens;
    static Archive ear;

    @BeforeAll
    static void open() throws Exception {
        Path file = SampleArchives.writeOrderServiceEar(tmp.resolve("order-service.ear"));
        lens = new JavaLens(new JavaLensHome(tmp.resolve("home")), true);
        CountDownLatch done = new CountDownLatch(1);
        lens.workspace().addListener(new WorkspaceListener() {
            @Override
            public void indexChanged(WorkspaceIndex index, boolean complete) {
                if (complete && !index.archives().isEmpty()) {
                    done.countDown();
                }
            }
        });
        ear = lens.workspace().open(file).get(30, TimeUnit.SECONDS);
        assertThat(done.await(60, TimeUnit.SECONDS)).as("indexing finished").isTrue();
    }

    @AfterAll
    static void close() {
        lens.close();
    }

    private record Run(List<TextSearch.Hit> hits, TextSearch.Summary summary) {
    }

    private static Run search(TextSearch.Options o) {
        List<TextSearch.Hit> hits = new CopyOnWriteArrayList<>();
        TextSearch.Summary s = new TextSearch(lens).run(o, new TextSearch.Sink() {
            @Override
            public void hit(TextSearch.Hit hit) {
                hits.add(hit);
            }

            @Override
            public void progress(String phase, int done, int total, int matches) {
            }
        }, () -> false);
        return new Run(hits, s);
    }

    private static TextSearch.Options opts(String text) {
        return new TextSearch.Options(text, false, false, false, true, null, 0);
    }

    private static List<String> lines(Run r) {
        return r.hits().stream().map(h -> h.label() + ":" + h.line() + ":" + h.text()).sorted().toList();
    }

    /** Runs {@code o} once through the word index and once by reading every class file. */
    private static Run[] bothWays(TextSearch.Options o) {
        Run indexed = search(o);
        System.setProperty("javalens.find.scanOnly", "true");
        try {
            return new Run[]{indexed, search(o)};
        } finally {
            System.clearProperty("javalens.find.scanOnly");
        }
    }

    @Test
    void findsWordsInDecompiledSource() {
        Run r = search(opts("placeOrder"));
        assertThat(r.hits()).filteredOn(TextSearch.Hit::source).extracting(TextSearch.Hit::label)
                .contains("com.acme.order.service.OrderService");
        assertThat(r.hits()).filteredOn(h -> h.line() > 0).allSatisfy(h -> {
            assertThat(h.ranges()).isNotEmpty();
            assertThat(h.text().substring(h.ranges()[0], h.ranges()[1])).isEqualToIgnoringCase("placeOrder");
        });
        Run every = search(opts("} catch ("));
        assertThat(every.summary().everyClass()).isTrue();
        assertThat(r.summary().everyClass()).isFalse();
        assertThat(r.summary().candidates()).isPositive().isLessThan(every.summary().candidates());
        assertThat(r.summary().fromIndex()).isPositive();
        assertThat(r.summary().words()).isEqualTo("placeorder");
    }

    @Test
    void textSpanningKeywordsAndPunctuationIsFound() {
        // None of these occur whole in any class file: keywords, spaces and brackets are decompiler output.
        assertThat(search(opts("repository.save(order)")).hits()).extracting(TextSearch.Hit::label)
                .containsExactly("com.acme.order.service.OrderService");
        assertThat(search(opts("new BigDecimal(\"0.95\")")).hits()).extracting(TextSearch.Hit::label)
                .containsExactly("com.acme.order.service.PricingEngine");
        Run c = search(opts("} catch ("));
        assertThat(c.hits()).extracting(TextSearch.Hit::label).contains("com.acme.order.api.OrderController");
        assertThat(TextSearch.decompilesEveryClass(opts("return null;"))).isTrue();
        assertThat(TextSearch.decompilesEveryClass(opts("placeOrder("))).isFalse();
    }

    @Test
    void theWordIndexAndTheClassFileScanFindTheSameLines() {
        for (TextSearch.Options o : List.of(opts("placeOrder"), opts("repository.save(order)"), opts("Order has no items"),
                new TextSearch.Options("placeOrder\\(\\w+\\)", false, false, true, true, null, 0),
                new TextSearch.Options("placeOrder | priceOf", false, false, false, true, null, 0, true),
                opts("lambda$run"), opts("discount-threshold"))) {
            Run[] two = bothWays(o);
            assertThat(lines(two[1])).as(o.text()).isEqualTo(lines(two[0]));
            assertThat(two[1].summary().fromIndex()).isZero();
            assertThat(two[1].summary().poolScanned()).isPositive();
            assertThat(two[1].summary().bytesRead()).isPositive();
        }
    }

    @Test
    void regexAndAnyTermUseTheirLiteralWords() {
        Run re = search(new TextSearch.Options("placeOrder\\(\\w+\\)", false, false, true, true, null, 0));
        assertThat(re.summary().everyClass()).isFalse();
        assertThat(re.hits()).isNotEmpty().allSatisfy(h -> assertThat(h.text()).containsPattern("placeOrder\\(\\w+\\)"));
        Run any = search(new TextSearch.Options("placeOrder | priceOf", false, false, false, true, null, 0, true));
        assertThat(any.hits()).extracting(TextSearch.Hit::text).anyMatch(t -> t.contains("priceOf"))
                .anyMatch(t -> t.contains("placeOrder"));
        assertThat(any.summary().words()).isEqualTo("placeorder | priceof");
    }

    @Test
    void textOnlyInTheClassFileIsListedAtLineZero() {
        // The lambda's synthetic method name is in the class file; the decompiled source shows "r -> ...".
        Run r = search(opts("lambda$run"));
        assertThat(r.hits()).isNotEmpty().allSatisfy(h -> {
            assertThat(h.line()).isZero();
            assertThat(h.text()).startsWith("class file only: ").contains("lambda$run");
            assertThat(h.note()).isNotBlank();
            assertThat(h.text().substring(h.ranges()[0], h.ranges()[1])).isEqualTo("lambda$run");
        });
    }

    @Test
    void findsTextInResourceFiles() {
        Run r = search(opts("discount-threshold"));
        assertThat(r.hits()).isNotEmpty().allMatch(h -> !h.source() && h.label().endsWith("application.properties"));
    }

    @Test
    void wholeWordAndCaseOptions() {
        Run whole = search(new TextSearch.Options("Order", true, true, false, true, null, 0));
        assertThat(whole.hits()).isNotEmpty().allSatisfy(h -> {
            for (int i = 0; i < h.ranges().length; i += 2) {
                assertThat(h.text().substring(h.ranges()[i], h.ranges()[i + 1])).isEqualTo("Order");
            }
        });
        Run lower = search(new TextSearch.Options("order has no items", true, false, false, true, null, 0));
        assertThat(lower.hits()).isEmpty();
        Run anyCase = search(opts("order has no items"));
        assertThat(anyCase.hits()).isNotEmpty();
    }

    @Test
    void scopeAndLimit() throws Exception {
        Archive war = ear.openNested(ear.find("order-web.war").orElseThrow());
        Run scoped = search(new TextSearch.Options("placeOrder", false, false, false, true, war, 0));
        assertThat(scoped.hits()).isNotEmpty().allMatch(h -> h.archive().within(war));
        TextSearch.Options api = new TextSearch.Options("placeOrder", false, false, false, true, war, 0, false, List.of("WEB-INF/classes/com/acme/order/api/"));
        for (Run r : bothWays(api)) {
            assertThat(r.hits()).isNotEmpty().allMatch(h -> h.entry().path().startsWith("WEB-INF/classes/com/acme/order/api/"));
        }
        Run limited = search(new TextSearch.Options("Order", false, false, false, true, null, 2));
        assertThat(limited.hits()).hasSize(2);
        assertThat(limited.summary().truncated()).isTrue();
    }

    @Test
    void cancelStopsEarlyAndBadRegexIsReported() {
        TextSearch.Summary s = new TextSearch(lens).run(opts("Order"), new TextSearch.Sink() {
            @Override
            public void hit(TextSearch.Hit hit) {
            }

            @Override
            public void progress(String phase, int done, int total, int matches) {
            }
        }, () -> true);
        assertThat(s.cancelled()).isTrue();
        assertThat(s.matches()).isZero();
        assertThatThrownBy(() -> search(new TextSearch.Options("(", false, false, true, true, null, 0)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}

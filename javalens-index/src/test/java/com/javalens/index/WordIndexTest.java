package com.javalens.index;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.Entry;
import com.javalens.api.vfs.EntryKind;
import com.javalens.index.build.ClassIndexer;
import com.javalens.index.build.ClassRecord;
import com.javalens.index.build.ResourceRecord;
import com.javalens.index.build.SegmentBuilder;
import com.javalens.testkit.SampleArchives;
import com.javalens.vfs.Vfs;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;

/** The word index must give exactly the classes a check of every class file gives. */
class WordIndexTest {

    @TempDir
    Path tmp;

    private static final List<List<String[]>> QUERIES = List.of(
            List.<String[]>of(new String[]{"order"}),
            List.<String[]>of(new String[]{"placeorder"}),
            List.<String[]>of(new String[]{"pricing", "engine"}),
            List.<String[]>of(new String[]{"repository", "save", "order"}),
            List.<String[]>of(new String[]{"id"}),
            List.<String[]>of(new String[]{"x"}),
            List.<String[]>of(new String[]{"zzzqqq"}),
            List.<String[]>of(new String[]{"ljava"}),
            List.<String[]>of(new String[]{"lambda$run"}),
            List.<String[]>of(new String[]{"placeorder"}, new String[]{"priceof"}),
            List.<String[]>of(new String[]{"discount_threshold"}, new String[]{"orders", "info"}));

    @Test
    void candidatesEqualABruteForceCheckOfEveryClassFile() throws IOException {
        Path file = SampleArchives.writeOrderServiceEar(tmp.resolve("order-service.ear"));
        try (Archive ear = new Vfs().open(file)) {
            List<Archive> archives = new ArrayList<>();
            Indexer.discover(ear, archives, Indexer.Listener.NONE);
            int nonEmpty = 0;
            for (int i = 0; i < archives.size(); i++) {
                Archive a = archives.get(i);
                List<ClassRecord> classes = new ArrayList<>();
                List<ResourceRecord> resources = new ArrayList<>();
                Map<String, Set<String>> wordsOfUnit = new HashMap<>();
                Set<String> classFiles = new HashSet<>();
                for (Entry e : a.allEntries()) {
                    if (e.kind() == EntryKind.CLASS) {
                        classFiles.add(e.path());
                    }
                }
                for (Entry e : a.allEntries()) {
                    if (e.kind() == EntryKind.CLASS && a.internalNameOf(e) != null) {
                        byte[] b = e.open().readAll();
                        classes.add(ClassIndexer.index(e.path(), b));
                        wordsOfUnit.computeIfAbsent(unitOf(e.path(), classFiles), k -> new HashSet<>())
                                .addAll(List.of(ClassIndexer.words(b, UnaryOperator.identity())));
                    } else if (e.kind() == EntryKind.RESOURCE) {
                        resources.add(ResourceRecord.nameOnly(e.path()));
                    }
                }
                Segment heap = SegmentBuilder.of(a.name(), a.contentHash(), classes, resources);
                Path f = tmp.resolve(i + ".seg");
                SegmentIO.write(heap, f);
                Segment mapped = SegmentIO.read(f);
                for (List<String[]> q : QUERIES) {
                    Set<String> expected = new TreeSet<>();
                    for (Map.Entry<String, Set<String>> u : wordsOfUnit.entrySet()) {
                        for (String[] branch : q) {
                            boolean all = true;
                            for (String w : branch) {
                                all &= u.getValue().stream().anyMatch(x -> x.contains(w));
                            }
                            if (all) {
                                expected.add(u.getKey());
                            }
                        }
                    }
                    assertThat(new TreeSet<>(heap.words().candidates(q).units())).as(a.name() + " " + describe(q))
                            .isEqualTo(expected);
                    assertThat(new TreeSet<>(mapped.words().candidates(q).units())).as(a.name() + " mapped " + describe(q))
                            .isEqualTo(expected);
                    nonEmpty += expected.isEmpty() ? 0 : 1;
                }
                assertThat(mapped.words().candidates(QUERIES.get(0)).uncovered()).isEmpty();
            }
            assertThat(nonEmpty).isGreaterThan(10);
        }
    }

    @Test
    void unreadableClassFilesAreListedAsUncovered() {
        SegmentBuilder b = new SegmentBuilder();
        ClassRecord r = new ClassRecord();
        r.entryPath = "a/Foo.class";
        r.internalName = "a/Foo";
        r.kind = SymbolKind.CLASS;
        r.words = new String[]{"foo", "bar"};
        b.addClass(r);
        ClassRecord inner = new ClassRecord();
        inner.entryPath = "a/Foo$1.class";
        inner.internalName = "a/Foo$1";
        inner.kind = SymbolKind.CLASS;
        inner.words = new String[]{"baz"};
        b.addClass(inner);
        b.addUncovered("a/Broken.class");
        ResourceRecord res = ResourceRecord.of("a/Foo$bar.properties", "baz.limit=bar".getBytes());
        res.words = com.javalens.index.text.Words.ofUtf8("baz.limit=bar".getBytes(), UnaryOperator.identity());
        b.addResource(res);
        b.addResource(ResourceRecord.nameOnly("big.xml")); // content not read: the caller checks it
        b.addUncovered("big.xml");
        Segment s = b.build("t.jar", 1);
        assertThat(s.words().candidates(List.<String[]>of(new String[]{"limit"})).units())
                .containsExactly("a/Foo$bar.properties"); // a resource is its own unit, even with a '$'
        assertThat(s.words().candidates(List.<String[]>of(new String[]{"bar", "baz"})).units())
                .containsExactlyInAnyOrder("a/Foo.class", "a/Foo$bar.properties");
        WordIndex.Candidates c = s.words().candidates(List.<String[]>of(new String[]{"bar", "baz"}));
        assertThat(c.units()).containsExactlyInAnyOrder("a/Foo.class", "a/Foo$bar.properties"); // Foo's words spread over Foo and Foo$1
        assertThat(c.uncovered()).containsExactlyInAnyOrder("a/Broken.class", "big.xml");
        Segment compact = SegmentIO.compact(s);
        assertThat(compact.words().candidates(List.<String[]>of(new String[]{"ba"})).units())
                .containsExactlyInAnyOrder("a/Foo.class", "a/Foo$bar.properties");
    }

    private static String unitOf(String path, Set<String> classFiles) {
        int slash = path.lastIndexOf('/');
        String name = path.substring(slash + 1);
        int d = name.indexOf('$');
        if (d > 0) {
            String outer = path.substring(0, slash + 1) + name.substring(0, d) + ".class";
            if (classFiles.contains(outer)) {
                return outer;
            }
        }
        return path;
    }

    private static String describe(List<String[]> q) {
        StringBuilder sb = new StringBuilder();
        for (String[] b : q) {
            sb.append(String.join("+", b)).append(" | ");
        }
        return sb.toString();
    }
}

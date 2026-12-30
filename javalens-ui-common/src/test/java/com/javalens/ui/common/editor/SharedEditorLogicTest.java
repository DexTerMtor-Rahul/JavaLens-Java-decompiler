package com.javalens.ui.common.editor;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.Entry;
import com.javalens.core.JavaLens;
import com.javalens.core.JavaLensHome;
import com.javalens.core.Settings;
import com.javalens.core.SourceDocument;
import com.javalens.core.nav.Target;
import com.javalens.index.Sym;
import com.javalens.index.WorkspaceIndex;
import com.javalens.testkit.SampleArchives;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** What both desktop UIs ask about an open class or file. */
class SharedEditorLogicTest {
    @TempDir
    static Path tmp;
    static JavaLens lens;
    static Archive log;

    @BeforeAll
    static void open() throws Exception {
        lens = new JavaLens(new JavaLensHome(tmp.resolve("home")), false);
        lens.workspace().open(SampleArchives.writeOrderServiceEar(tmp.resolve("order-service.ear"))).get(60, TimeUnit.SECONDS);
        Path trace = tmp.resolve("server.log");
        Files.writeString(trace, "java.lang.IllegalStateException: x\n\tat " + name(service()) + ".placeOrder(OrderService.java:12)\n\tat java.lang.Thread.run(Thread.java:1)\n");
        log = lens.workspace().open(trace).get(60, TimeUnit.SECONDS);
        for (int i = 0; i < 200 && lens.workspace().isIndexing(); i++) {
            Thread.sleep(50);
        }
    }

    @AfterAll
    static void close() {
        lens.close();
    }

    private static WorkspaceIndex index() {
        return lens.workspace().index();
    }

    private static Entry entry(String end) {
        return index().archives().stream().flatMap(a -> a.archive().allEntries().stream()).filter(e -> e.path().endsWith(end)).findFirst().orElseThrow();
    }

    private static Entry service() {
        for (int i = 0; i < 200 && (lens.workspace().isIndexing() || index().classCount() == 0); i++) {
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }
        return entry("/OrderService.class");
    }

    private static String name(Entry e) {
        return e.archive().internalNameOf(e).replace('/', '.');
    }

    private static SourceDocument decompiled(Entry e) throws Exception {
        return lens.sources().decompile(e, lens.settings().engine);
    }

    @Test
    void aFileIsFoundAgainByItsKeyAlsoInANestedArchive() throws Exception {
        Entry e = service();
        String key = EntryKey.of(e);
        assertThat(key).contains(".war!/").endsWith("/OrderService.class");
        assertThat(EntryKey.find(lens.workspace().roots(), key)).isSameAs(e);
        assertThat(EntryKey.find(lens.workspace().roots(), key + "x")).isNull();
        assertThat(EntryKey.find(List.of(), key)).isNull();
        assertThat(EntryKey.archiveName(key)).isEqualTo("order-service.ear");
    }

    @Test
    void theOutlineNestsFiltersAndSorts() throws Exception {
        Members m = Members.find(index(), decompiled(service()));
        List<Outline.Node> all = Outline.of(m, Outline.Options.ALL);
        assertThat(all).hasSize(1);
        assertThat(count(all)).isEqualTo(m.lines().size());
        List<Outline.Node> found = Outline.of(m, new Outline.Options("placeorder", false, true));
        assertThat(found).hasSize(1);
        assertThat(found.get(0).match()).as("the class is there only for what is in it").isFalse();
        assertThat(found.get(0).children()).isNotEmpty().allMatch(n -> n.match() && n.sym().name().equals("placeOrder"));
        List<Outline.Node> noFields = Outline.of(m, new Outline.Options("", true, false)).get(0).children();
        assertThat(noFields).extracting(n -> n.sym().kind().name()).doesNotContain("FIELD");
        assertThat(noFields).filteredOn(n -> !n.sym().kind().isType()).extracting(n -> n.sym().name().toLowerCase(java.util.Locale.ROOT)).isSorted();
        assertThat(Outline.of(m, new Outline.Options("no such thing", false, true))).isEmpty();
    }

    private static int count(List<Outline.Node> nodes) {
        return nodes.stream().mapToInt(n -> 1 + count(n.children())).sum();
    }

    @Test
    void everyMemberIsOnItsLine() throws Exception {
        SourceDocument d = decompiled(service());
        Members m = Members.find(index(), d);
        assertThat(m.lines()).hasSizeGreaterThan(2);
        for (Members.Line l : m.lines()) {
            assertThat(d.lines()[l.line() - 1]).contains(Symbols.nameInText(Target.of(l.sym())));
        }
        Members.Line method = m.lines().stream().filter(l -> l.sym().name().equals("placeOrder")).findFirst().orElseThrow();
        assertThat(m.at(method.line()).sym()).isEqualTo(method.sym());
        assertThat(m.at(method.line() + 1).sym()).isEqualTo(method.sym());
        assertThat(m.declared(method.line(), "placeOrder")).isEqualTo(method.sym());
        assertThat(m.declared(method.line(), "other")).isNull();
        assertThat(Symbols.shortName(method.sym())).isEqualTo("placeOrder()");
        assertThat(Symbols.reference(method.sym())).isEqualTo(name(service()) + "#placeOrder");
        assertThat(ClassFacts.line(d)).startsWith("Decompiled by ").contains("class file v").contains("Java ");
    }

    @Test
    void aStackFrameLeadsToItsLine() throws Exception {
        Entry e = log.allEntries().stream().filter(x -> !x.isDirectory()).findFirst().orElseThrow();
        String text = new String(e.open().readAll(), StandardCharsets.UTF_8);
        TextLinks links = TextLinks.find(lens, e, text);
        assertThat(links.all()).as("the frame in the JDK is no link").hasSize(1);
        TextLinks.Link l = links.at(text.indexOf("placeOrder"));
        assertThat(l.goal()).isEqualTo(new TextLinks.ToLine(name(service()).replace('.', '/'), 12));
        assertThat(links.at(0)).isNull();
        assertThat(links.at(text.length())).isNull();
    }

    @Test
    void namesInDescriptorsLeadToClasses() throws Exception {
        for (String file : List.of("web.xml", "MANIFEST.MF")) {
            Entry e = entry(file);
            TextLinks links = TextLinks.find(lens, e, new String(e.open().readAll(), StandardCharsets.UTF_8));
            assertThat(links.all()).allMatch(l -> l.end() > l.start() && l.goal() != null);
        }
        Entry xml = entry("web.xml");
        assertThat(TextLinks.find(lens, xml, new String(xml.open().readAll(), StandardCharsets.UTF_8)).all()).isNotEmpty();
    }

    @Test
    void instructionsNameMembersAndClasses() {
        Sym method = index().members(index().findType(name(service()).replace('.', '/')).orElseThrow()).stream()
                .filter(m -> m.name().equals("placeOrder")).findFirst().orElseThrow();
        assertThat(Symbols.inInstruction(index(), "    INVOKEVIRTUAL " + method.owner() + ".placeOrder " + method.desc())).contains(method);
        assertThat(Symbols.inInstruction(index(), "    NEW " + method.owner())).map(Sym::owner).contains(method.owner());
        assertThat(Symbols.inInstruction(index(), "    RETURN")).isEmpty();
    }

    @Test
    void aSourceFileKnowsItsClass() {
        assertThat(JavaSource.internalNameOf("src/com/acme/A.java", "/* package x.y; */\n// package z;\npackage com.acme;\nclass A {}")).isEqualTo("com/acme/A");
        assertThat(JavaSource.internalNameOf("A.java", "class A {}")).isEqualTo("A");
    }

    @Test
    void settingsAreKeptWithinBounds() {
        Settings s = new Settings();
        s.stickyMaxLines = 40;
        s.hoverDelayMs = 1;
        s.lineNumbers = "nonsense";
        EditorPrefs p = EditorPrefs.of(s);
        assertThat(p.stickyMaxLines()).isEqualTo(6);
        assertThat(p.hoverDelayMs()).isEqualTo(150);
        assertThat(p.showOriginal() && p.showDecompiled()).isTrue();
        assertThat(EditorPrefs.nextLineNumberMode(EditorPrefs.nextLineNumberMode(EditorPrefs.nextLineNumberMode("both")))).isEqualTo("both");
    }

    @Test
    void theBarSaysInWordsWhyAnotherEngineWasUsed() {
        assertThat(ClassFacts.reasons(List.of("Vineflower timed out after 5000 ms", "CFR timed out after 5000 ms")))
                .isEqualTo("Vineflower and CFR took longer than 5 s");
        assertThat(ClassFacts.reasons(List.of("Vineflower timed out after 1500 ms", "CFR is still busy with other large classes")))
                .isEqualTo("Vineflower took longer than 1.5 s and CFR is still busy with other large classes");
        assertThat(ClassFacts.reasons(List.of("Vineflower failed: IllegalStateException – no output")))
                .isEqualTo("Vineflower failed: IllegalStateException – no output");
    }

    @Test
    void hintsOverMethodsCountUsagesAndNameWhatIsOverridden() throws Exception {
        SourceDocument d = lens.sources().decompile(service(), lens.settings().engine);
        Members members = Members.find(index(), d);
        List<UsageHints.Hint> hints = UsageHints.find(index(), d, members, () -> false);
        assertThat(hints).hasSize((int) members.lines().stream().filter(l -> l.sym().kind().isMethod()).count());
        assertThat(hints).extracting(UsageHints.Hint::line).isSorted();
        assertThat(hints).filteredOn(h -> h.sym().name().equals("placeOrder")).singleElement().satisfies(h -> {
            assertThat(h.text()).startsWith("4 usages").endsWith(" · " + d.engineName());
            assertThat(d.lines()[h.line() - 1]).containsAnyOf("placeOrder(", "@");
        });
        assertThat(UsageHints.find(index(), d, members, () -> true)).isEmpty();
    }

    @Test
    void aPlaceIsFoundAgainWhenItsLineHasMoved() {
        String[] lines = {"a", "  call(x);", "b", "c", "call(x);", "d"};
        assertThat(new Place.Text(4, "call(x);", 0, 4).find(lines.length, i -> lines[i])).as("the nearest").isEqualTo(5);
        assertThat(new Place.Text(3, "call(x);", 0, 4).find(lines.length, i -> lines[i])).isEqualTo(2);
        assertThat(new Place.Text(3, "gone", 0, 4).find(lines.length, i -> lines[i])).isEqualTo(3);
        assertThat(new Place.Text(99, "gone", 0, 4).find(lines.length, i -> lines[i])).isEqualTo(6);
        assertThat(new Place.Text(2, "  ", 0, 0).find(lines.length, i -> lines[i])).isEqualTo(2);
    }
}

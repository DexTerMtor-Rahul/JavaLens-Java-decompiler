package com.javalens.core;

import com.javalens.index.query.SearchOptions;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.Entry;
import com.javalens.core.nav.DeclarationFinder;
import com.javalens.core.nav.Target;
import com.javalens.index.RefKind;
import com.javalens.index.Sym;
import com.javalens.index.SymbolKind;
import com.javalens.index.Usage;
import com.javalens.index.WorkspaceIndex;
import com.javalens.testkit.SampleArchives;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipFile;

import static org.assertj.core.api.Assertions.assertThat;

class CoreFlowTest {

    @TempDir
    static Path tmp;
    static JavaLens lens;
    static Archive ear;
    static Archive war;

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
        war = ear.openNested(ear.find("order-web.war").orElseThrow());
    }

    @AfterAll
    static void close() {
        lens.close();
    }

    private static SourceDocument doc(String internal) throws Exception {
        Entry e = war.findClass(internal).orElseThrow();
        return lens.sources().decompile(e, "vineflower");
    }

    @Test
    void decompilesWithEngineMetadata() throws Exception {
        SourceDocument d = doc("com/acme/order/service/OrderService");
        assertThat(d.engineId()).isEqualTo("vineflower");
        assertThat(d.javaRelease()).isEqualTo(21);
        assertThat(d.text()).contains("public Order placeOrder(OrderRequest request)");
        assertThat(d.failures()).isEmpty();
    }

    @Test
    void innerClassesOpenTheirOuterClass() throws Exception {
        Entry outer = war.findClass("com/acme/order/batch/BatchImportJob").orElseThrow();
        assertThat(lens.sources().outerEntry(outer)).isSameAs(outer);
    }

    @Test
    void resolvesTypesMembersAndFieldsInDecompiledText() throws Exception {
        SourceDocument d = doc("com/acme/order/service/OrderService");
        String t = d.text();
        // Type from an import in another archive (order-model jar)
        List<Target> order = lens.resolver().resolve(d, t.indexOf("Order placeOrder") + 1);
        assertThat(order).singleElement().satisfies(x -> assertThat(x.internalName()).isEqualTo("com/acme/order/model/Order"));
        // Method on a field's type: pricing.priceOf(...)
        int priceOf = t.indexOf("priceOf");
        List<Target> m = lens.resolver().resolve(d, priceOf + 2);
        assertThat(m).singleElement().satisfies(x -> {
            assertThat(x.internalName()).isEqualTo("com/acme/order/service/PricingEngine");
            assertThat(x.memberName()).isEqualTo("priceOf");
        });
        // Interface method via field type: repository.save(...)
        List<Target> save = lens.resolver().resolve(d, t.indexOf("save(") + 1);
        assertThat(save).singleElement().satisfies(x -> assertThat(x.internalName()).isEqualTo("com/acme/order/service/OrderRepository"));
        // Unqualified call in the same class: validate(request)
        List<Target> v = lens.resolver().resolve(d, t.indexOf("validate(request)") + 1);
        assertThat(v).singleElement().satisfies(x -> assertThat(x.memberName()).isEqualTo("validate"));
        // JDK type
        List<Target> bd = lens.resolver().resolve(d, t.indexOf("BigDecimal total") + 2);
        assertThat(bd).singleElement().satisfies(x -> assertThat(x.internalName()).isEqualTo("java/math/BigDecimal"));
        // A variable (parameter) goes to its class, not to same-named fields elsewhere
        List<Target> var = lens.resolver().resolve(d, t.indexOf("validate(request)") + "validate(".length() + 1);
        assertThat(var).singleElement().satisfies(x -> {
            assertThat(x.internalName()).isEqualTo("com/acme/order/model/OrderRequest");
            assertThat(x.isType()).isTrue();
        });
        // A field goes to its class
        List<Target> field = lens.resolver().resolve(d, t.indexOf("pricing.priceOf") + 1);
        assertThat(field).singleElement().satisfies(x -> assertThat(x.internalName()).isEqualTo("com/acme/order/service/PricingEngine"));
        // Chained call: request.items().isEmpty() resolves isEmpty on java/util/List
        List<Target> chain = lens.resolver().resolve(d, t.indexOf("isEmpty") + 1);
        assertThat(chain).singleElement().satisfies(x -> assertThat(x.internalName()).isEqualTo("java/util/List"));
        // Keywords resolve to nothing
        assertThat(lens.resolver().resolve(d, t.indexOf("public") + 1)).isEmpty();
    }

    @Test
    void findUsagesTargetsTheFieldOrTheVariablesType() throws Exception {
        SourceDocument d = doc("com/acme/order/service/OrderService");
        String t = d.text();
        // A field gives the field itself (Ctrl+Click goes to its class instead).
        var field = lens.resolver().usageTarget(d, t.indexOf("pricing.priceOf") + 1);
        assertThat(field).isNotNull();
        assertThat(field.sym().kind()).isEqualTo(com.javalens.index.SymbolKind.FIELD);
        assertThat(field.sym().jvmName()).isEqualTo("pricing");
        assertThat(field.note()).isNull();
        // A parameter gives its type, and says so.
        var param = lens.resolver().usageTarget(d, t.indexOf("validate(request)") + "validate(".length() + 1);
        assertThat(param).isNotNull();
        assertThat(param.sym().owner()).isEqualTo("com/acme/order/model/OrderRequest");
        assertThat(param.note()).isEqualTo("type of local variable request");
        // A call gives the method.
        var call = lens.resolver().usageTarget(d, t.indexOf("priceOf") + 2);
        assertThat(call).isNotNull();
        assertThat(call.sym().jvmName()).isEqualTo("priceOf");
        assertThat(call.sym().kind().isMethod()).isTrue();
        // Keywords, strings and comments give nothing.
        assertThat(lens.resolver().usageTarget(d, t.indexOf("public") + 1)).isNull();
    }

    @Test
    void findsDeclarationLines() throws Exception {
        SourceDocument d = doc("com/acme/order/service/OrderService");
        Sym m = lens.workspace().index().findMember("com/acme/order/service/OrderService", "placeOrder", null).orElseThrow();
        int line = DeclarationFinder.find(d, m.owner(), m.jvmName(), m.desc(), m.line());
        assertThat(d.lines()[line - 1]).contains("public Order placeOrder(");
        int ctor = DeclarationFinder.find(d, m.owner(), "<init>", "(Lcom/acme/order/service/OrderRepository;Lcom/acme/order/service/PricingEngine;)V", 0);
        assertThat(d.lines()[ctor - 1]).contains("public OrderService(");
        int type = DeclarationFinder.find(d, m.owner(), null, null, 0);
        assertThat(d.lines()[type - 1]).contains("class OrderService");
        int field = DeclarationFinder.find(d, m.owner(), "pricing", "Lcom/acme/order/service/PricingEngine;", 0);
        assertThat(d.lines()[field - 1]).contains("private final PricingEngine pricing;");
    }

    @Test
    void usageSnippetsComeFromDecompiledLines() {
        Sym m = lens.workspace().index().findMember("com/acme/order/service/OrderService", "placeOrder", null).orElseThrow();
        List<UsageService.UsageLine> lines = lens.usages().usages(m, () -> false).stream()
                .map(lens.usages()::withSnippet).toList();
        assertThat(lines).hasSize(4);
        assertThat(lines).allMatch(l -> l.snippet().contains("placeOrder"));
    }

    @Test
    void whatIsUsedInADeclarationShowsTheDeclaration() {
        WorkspaceIndex index = lens.workspace().index();
        int fields = 0;
        int seen = 0;
        for (String type : List.of("com/acme/order/service/OrderRepository", "com/acme/order/model/Order", "com/acme/order/model/OrderRequest",
                "com/acme/order/service/OrderService", "org/springframework/transaction/annotation/Transactional")) {
            for (Usage u : index.findType(type).map(t -> lens.usages().usages(t, () -> false)).orElse(List.of())) {
                if (u.kind() == null || u.kind() == RefKind.TYPE_REF || u.kind() == RefKind.ANNOTATION) {
                    UsageService.UsageLine l = lens.usages().withSnippet(u);
                    // The parameter of a lambda has a type in the class file that the source doesn't write: then it is the method.
                    boolean lambda = u.from().owner().endsWith("BatchImportJob") && u.from().name().equals("run");
                    assertThat(l.snippet()).as(u.from().owner() + "." + u.from().name()).contains(lambda ? "void run()" : type.substring(type.lastIndexOf('/') + 1));
                    assertThat(l.outputLine()).isPositive();
                    fields += u.from().kind() == SymbolKind.FIELD ? 1 : 0;
                    seen++;
                }
            }
        }
        assertThat(fields).as("a field without a line in the class file").isPositive();
        assertThat(seen).isGreaterThan(5);
    }

    @Test
    void exportsGradleProjectAsZip() throws Exception {
        Path zip = tmp.resolve("export.zip");
        ExportService.Report r = lens.export().exportArchive(war, zip, ExportService.Layout.GRADLE,
                ExportService.Progress.NONE, () -> false);
        assertThat(r.failures()).isZero();
        try (ZipFile z = new ZipFile(zip.toFile())) {
            assertThat(z.getEntry("src/main/java/com/acme/order/service/OrderService.java")).isNotNull();
            assertThat(z.getEntry("src/main/resources/application.properties")).isNotNull();
            assertThat(z.getEntry("src/main/webapp/WEB-INF/web.xml")).isNotNull();
            assertThat(z.getEntry("libs/order-model-2.4.0.jar")).isNotNull();
            assertThat(z.getEntry("build.gradle.kts")).isNotNull();
        }
        assertThat(Files.size(zip)).isGreaterThan(1000);
    }

    @Test
    void savesOnePackageWithOriginalLineCommentsAndAHeader() throws Exception {
        Path dir = tmp.resolve("pkg-export");
        Entry pkg = war.find("WEB-INF/classes/com/acme/order/service").orElseThrow();
        ExportService.Report r = lens.export().exportArchive(war, dir, ExportService.Layout.SOURCES_ONLY, pkg,
                new ExportService.SourceOptions(true, true), ExportService.Progress.NONE, () -> false);
        assertThat(r.failures()).isZero();
        Path src = dir.resolve("com/acme/order/service/OrderService.java");
        assertThat(src).exists();
        assertThat(dir.resolve("com/acme/order/api")).doesNotExist(); // only the chosen package
        String text = Files.readString(src);
        assertThat(text).startsWith("/*\n * Decompiled with JavaLens using ");
        assertThat(text).contains(" * Location: ").contains("order-web.war!/WEB-INF/classes/com/acme/order/service/OrderService.class");
        assertThat(text).containsPattern("/\\* +22 \\*/ ");   // placeOrder's line, as in stack traces
        assertThat(ExportService.format(doc("com/acme/order/service/OrderService"), ExportService.SourceOptions.PLAIN))
                .doesNotContain("/* 22 */");
    }

    @Test
    void realignPutsCodeOnItsOriginalLines() throws Exception {
        SourceDocument plain = doc("com/acme/order/service/OrderService");
        SourceDocument aligned = SourceService.realigned(plain);
        int out = aligned.lineMap().outputLineOf(22);
        assertThat(out).isEqualTo(22);
        assertThat(aligned.text().split("\n", -1)[21]).isEqualTo(plain.text().split("\n", -1)[plain.lineMap().outputLineOf(22) - 1]);
    }

    @Test
    void stackTracesAndInstructionSearch() {
        String trace = """
                java.lang.IllegalArgumentException: Order has no items
                    at com.acme.order.service.OrderService.validate(OrderService.java:30)
                    at com.acme.order.service.OrderService.placeOrder(OrderService.java:22)
                    at app//com.acme.order.batch.BatchImportJob.lambda$run$0(BatchImportJob.java:14)
                """;
        List<StackTraces.Frame> frames = StackTraces.parse(trace);
        assertThat(frames).extracting(StackTraces.Frame::line).containsExactly(30, 22, 14);
        assertThat(frames.get(2).className()).isEqualTo("com.acme.order.batch.BatchImportJob");

        List<InstructionSearch.Hit> hits = InstructionSearch.search(lens.workspace().index().archives(),
                "INVOKEVIRTUAL com.acme.order.service.OrderService.placeOrder", true, 50, () -> false);
        assertThat(hits).extracting(InstructionSearch.Hit::owner).contains("com/acme/order/api/OrderController",
                "com/acme/order/ejb/OrderFacadeBean");

        // Hits come in the order of the archives, only as many as asked for, and from the folder asked for.
        List<InstructionSearch.Hit> all = InstructionSearch.search(lens.workspace().index().archives(), "INVOKE", true, 100_000, () -> false);
        List<InstructionSearch.Hit> some = new java.util.ArrayList<>();
        List<Integer> progress = new java.util.ArrayList<>();
        InstructionSearch.Summary cut = InstructionSearch.search(lens.workspace().index().archives(), "INVOKE", new SearchOptions(20, true), () -> false,
                new InstructionSearch.Sink<>() {
                    @Override
                    public void hits(List<InstructionSearch.Hit> h) {
                        some.addAll(h);
                    }

                    @Override
                    public void progress(int done, int total) {
                        progress.add(done);
                    }
                });
        assertThat(some).isEqualTo(all.subList(0, 20));
        assertThat(cut.truncated()).isTrue();
        assertThat(progress).isNotEmpty();
        var war = lens.workspace().index().archives().stream().filter(a -> a.name().equals("order-web.war")).findFirst().orElseThrow().archive();
        var folder = new SearchOptions(1000, true, war, List.of("WEB-INF/classes/com/acme/order/api/"));
        List<InstructionSearch.Hit> inFolder = new java.util.ArrayList<>();
        InstructionSearch.search(lens.workspace().index().archives(), "INVOKE", folder, () -> false, inFolder::addAll);
        assertThat(inFolder).isNotEmpty().allMatch(h -> h.entryPath().startsWith("WEB-INF/classes/com/acme/order/api/"));

        // A rule finds the same as a search for the instruction, and each rule has its own limit.
        String call = "com.acme.order.service.OrderService.placeOrder";
        var rules = java.util.Map.of("orders", call, "nothing", "com.acme.Missing.call");
        var found = InstructionSearch.scanRules(lens.workspace().index().archives(), rules, true, 500, () -> false);
        assertThat(found.get("orders")).isEqualTo(InstructionSearch.search(lens.workspace().index().archives(), call, true, 500, () -> false));
        assertThat(found.get("nothing")).isEmpty();
        assertThat(InstructionSearch.scanRules(lens.workspace().index().archives(), rules, true, 1, () -> false).get("orders")).hasSize(1);
        assertThat(InstructionSearch.scanRules(lens.workspace().index().archives(), rules, new SearchOptions(5, true), () -> true, f -> { }).cancelled()).isTrue();
    }
}

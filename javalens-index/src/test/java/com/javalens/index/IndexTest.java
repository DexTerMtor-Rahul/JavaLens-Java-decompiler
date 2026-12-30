package com.javalens.index;

import com.javalens.api.vfs.Archive;
import com.javalens.index.query.CamelMatcher;
import com.javalens.index.query.Query;
import com.javalens.index.query.SearchHit;
import com.javalens.index.query.SearchOptions;
import com.javalens.index.query.SearchResult;
import com.javalens.testkit.SampleArchives;
import com.javalens.vfs.Vfs;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class IndexTest {

    @TempDir
    static Path tmp;
    static Archive ear;
    static WorkspaceIndex index;
    static IndexCache cache;

    @BeforeAll
    static void build() throws IOException {
        Path file = SampleArchives.writeOrderServiceEar(tmp.resolve("order-service.ear"));
        ear = new Vfs().open(file);
        cache = new IndexCache(tmp.resolve("cache"));
        Indexer indexer = new Indexer(cache, 4);
        index = new WorkspaceIndex(indexer.index(ear, Indexer.Listener.NONE, () -> false));
    }

    @AfterAll
    static void close() throws IOException {
        ear.close();
    }

    @Test
    void indexesEveryNestedArchive() {
        assertThat(index.archives()).extracting(IndexedArchive::name).contains(
                "order-service.ear", "order-web.war", "order-ejb.jar", "order-client-2.4.jar",
                "framework-stubs-6.1.jar", "order-model-2.4.0.jar");
        assertThat(index.classCount()).isGreaterThan(10);
        IndexedArchive lib = index.archives().stream().filter(a -> a.name().equals("framework-stubs-6.1.jar")).findFirst().orElseThrow();
        assertThat(lib.library()).isTrue();
        IndexedArchive war = index.archives().stream().filter(a -> a.name().equals("order-web.war")).findFirst().orElseThrow();
        assertThat(war.library()).isFalse();
    }

    @Test
    void lookingForNestedArchivesCanBeStopped() {
        List<Archive> found = new java.util.ArrayList<>();
        List<String> opened = new java.util.ArrayList<>();
        Indexer.discover(ear, found, (done, total, archive) -> opened.add(archive), () -> !opened.isEmpty());
        assertThat(opened).hasSize(1);
        assertThat(found).as("the outer archive and the one it was busy with").hasSize(2);
    }

    @Test
    void camelCaseQueryFindsMembersClassesAndStrings() {
        SearchResult r = index.search("plcOrd", SearchOptions.DEFAULT);
        List<String> names = r.hits().stream().map(h -> h.sym().kind() + ":" + h.sym().name()).toList();
        assertThat(names).contains("METHOD:placeOrder", "METHOD:placeOrderAsync", "CLASS:PlaceOrderCommand",
                "STRING:placeOrder failed for customer %s");
        // Methods named placeOrder rank above the async variant.
        assertThat(names.indexOf("METHOD:placeOrder")).isLessThan(names.indexOf("METHOD:placeOrderAsync"));
        // Abbreviations also match mid-name, as in the mockup's resource hit.
        assertThat(names).contains("TEXT:order.place-order.timeout=30s");
        assertThat(names).doesNotContain("CONSTRUCTOR:PlaceOrderCommand");
    }

    @Test
    void resourceLinesAreSearchable() {
        SearchResult r = index.search("place-order", SearchOptions.DEFAULT);
        assertThat(r.hits()).anyMatch(h -> h.sym().kind() == SymbolKind.TEXT && h.sym().name().equals("order.place-order.timeout=30s")
                && h.sym().line() == 2);
    }

    @Test
    void prefixAndExactRanking() {
        SearchResult r = index.search("OrderService", SearchOptions.DEFAULT);
        SearchHit top = r.hits().get(0);
        assertThat(top.sym().kind()).isEqualTo(SymbolKind.CLASS);
        assertThat(top.sym().owner()).isEqualTo("com/acme/order/service/OrderService");
        assertThat(top.match()).isEqualTo(SearchHit.MatchKind.EXACT);
    }

    @Test
    void kindFiltersOwnerSplitAndScopes() {
        assertThat(index.search("m:save", SearchOptions.DEFAULT).hits())
                .allMatch(h -> h.sym().kind().isMethod())
                .anyMatch(h -> h.sym().owner().equals("com/acme/order/service/OrderRepository"));
        assertThat(index.search("OrderService.placeOrder", SearchOptions.DEFAULT).hits())
                .first().satisfies(h -> assertThat(h.sym().owner()).isEqualTo("com/acme/order/service/OrderService"));
        assertThat(index.search("placeOrder in:order-ejb.jar", SearchOptions.DEFAULT).hits())
                .isNotEmpty().allMatch(h -> h.sym().archive().name().equals("order-ejb.jar"));
        assertThat(index.search("str:\"Order has no items\"", SearchOptions.DEFAULT).hits())
                .hasSize(1).first().satisfies(h -> assertThat(h.sym().kind()).isEqualTo(SymbolKind.STRING));
        assertThat(index.search("ann:@Transactional", SearchOptions.DEFAULT).hits())
                .extracting(h -> h.sym().name()).containsExactly("placeOrder");
        assertThat(index.search("get*Id", SearchOptions.DEFAULT).hits())
                .extracting(h -> h.sym().name()).contains("getCustomerId");
        assertThat(index.search("/price[A-Z]f/", SearchOptions.DEFAULT).hits())
                .extracting(h -> h.sym().name()).contains("priceOf");
    }

    @Test
    void findUsagesAcrossArchivesIncludingLambdas() {
        Sym placeOrder = index.findMember("com/acme/order/service/OrderService", "placeOrder", null).orElseThrow();
        List<Usage> usages = index.usages(placeOrder, () -> false);
        assertThat(usages).extracting(u -> u.from().owner()).containsExactlyInAnyOrder(
                "com/acme/order/api/OrderController", "com/acme/order/api/OrderController",
                "com/acme/order/batch/BatchImportJob", "com/acme/order/ejb/OrderFacadeBean");
        assertThat(usages).extracting(u -> u.from().archive().name()).containsOnly("order-web.war", "order-ejb.jar");
        assertThat(usages).allMatch(u -> u.line() > 0);
        assertThat(usages).filteredOn(u -> u.from().owner().endsWith("BatchImportJob"))
                .first().satisfies(u -> assertThat(u.from().name()).isEqualTo("run"));
    }

    @Test
    void countingTheUsagesOfAWholeClassAgreesWithAskingMemberByMember() {
        int used = 0;
        for (IndexedArchive ia : index.archives()) {
            for (int i = 0; i < ia.segment().symbolCount(); i++) {
                Sym type = new Sym(ia, i);
                if (type.kind().isType()) {
                    List<Sym> members = index.members(type).stream().filter(m -> m.kind().isMember()).toList();
                    var counts = index.usageCounts(members, () -> false);
                    assertThat(counts).hasSize(members.size());
                    for (Sym m : members) {
                        assertThat(counts.get(m)).as(m.owner() + "." + m.name()).isEqualTo(index.usages(m, () -> false).size());
                        used += counts.get(m) > 0 ? 1 : 0;
                    }
                }
            }
        }
        assertThat(used).isGreaterThan(10);
    }

    @Test
    void typeGraphAndImplementations() {
        assertThat(index.subtypesOf("java/lang/Runnable")).contains("com/acme/order/batch/BatchImportJob");
        assertThat(index.supertypesOf("com/acme/order/model/OrderItem")).anyMatch(s -> s[0].equals("java/lang/Record"));
        Sym type = index.findType("com/acme/order/service/OrderRepository").orElseThrow();
        assertThat(type.kind()).isEqualTo(SymbolKind.INTERFACE);
        assertThat(index.members(type)).extracting(Sym::name).containsExactly("save", "findById");
        Sym usages = index.findType("com/acme/order/model/Order").orElseThrow();
        assertThat(index.usages(usages, () -> false)).anyMatch(u -> u.kind() == RefKind.NEW
                && u.from().owner().equals("com/acme/order/service/OrderService"));
    }

    @Test
    void scopeLimitsSearchToOneNestedArchiveTree() {
        Archive war = index.archives().stream().filter(a -> a.name().equals("order-web.war")).findFirst().orElseThrow().archive();
        SearchResult all = index.search("plcOrd", SearchOptions.DEFAULT);
        SearchResult scoped = index.search(Query.parse("plcOrd"), new SearchOptions(200, true, war), () -> false);
        assertThat(scoped.hits()).isNotEmpty().allMatch(h -> h.sym().archive().within(war));
        assertThat(scoped.hits().size()).isLessThan(all.hits().size());
        assertThat(index.search(Query.parse("plcOrd"), new SearchOptions(200, true, ear), () -> false).hits())
                .hasSameSizeAs(all.hits());
    }

    @Test
    void scopeCanBeAFolderOfAnArchive() {
        Archive war = archive("order-web.war");
        SearchOptions api = new SearchOptions(1000, true, war, List.of("WEB-INF/classes/com/acme/order/api/"));
        assertThat(index.search(Query.parse("order"), api, () -> false).hits()).isNotEmpty()
                .allMatch(h -> h.sym().archive().archive() == war && h.sym().entryPath().startsWith("WEB-INF/classes/com/acme/order/api/"));
        assertThat(pool("*", true, true, api, com.javalens.index.query.ConstantPoolSearch.Kind.METHOD)).isNotEmpty()
                .allMatch(h -> h.outerClass().startsWith("com/acme/order/api/"));
        assertThat(index.allOfKind(java.util.Set.of(SymbolKind.STRING), api, () -> false).symbols()).isNotEmpty()
                .allMatch(s -> s.entryPath().startsWith("WEB-INF/classes/com/acme/order/api/"));
        // Archives in the folder count as a whole, and whoever picks the libraries gets them.
        SearchOptions libs = new SearchOptions(1000, false, war, List.of("WEB-INF/lib/"));
        assertThat(index.archives().stream().filter(libs::accepts).map(IndexedArchive::name)).contains("framework-stubs-6.1.jar")
                .doesNotContain("order-ejb.jar", "order-service.ear");
        assertThat(libs.accepts(index.forArchive(war).orElseThrow(), "WEB-INF/web.xml")).isFalse();
        SearchOptions one = new SearchOptions(1000, false, archive("framework-stubs-6.1.jar"));
        assertThat(index.archives().stream().filter(one::accepts).map(IndexedArchive::name)).containsExactly("framework-stubs-6.1.jar");
    }

    private static Archive archive(String name) {
        return index.archives().stream().filter(a -> a.name().equals(name)).findFirst().orElseThrow().archive();
    }

    @Test
    void namesCanBeMatchedExactly() {
        assertThat(exact("orderservice", false, true, false, false)).contains("OrderService").allMatch(n -> n.toLowerCase(java.util.Locale.ROOT).matches(".*\\borderservice\\b.*"));
        assertThat(exact("orderservice", true, false, false, false)).isEmpty();
        assertThat(exact("OrderService", true, true, false, false)).containsOnly("OrderService");
        assertThat(exact("^place\\w+r$", true, false, true, false)).containsOnly("placeOrder");
        assertThat(exact("placeOrder | priceOf", true, true, false, true)).containsOnly("placeOrder", "priceOf");
        assertThat(exact("m:in:order-ejb.jar placeOrder", true, true, false, false)).containsOnly("placeOrder");
        assertThat(Query.exact("ref:save", Query.TYPES, new Query.Ways(true, true, true, true)).special()).isEqualTo(Query.Special.REFERENCES);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> exact("(", false, false, true, false)).isInstanceOf(java.util.regex.PatternSyntaxException.class);
        // Counted to the end, although only one is asked for.
        var strings = index.allOfKind(java.util.Set.of(SymbolKind.STRING), new SearchOptions(1, true), () -> false);
        assertThat(strings.symbols()).hasSize(1);
        assertThat(strings.total()).isEqualTo(index.allOfKind(SymbolKind.STRING, 100_000, true).size());
    }

    private static List<String> exact(String text, boolean matchCase, boolean wholeWord, boolean regex, boolean anyWord) {
        return index.search(Query.exact(text, java.util.EnumSet.of(SymbolKind.CLASS, SymbolKind.METHOD), new Query.Ways(matchCase, wholeWord, regex, anyWord)),
                new SearchOptions(1000, true), () -> false).hits().stream().map(h -> h.sym().name()).toList();
    }

    @Test
    void literalQueriesKeepDotsAndWildcards() {
        Query q = Query.literal("order.timeout.ms", Query.DEFAULT_KINDS);
        assertThat(q.text()).isEqualTo("order.timeout.ms");
        assertThat(q.ownerText()).isNull();
        assertThat(q.mode()).isEqualTo(Query.Mode.TEXT);
        assertThat(Query.literal("get*Id in:order-web.war", Query.DEFAULT_KINDS).scopes()).containsExactly("order-web.war");
        assertThat(Query.parse("OrderService.placeOrder").ownerText()).isEqualTo("OrderService");
    }

    @Test
    void refQueryFindsTypeUsages() {
        SearchResult r = index.search("ref:Order", SearchOptions.DEFAULT);
        assertThat(r.hits()).anyMatch(h -> h.match() == SearchHit.MatchKind.REFERENCE
                && h.sym().owner().equals("com/acme/order/service/OrderService"));
    }

    private static List<com.javalens.index.query.ConstantPoolSearch.Hit> pool(String pattern, boolean decl, boolean refs,
                                                                           com.javalens.index.query.ConstantPoolSearch.Kind... kinds) {
        return pool(pattern, decl, refs, SearchOptions.DEFAULT, kinds);
    }

    private static List<com.javalens.index.query.ConstantPoolSearch.Hit> pool(String pattern, boolean decl, boolean refs,
                                                                           SearchOptions opts,
                                                                           com.javalens.index.query.ConstantPoolSearch.Kind... kinds) {
        List<com.javalens.index.query.ConstantPoolSearch.Hit> all = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        com.javalens.index.query.ConstantPoolSearch.run(index, pattern, java.util.EnumSet.copyOf(List.of(kinds)), decl, refs, opts,
                () -> false, (ia, hits) -> all.addAll(hits));
        return all;
    }

    @Test
    void constantPoolSearchFindsDeclarationsAndCallersByName() {
        var m = com.javalens.index.query.ConstantPoolSearch.Kind.METHOD;
        var hits = pool("placeOrder", true, true, m);
        assertThat(hits).anyMatch(h -> h.declaration() && h.outerClass().equals("com/acme/order/service/OrderService"));
        assertThat(hits).anyMatch(h -> !h.declaration() && h.verb().equals("calls")
                && h.outerClass().equals("com/acme/order/batch/BatchImportJob"));
        // Whole-name match: placeOrderAsync is not placeOrder ...
        assertThat(hits).noneMatch(h -> h.name().equals("placeOrderAsync"));
        // ... but the wildcard finds it, and ? matches one character.
        assertThat(pool("place*", true, false, m)).anyMatch(h -> h.name().equals("placeOrderAsync"));
        assertThat(pool("placeOrde?", true, false, m)).anyMatch(h -> h.name().equals("placeOrder"));
        // Declarations only / references only
        assertThat(pool("placeOrder", true, false, m)).allMatch(com.javalens.index.query.ConstantPoolSearch.Hit::declaration);
        assertThat(pool("placeOrder", false, true, m)).noneMatch(com.javalens.index.query.ConstantPoolSearch.Hit::declaration);
        // Owner.member
        assertThat(pool("OrderService.placeOrder", true, true, m)).isNotEmpty()
                .allMatch(h -> h.owner().endsWith("OrderService"));
        assertThat(pool("Nope.placeOrder", true, true, m)).isEmpty();
    }

    @Test
    void constantPoolSearchFindsTypeReferencesConstructorsAndStrings() {
        var type = com.javalens.index.query.ConstantPoolSearch.Kind.TYPE;
        var refs = pool("Order", false, true, type);
        assertThat(refs).anyMatch(h -> h.outerClass().equals("com/acme/order/service/OrderService"));
        assertThat(refs).allMatch(h -> h.owner().endsWith("/Order"));
        // Calling a method on a type references it, as in JD-GUI (the class is in the caller's constant pool).
        assertThat(pool("OrderRepository", false, true, type))
                .anyMatch(h -> h.verb().startsWith("calls ") && h.outerClass().equals("com/acme/order/service/OrderService"));
        assertThat(refs).noneMatch(h -> h.outerClass().equals("com/acme/order/model/Order"));
        assertThat(pool("Order", true, false, type)).anyMatch(h -> h.declaration() && h.owner().equals("com/acme/order/model/Order"));
        assertThat(pool("PlaceOrderCommand", true, false, com.javalens.index.query.ConstantPoolSearch.Kind.CONSTRUCTOR))
                .anyMatch(h -> h.from().kind() == SymbolKind.CONSTRUCTOR);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> pool("x", false, false, type))
                .isInstanceOf(IllegalArgumentException.class); // neither declarations nor references
        assertThat(pool("placeOrder failed*", true, true, com.javalens.index.query.ConstantPoolSearch.Kind.STRING))
                .anyMatch(h -> h.verb().equals("string"));
    }

    @Test
    void stringConstantsMatchWhereverTheTextAppearsInThem() {
        var string = com.javalens.index.query.ConstantPoolSearch.Kind.STRING;
        // "placeOrder failed for customer %s" contains the text: found without wildcards, any case.
        assertThat(pool("FAILED FOR CUSTOMER", true, true, string))
                .anyMatch(h -> h.verb().equals("string") && h.name().startsWith("placeOrder failed"));
        assertThat(pool("customer %s", true, true, string)).isNotEmpty();
        // Names keep whole-name matching: "Order" is not the method placeOrder.
        assertThat(pool("Order", true, false, com.javalens.index.query.ConstantPoolSearch.Kind.METHOD))
                .noneMatch(h -> h.name().equals("placeOrder"));
        // With names and strings both asked for, each kind keeps its own rule.
        var both = pool("failed for", true, true, string, com.javalens.index.query.ConstantPoolSearch.Kind.METHOD);
        assertThat(both).isNotEmpty().allMatch(h -> h.kind() == string);
    }

    @Test
    void constantPoolSearchHonoursScope() {
        Archive war = index.archives().stream().filter(a -> a.name().equals("order-web.war")).findFirst().orElseThrow().archive();
        var m = com.javalens.index.query.ConstantPoolSearch.Kind.METHOD;
        var hits = pool("placeOrder", true, true, new SearchOptions(1000, true, war), m);
        assertThat(hits).isNotEmpty().allMatch(h -> h.from().archive().within(war));
    }

    @Test
    void configFilesAreUsagesOfTheClassesTheyName() {
        Sym controller = index.findType("com/acme/order/api/OrderController").orElseThrow();
        List<Usage> us = index.usages(controller, () -> false);
        assertThat(us).anyMatch(u -> u.kind() == RefKind.CONFIG && u.from().entryPath().equals("WEB-INF/web.xml")
                && u.line() == 6 && u.detail().contains("servlet-class"));
        assertThat(us.get(0).kind()).isEqualTo(RefKind.CONFIG); // configuration files come first
        Sym bean = index.findType("com/acme/order/ejb/OrderFacadeBean").orElseThrow();
        assertThat(index.usages(bean, () -> false)).anyMatch(u -> u.kind() == RefKind.CONFIG
                && u.from().entryPath().equals("META-INF/ejb-jar.xml") && u.detail().contains("ejb-class"));
    }

    @Test
    void constantPoolSearchListsConfigFilesAsTypeReferences() {
        var type = com.javalens.index.query.ConstantPoolSearch.Kind.TYPE;
        var hits = pool("*Controller", false, true, type);
        assertThat(hits).anyMatch(h -> h.outerClass() == null && h.from().entryPath().equals("WEB-INF/web.xml")
                && h.verb().equals("named in web.xml (servlet-class)") && h.line() == 6);
        // Only classes that exist: nothing named in config files matches a made-up name.
        assertThat(pool("NoSuchController", false, true, type)).isEmpty();
        // Declarations only: no config hits.
        assertThat(pool("*Controller", true, false, type)).allMatch(h -> h.outerClass() != null);
    }

    @Test
    void configScannerFindsClassesAndFilesInEveryKindOfDescriptor() {
        var spring = com.javalens.index.query.ConfigRefs.scanText("WEB-INF/applicationContext.xml", """
                <beans>
                  <bean id="svc" class="com.acme.OrderService" scope="singleton"/>
                  <jsp:useBean id="x" class = 'com.acme.Bean$Inner'/>
                  <servlet-class>
                     com.acme.web.Front
                  </servlet-class>
                  <welcome-file>index.jsp</welcome-file>
                  <data-class>not.a.Link</data-class>
                  <session-type>Stateless</session-type>
                </beans>
                """);
        assertThat(spring).extracting(t -> t.span().value())
                .containsExactly("com.acme.OrderService", "com.acme.Bean$Inner", "com.acme.web.Front", "index.jsp", "not.a.Link");
        var first = spring.get(0);
        assertThat(first.line()).isEqualTo(2);
        assertThat(first.span().key()).isEqualTo("class");
        assertThat(spring.get(3).span().target()).isEqualTo(com.javalens.index.query.ConfigRefs.Target.FILE);
        String text = "Manifest-Version: 1.0\r\nMain-Class: com.acme.Main\r\nPremain-Class: com.acme.Agent\r\n";
        var mf = com.javalens.index.query.ConfigRefs.scanText("META-INF/MANIFEST.MF", text);
        assertThat(mf).extracting(t -> t.span().value()).containsExactly("com.acme.Main", "com.acme.Agent");
        assertThat(text.substring(mf.get(0).offset(), mf.get(0).offset() + mf.get(0).length())).isEqualTo("com.acme.Main");
        var services = com.javalens.index.query.ConfigRefs.scanText("META-INF/services/java.sql.Driver",
                "# drivers\ncom.acme.jdbc.Driver  # main\n\n");
        assertThat(services).extracting(t -> t.span().value()).containsExactly("com.acme.jdbc.Driver");
        var factories = com.javalens.index.query.ConfigRefs.scanText("META-INF/spring.factories",
                "org.springframework.boot.autoconfigure.EnableAutoConfiguration=\\\n  com.acme.AutoConfig,\\\n  com.acme.Other\n");
        assertThat(factories).extracting(t -> t.span().value())
                .contains("org.springframework.boot.autoconfigure.EnableAutoConfiguration", "com.acme.AutoConfig", "com.acme.Other");
        var props = com.javalens.index.query.ConfigRefs.scanText("app.properties",
                "log.level.com.acme=DEBUG\nhandler=com.acme.Handler\npkg=com.acme.service\n");
        assertThat(props).extracting(t -> t.span().value()).containsExactly("com.acme.Handler");
        assertThat(com.javalens.index.query.ConfigRefs.scanText("readme.txt", "class=\"com.acme.X\"")).isEmpty();
    }

    @Test
    void callees() {
        Sym run = index.findMember("com/acme/order/batch/BatchImportJob", "run", "()V").orElseThrow();
        assertThat(index.callees(run)).anyMatch(u -> u.detail().contains("placeOrder"));
    }

    @Test
    void segmentRoundTripAndCacheHit() throws IOException {
        IndexedArchive war = index.archives().stream().filter(a -> a.name().equals("order-web.war")).findFirst().orElseThrow();
        Path f = tmp.resolve("rt.seg");
        SegmentIO.write(war.segment(), f);
        Segment back = SegmentIO.read(f);
        assertThat(back.symbolCount()).isEqualTo(war.segment().symbolCount());
        assertThat(back.refCount()).isEqualTo(war.segment().refCount());
        assertThat(back.findType("com/acme/order/service/OrderService")).isGreaterThanOrEqualTo(0);
        assertThat(back.trigramNameIds("placeorder").getCardinality())
                .isEqualTo(war.segment().trigramNameIds("placeorder").getCardinality());

        // Re-indexing hits the cache for every archive.
        int[] cached = {0};
        new Indexer(cache, 2).index(ear, new Indexer.Listener() {
            @Override
            public void progress(int done, int total, String current) {
            }

            @Override
            public void archiveIndexed(IndexedArchive archive, boolean fromCache, long millis) {
                if (fromCache) {
                    cached[0]++;
                }
            }
        }, () -> false);
        assertThat(cached[0]).isEqualTo(index.archives().size());
    }

    @Test
    void camelMatcherRules() {
        assertThat(CamelMatcher.match("gUBI", "getUserById")).isNotNull();
        assertThat(CamelMatcher.match("plcOrd", "placeOrder")).isNotNull();
        assertThat(CamelMatcher.match("OS", "OrderService")).containsExactly(0, 5);
        assertThat(CamelMatcher.match("OrdSvc", "OrderService")).isNotNull();
        assertThat(CamelMatcher.match("xyz", "placeOrder")).isNull();
        assertThat(CamelMatcher.match("HTTPS", "HTTPServer")).isNotNull();
        // An upper-case letter after a lower-case one marks a word start in the name.
        assertThat(CamelMatcher.match("seCd", "setCardNumber")).containsExactly(0, 1, 3, 6);
        assertThat(CamelMatcher.match("seCd", "secdx")).isNull();
        assertThat(CamelMatcher.match("INT_PL", "INT_PL_ACCOUNT")).isNotNull();
        assertThat(CamelMatcher.match("ordSvc", "order.place-order.service")).isNotNull();
        // A reused scratch gives the same answers as fresh buffers.
        CamelMatcher.Scratch scratch = new CamelMatcher.Scratch();
        for (String[] c : new String[][]{{"gUBI", "getUserById"}, {"xyz", "placeOrder"}, {"OS", "OrderService"},
                {"plcOrd", "order.place-order.timeout=30s"}, {"AcCrOuReCaTx", "AccCrOutRecCardTxnLongerNameThanTheBuffer"}}) {
            assertThat(CamelMatcher.match(c[0], c[1], scratch)).isEqualTo(CamelMatcher.match(c[0], c[1]));
        }
        assertThat(Query.parse("m:save* in:com.acme.order").scopes()).containsExactly("com.acme.order");
    }
}

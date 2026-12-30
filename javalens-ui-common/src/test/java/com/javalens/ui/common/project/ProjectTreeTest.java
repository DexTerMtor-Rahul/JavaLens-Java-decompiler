package com.javalens.ui.common.project;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.Entry;
import com.javalens.core.JavaLens;
import com.javalens.core.JavaLensHome;
import com.javalens.testkit.SampleArchives;
import com.javalens.ui.common.project.ProjectNode.ArchiveNode;
import com.javalens.ui.common.project.ProjectNode.JdkNode;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** Both layouts of the tree and its filter on a small EAR with a WAR, an EJB module and libraries. */
class ProjectTreeTest {
    @TempDir
    static Path tmp;
    static JavaLens lens;
    static Archive ear;

    private ProjectTree tree;

    @BeforeAll
    static void open() throws Exception {
        Path file = SampleArchives.writeOrderServiceEar(tmp.resolve("order-service.ear"));
        lens = new JavaLens(new JavaLensHome(tmp.resolve("home")), true);
        ear = lens.workspace().open(file).get(30, TimeUnit.SECONDS);
        indexed();
    }

    private static void indexed() throws InterruptedException {
        for (int i = 0; i < 1000 && lens.workspace().isIndexing(); i++) {
            Thread.sleep(20);
        }
        assertThat(lens.workspace().isIndexing()).isFalse();
    }

    @AfterAll
    static void close() {
        lens.close();
    }

    @BeforeEach
    void folders() {
        lens.settings().projectView = "folders";
        tree = new ProjectTree(lens);
    }

    private List<String> below(String... path) throws IOException {
        return tree.children(at(path)).stream().map(this::text).toList();
    }

    private String text(ProjectNode n) {
        String d = tree.detail(n);
        return tree.name(n) + (d.isEmpty() ? "" : " (" + d + ")");
    }

    private ProjectNode at(String... path) throws IOException {
        ProjectNode n = new ArchiveNode(ear);
        for (String name : path) {
            n = tree.children(n).stream().filter(c -> tree.name(c).equals(name)).findFirst().orElseThrow(() -> new AssertionError("no " + name));
        }
        return n;
    }

    // ------------------------------------------------------------------ layouts

    @Test
    void foldersShowWhatIsInTheArchive() throws IOException {
        assertThat(tree.roots()).containsExactly(new ArchiveNode(ear), new JdkNode());
        assertThat(text(new ArchiveNode(ear))).isEqualTo("order-service.ear (EAR · indexed)");
        assertThat(below()).containsExactly("META-INF", "lib", "order-ejb.jar", "order-web.war");
        assertThat(below("order-web.war")).containsExactly("META-INF", "WEB-INF");
        assertThat(below("order-web.war", "WEB-INF")).containsExactly("classes", "lib", "web.xml");
        assertThat(below("order-web.war", "WEB-INF", "classes")).containsExactly("com.acme.order", "application.properties");
        assertThat(below("order-web.war", "WEB-INF", "classes", "com.acme.order")).containsExactly("api", "batch", "service");
        assertThat(below("order-web.war", "WEB-INF", "classes", "com.acme.order", "api")).allMatch(n -> n.endsWith(".class"));
    }

    @Test
    void packagesShowWhatIsInTheProgram() throws IOException {
        tree.setPackages(true);
        assertThat(lens.settings().projectView).isEqualTo("packages");
        assertThat(below()).containsExactly("lib (2 JARs)", "META-INF", "order-ejb.jar", "order-web.war");
        assertThat(below("order-web.war")).containsExactly("WEB-INF/classes", "WEB-INF/lib (2 JARs)", "META-INF/MANIFEST.MF", "web.xml");
        assertThat(below("order-web.war", "WEB-INF/classes")).containsExactly("com.acme.order.api", "com.acme.order.batch",
                "com.acme.order.service", "application.properties");
        assertThat(below("order-web.war", "WEB-INF/classes", "com.acme.order.service")).contains("OrderService")
                .noneMatch(n -> n.contains("$") || n.endsWith(".class"));
    }

    @Test
    void onlyArchivesInsideOthersAndTheJdkAreSlow() throws IOException {
        assertThat(tree.isSlow(at("order-web.war"))).isTrue();
        assertThat(tree.isSlow(new JdkNode())).isTrue();
        assertThat(tree.isSlow(new ArchiveNode(ear))).isFalse();
        assertThat(tree.isSlow(at("lib"))).isFalse();
        ProjectNode xml = at("META-INF", "application.xml");
        assertThat(tree.hasChildren(xml)).isFalse();
        assertThat(tree.hasChildren(at("order-ejb.jar"))).isTrue();
        assertThat(tree.children(new JdkNode())).isNotEmpty();
    }

    @Test
    void aModuleSaysWhatItIsFor() throws Exception {
        Path ejb = tmp.resolve("alone-ejb.jar");
        Files.write(ejb, SampleArchives.jar(Map.of(), false, Map.of("META-INF/ejb-jar.xml", "<ejb-jar/>".getBytes(StandardCharsets.UTF_8))));
        Archive a = lens.workspace().open(ejb).get(30, TimeUnit.SECONDS);
        try {
            indexed();
            assertThat(text(new ArchiveNode(a))).isEqualTo("alone-ejb.jar (JAR · EJB module · indexed)");
        } finally {
            lens.workspace().close(a);
        }
    }

    @Test
    void aMultiReleaseJarNamesTheJavaVersions() throws Exception {
        Path jar = tmp.resolve("multi.jar");
        byte[] c = SampleArchives.compile(Map.of("p/A.java", "package p; public class A {}")).get("p/A.class");
        Files.write(jar, SampleArchives.jar(Map.of("p/A.class", c, "META-INF/versions/17/p/A.class", c), false,
                Map.of("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\nMulti-Release: true\r\n\r\n".getBytes(StandardCharsets.UTF_8))));
        Archive a = lens.workspace().open(jar).get(30, TimeUnit.SECONDS);
        try {
            assertThat(tree.detail(new ArchiveNode(a))).startsWith("JAR · multi-release");
            ProjectNode meta = tree.children(new ArchiveNode(a)).get(0);
            ProjectNode versions = tree.children(meta).get(0);
            assertThat(text(versions)).isEqualTo("versions (multi-release)");
            assertThat(tree.children(versions).stream().map(this::text)).containsExactly("Java 17 (used on Java 17+)");
        } finally {
            lens.workspace().close(a);
        }
    }

    // ------------------------------------------------------------------ the way to a file

    @Test
    void aFileIsFoundInBothLayouts() throws IOException {
        for (boolean packages : new boolean[]{false, true}) {
            tree.setPackages(packages);
            Archive war = ear.openNested(ear.find("order-web.war").orElseThrow());
            Archive lib = war.openNested(war.find("WEB-INF/lib/order-model-2.4.0.jar").orElseThrow());
            for (Entry target : List.of(war.find("WEB-INF/classes/com/acme/order/service/OrderService.class").orElseThrow(),
                    war.find("WEB-INF/web.xml").orElseThrow(), ear.find("META-INF/application.xml").orElseThrow(),
                    lib.allEntries().stream().filter(e -> e.name().equals("Order.class")).findFirst().orElseThrow())) {
                List<String> way = new ArrayList<>();
                List<Archive> chain = ProjectTree.chain(target);
                List<ProjectNode> level = tree.roots();
                ProjectNode last = null;
                while (true) {
                    List<ProjectNode> next = level.stream().filter(n -> tree.leadsTo(n, target, chain)).toList();
                    if (next.isEmpty()) {
                        break;
                    }
                    assertThat(next).as("one way to " + target.path()).hasSize(1);
                    last = next.get(0);
                    way.add(tree.name(last));
                    level = tree.children(last);
                }
                assertThat(last).as(packages + " " + way).isInstanceOfSatisfying(ProjectNode.FileNode.class, f -> assertThat(f.entry()).isSameAs(target));
            }
        }
    }

    // ------------------------------------------------------------------ filter

    /** The filtered tree as indented lines, unfolded as far as matches go down. */
    private String filtered(String text) throws IOException {
        ProjectFilter f = ProjectFilter.find(lens, text, tree.packages(), () -> false);
        StringBuilder sb = new StringBuilder();
        for (ProjectNode n : tree.roots()) {
            print(n, f, "", sb);
        }
        return sb.toString();
    }

    private void print(ProjectNode n, ProjectFilter f, String indent, StringBuilder sb) throws IOException {
        if (f.shows(n)) {
            sb.append(indent).append(tree.name(n)).append('\n');
            if (tree.hasChildren(n) && f.leadsDown(n)) {
                for (ProjectNode c : tree.children(n)) {
                    print(c, f, indent + "  ", sb);
                }
            }
        }
    }

    @Test
    void theFilterReachesIntoArchivesInsideArchives() throws IOException {
        assertThat(filtered("orderSERVICE")).isEqualTo("""
                order-service.ear
                  order-web.war
                    WEB-INF
                      classes
                        com.acme.order
                          service
                            OrderService.class
                """);
        tree.setPackages(true);
        assertThat(filtered("orderservice")).isEqualTo("""
                order-service.ear
                  order-web.war
                    WEB-INF/classes
                      com.acme.order.service
                        OrderService
                """);
    }

    @Test
    void aMatchingArchiveOrFolderKeepsItsContent() throws IOException {
        assertThat(filtered("order-ejb")).isEqualTo("order-service.ear\n  order-ejb.jar\n");
        ProjectFilter f = ProjectFilter.find(lens, "order-ejb", false, () -> false);
        assertThat(f.matches()).isEqualTo(1);
        assertThat(tree.children(at("order-ejb.jar"))).isNotEmpty().allMatch(f::shows);
        assertThat(tree.children(at("order-web.war"))).noneMatch(f::shows);
    }

    @Test
    void aDotComparesThePath() throws IOException {
        assertThat(filtered("order.batch")).contains("batch").doesNotContain("service\n");
        assertThat(filtered("WEB-INF/web.xml")).isEqualTo("order-service.ear\n  order-web.war\n    WEB-INF\n      web.xml\n");
    }

    @Test
    void nothingFoundShowsNothing() throws IOException {
        assertThat(filtered("no such name")).isEmpty();
        assertThat(ProjectFilter.find(lens, "o", false, () -> true)).as("stopped").isNull();
        ProjectFilter f = ProjectFilter.find(lens, "ORDER", false, () -> false);
        assertThat(f.positionIn("MyOrder.class")).isEqualTo(2);
        assertThat(f.isCut()).isFalse();
    }

    // ------------------------------------------------------------------ stopping the index

    @Test
    void indexingCanBeStoppedAndContinued() throws Exception {
        Path many = tmp.resolve("many.jar");
        byte[] c = SampleArchives.compile(Map.of("p/A.java", "package p; public class A {}")).get("p/A.class");
        Map<String, byte[]> classes = new java.util.TreeMap<>();
        for (int i = 0; i < 60_000; i++) {
            classes.put("p" + i % 300 + "/A" + i + ".class", c);
        }
        Files.write(many, SampleArchives.jar(classes, true, Map.of()));
        Archive a = lens.workspace().open(many).get(30, TimeUnit.SECONDS);
        try {
            lens.workspace().stopIndexing();
            indexed();
            assertThat(lens.workspace().incompleteRoots()).containsExactly(a);
            assertThat(tree.detail(new ArchiveNode(a))).isEqualTo("JAR · indexed in part");
            assertThat(lens.workspace().index().forArchive(ear)).as("others stay searchable").isPresent();

            lens.workspace().continueIndexing();
            indexed();
            assertThat(lens.workspace().incompleteRoots()).isEmpty();
            assertThat(lens.workspace().index().forArchive(a)).isPresent();
        } finally {
            lens.workspace().close(a);
        }
        assertThat(lens.workspace().incompleteRoots()).isEmpty();
    }
}

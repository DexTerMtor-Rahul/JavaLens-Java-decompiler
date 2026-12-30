package com.javalens.vfs;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.ArchiveFormat;
import com.javalens.api.vfs.Entry;
import com.javalens.api.vfs.EntryKind;
import com.javalens.testkit.SampleArchives;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class VfsTest {

    @TempDir
    static Path tmp;
    static Path ear;
    static Path boot;
    final Vfs vfs = new Vfs();

    @BeforeAll
    static void samples() throws IOException {
        ear = SampleArchives.writeOrderServiceEar(tmp.resolve("order-service.ear"));
        boot = SampleArchives.writeSpringBootJar(tmp.resolve("order-boot.jar"));
    }

    @Test
    void opensEarAndNestedWarAndJarsWithoutTempFiles() throws IOException {
        try (Archive a = vfs.open(ear)) {
            assertThat(a.format()).isEqualTo(ArchiveFormat.EAR);
            Entry warEntry = a.find("order-web.war").orElseThrow();
            assertThat(warEntry.kind()).isEqualTo(EntryKind.ARCHIVE);

            Archive war = a.openNested(warEntry);
            assertThat(war.format()).isEqualTo(ArchiveFormat.WAR);
            assertThat(war.classRoots()).containsExactly("WEB-INF/classes/");
            assertThat(war.parent()).isSameAs(a);
            assertThat(a.openNested(warEntry)).as("cached").isSameAs(war);

            Entry svc = war.findClass("com/acme/order/service/OrderService").orElseThrow();
            byte[] bytes = svc.open().readAll();
            assertThat(ClassNames.internalName(bytes)).isEqualTo("com/acme/order/service/OrderService");
            assertThat(war.internalNameOf(svc)).isEqualTo("com/acme/order/service/OrderService");

            // STORED jar inside a DEFLATED war inside an EAR: depth 2
            Archive lib = war.openNested(war.find("WEB-INF/lib/order-model-2.4.0.jar").orElseThrow());
            assertThat(lib.depth()).isEqualTo(2);
            assertThat(lib.format()).isEqualTo(ArchiveFormat.JAR);
            assertThat(lib.findClass("com/acme/order/model/Order")).isPresent();
            assertThat(lib.location()).endsWith("order-service.ear!/order-web.war!/WEB-INF/lib/order-model-2.4.0.jar");
        }
    }

    @Test
    void detectsByContentNotExtension() throws IOException {
        Path renamed = tmp.resolve("app.bin");
        Files.copy(ear, renamed, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        try (Archive a = vfs.open(renamed)) {
            assertThat(a.format()).isEqualTo(ArchiveFormat.EAR);
        }
        try (Archive b = vfs.open(boot)) {
            assertThat(b.format()).isEqualTo(ArchiveFormat.SPRING_BOOT);
            assertThat(b.findClass("com/acme/order/api/OrderController")).isPresent();
            assertThat(b.find("BOOT-INF/lib/order-model-2.4.0.jar").orElseThrow().kind()).isEqualTo(EntryKind.ARCHIVE);
        }
    }

    @Test
    void contentHashIsStableAcrossOpens() throws IOException {
        long h1;
        try (Archive a = vfs.open(ear)) {
            h1 = a.contentHash();
        }
        try (Archive a = vfs.open(ear)) {
            assertThat(a.contentHash()).isEqualTo(h1);
        }
    }

    @Test
    void readsResourcesAndListsTree() throws IOException {
        try (Archive a = vfs.open(ear)) {
            Archive war = a.openNested(a.find("order-web.war").orElseThrow());
            String props = new String(war.find("WEB-INF/classes/application.properties").orElseThrow().open().readAll(),
                    StandardCharsets.UTF_8);
            assertThat(props).contains("order.place-order.timeout=30s");
            assertThat(war.root().children()).extracting(Entry::name).containsExactly("META-INF", "WEB-INF");
            assertThat(war.allEntries()).anyMatch(e -> e.path().equals("WEB-INF/web.xml"));
        }
    }

    @Test
    void rejectsZipBombs() throws IOException {
        Map<String, byte[]> m = new TreeMap<>();
        m.put("bomb.txt", new byte[64 << 20]); // 64 MB of zeros compresses ~1000:1
        Path bomb = tmp.resolve("bomb.zip");
        Files.write(bomb, SampleArchives.zip(m, n -> false));
        Vfs strict = new Vfs(new VfsLimits(1L << 30, 100, 1 << 20, 8, 1000), Vfs.class.getClassLoader());
        try (Archive a = strict.open(bomb)) {
            Entry e = a.find("bomb.txt").orElseThrow();
            assertThatThrownBy(e::open).isInstanceOf(ZipException.class).hasMessageContaining("zip bomb");
        }
    }

    @Test
    void opensSingleClassFileAtPackagePath() throws IOException {
        Map<String, byte[]> classes = SampleArchives.compile(Map.of("a/b/Outer.java",
                "package a.b; public class Outer { class Inner {} Runnable r = () -> {}; }"));
        Path dir = Files.createDirectories(tmp.resolve("classes"));
        classes.forEach((k, v) -> {
            try {
                Files.write(dir.resolve(k.substring(k.lastIndexOf('/') + 1)), v);
            } catch (IOException ex) {
                throw new RuntimeException(ex);
            }
        });
        try (Archive a = vfs.open(dir.resolve("Outer.class"))) {
            assertThat(a.format()).isEqualTo(ArchiveFormat.CLASS);
            assertThat(a.findClass("a/b/Outer")).isPresent();
            assertThat(a.findClass("a/b/Outer$Inner")).isPresent();
        }
    }

    @Test
    void opensJavaSourceAtItsPackagePath() throws IOException {
        Path src = tmp.resolve("Hello.java");
        Files.writeString(src, "/* package wrong.one; */\n// package nope;\npackage com.acme.app;\n\npublic class Hello {}\n");
        try (Archive a = vfs.open(src)) {
            assertThat(a.format()).isEqualTo(ArchiveFormat.FILE);
            Entry e = a.find("com/acme/app/Hello.java").orElseThrow();
            assertThat(new String(e.open().readAll(), StandardCharsets.UTF_8)).contains("class Hello");
        }
    }

    @Test
    void opensLogsXmlAndEmptyFilesAsSingleFiles() throws IOException {
        Path log = Files.writeString(tmp.resolve("server.log"),
                "java.lang.IllegalStateException: x\n\tat com.acme.Foo.run(Foo.java:42)\n");
        Path xml = Files.writeString(tmp.resolve("web.xml"), "<web-app/>");
        Path empty = Files.write(tmp.resolve("empty.txt"), new byte[0]);
        for (Path p : new Path[]{log, xml, empty}) {
            try (Archive a = vfs.open(p)) {
                assertThat(a.format()).isEqualTo(ArchiveFormat.FILE);
                assertThat(a.find(p.getFileName().toString())).isPresent();
            }
        }
    }

    @Test
    void damagedZipIsStillReportedAsAnError() throws IOException {
        Path bad = tmp.resolve("broken.jar");
        Files.write(bad, new byte[]{'P', 'K', 3, 4, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0});
        assertThatThrownBy(() -> vfs.open(bad)).isInstanceOf(ZipException.class);
    }

    @Test
    void moreJavaArchiveTypesExpandAsNestedArchives() throws IOException {
        Map<String, byte[]> plugin = new TreeMap<>(SampleArchives.compile(Map.of("p/Plugin.java",
                "package p; public class Plugin {}")));
        byte[] hpi = SampleArchives.zip(plugin, n -> false);
        Map<String, byte[]> outer = new TreeMap<>();
        outer.put("plugins/git.hpi", hpi);
        outer.put("deploy/service.sar", hpi);
        outer.put("custom/thing.bar", hpi);
        Path zip = tmp.resolve("bundle.zip");
        Files.write(zip, SampleArchives.zip(outer, n -> false));
        try (Archive a = vfs.open(zip)) {
            assertThat(a.find("plugins/git.hpi").orElseThrow().kind()).isEqualTo(EntryKind.ARCHIVE);
            assertThat(a.find("deploy/service.sar").orElseThrow().kind()).isEqualTo(EntryKind.ARCHIVE);
            assertThat(a.find("custom/thing.bar").orElseThrow().kind()).isEqualTo(EntryKind.RESOURCE);
            Archive nested = a.openNested(a.find("plugins/git.hpi").orElseThrow());
            assertThat(nested.findClass("p/Plugin")).isPresent();
        }
        com.javalens.api.vfs.ArchiveExtensions.setExtra(java.util.List.of(".BAR"));
        try (Archive a = vfs.open(zip)) {
            assertThat(a.find("custom/thing.bar").orElseThrow().kind()).isEqualTo(EntryKind.ARCHIVE);
        } finally {
            com.javalens.api.vfs.ArchiveExtensions.setExtra(java.util.List.of());
        }
    }

    @Test
    void compressedNestedArchivesAreExtractedOnceToTheDiskCache() throws IOException {
        Path cacheDir = tmp.resolve("nested-cache");
        Vfs cached = new Vfs(VfsLimits.DEFAULT, Vfs.class.getClassLoader(), new NestedArchiveCache(cacheDir, 0));
        // order-web.war is DEFLATED inside the EAR: it must come from a cache file, not the heap.
        try (Archive a = cached.open(ear)) {
            Archive war = a.openNested(a.find("order-web.war").orElseThrow());
            assertThat(((ZipArchive) war).heapBytes()).isZero();
            assertThat(war.findClass("com/acme/order/service/OrderService")).isPresent();
            // A STORED jar inside the war is still a slice of the war's file.
            Archive lib = war.openNested(war.find("WEB-INF/lib/order-model-2.4.0.jar").orElseThrow());
            assertThat(lib.findClass("com/acme/order/model/Order")).isPresent();
        }
        long files;
        try (var s = Files.list(cacheDir)) {
            files = s.filter(p -> p.toString().endsWith(".jar")).count();
        }
        // Only the opened, compressed order-web.war: the jar inside it is STORED, so it stays a slice.
        assertThat(files).isEqualTo(1);
        java.nio.file.attribute.FileTime before;
        Path anyFile;
        try (var s = Files.list(cacheDir)) {
            anyFile = s.filter(p -> p.getFileName().toString().startsWith("order-web")).findFirst().orElseThrow();
        }
        before = Files.getLastModifiedTime(anyFile);
        // Reopening reuses the files; deleting the cache folder makes it extract again.
        try (Archive a = cached.open(ear)) {
            Archive war = a.openNested(a.find("order-web.war").orElseThrow());
            assertThat(war.findClass("com/acme/order/api/OrderController")).isPresent();
        }
        assertThat(Files.getLastModifiedTime(anyFile)).isGreaterThanOrEqualTo(before);
        try (var s = Files.walk(cacheDir)) {
            s.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        }
        try (Archive a = cached.open(ear)) {
            Archive war = a.openNested(a.find("order-web.war").orElseThrow());
            assertThat(war.findClass("com/acme/order/service/OrderService")).isPresent();
        }
    }

    @Test
    void opensJdkRuntime() throws IOException {
        Archive jrt = vfs.openCurrentRuntime();
        Entry obj = jrt.findClass("java/lang/Object").orElseThrow();
        assertThat(ClassNames.internalName(obj.open().readAll())).isEqualTo("java/lang/Object");
        assertThat(jrt.internalNameOf(obj)).isEqualTo("java/lang/Object");
    }

    @Test
    void folderScanStopsAtTheConfiguredDepthButTheTreeStillExpands() throws IOException {
        Path root = Files.createDirectories(tmp.resolve("deep"));
        Path d = root;
        for (int i = 1; i <= 6; i++) {
            d = Files.createDirectories(d.resolve("d" + i));
            Files.writeString(d.resolve("f" + i + ".txt"), "level " + i);
        }
        Vfs shallow = new Vfs();
        shallow.setDirectoryDepth(3);
        Archive a = shallow.open(root);
        assertThat(a.allEntries()).extracting(Entry::path)
                .contains("d1/d2/f2.txt", "d1/d2/d3")
                .doesNotContain("d1/d2/d3/f3.txt", "d1/d2/d3/d4/d5/d6/f6.txt");
        Entry e = a.root();
        for (String n : new String[] {"d1", "d2", "d3", "d4", "d5", "d6"}) {
            e = e.children().stream().filter(c -> c.name().equals(n)).findFirst().orElseThrow();
        }
        assertThat(e.children()).extracting(Entry::name).containsExactly("f6.txt");
        assertThat(vfs.open(root).allEntries()).extracting(Entry::path).contains("d1/d2/d3/d4/d5/d6/f6.txt");
    }

    @Test
    void aReadOnAnInterruptedThreadDoesNotCloseTheFileForEveryoneElse() throws Exception {
        Path f = Files.write(tmp.resolve("shared.bin"), "0123456789abcdef".getBytes(StandardCharsets.US_ASCII));
        try (FileByteSource src = FileByteSource.open(f)) {
            com.javalens.api.vfs.ByteSource slice = src.slice(4, 6);
            Throwable[] seen = new Throwable[1];
            byte[] again = new byte[6];
            Thread t = new Thread(() -> {
                Thread.currentThread().interrupt(); // e.g. a decompile cancelled on time-out
                try {
                    slice.read(0, new byte[6], 0, 6);
                } catch (Throwable e) {
                    seen[0] = e;
                }
                Thread.interrupted();
                try {
                    slice.read(0, again, 0, 6); // same thread, same channel slot: reopened
                } catch (Throwable e) {
                    seen[0] = e;
                }
            });
            t.start();
            t.join();
            assertThat(seen[0]).isInstanceOf(java.nio.channels.ClosedByInterruptException.class);
            assertThat(new String(again, StandardCharsets.US_ASCII)).isEqualTo("456789");
            // The shared channel was closed by that interrupt; other readers still get their bytes.
            byte[] b = new byte[6];
            assertThat(slice.read(0, b, 0, 6)).isEqualTo(6);
            assertThat(new String(b, StandardCharsets.US_ASCII)).isEqualTo("456789");
            assertThat(src.readAll()).hasSize(16);
        }
    }
}

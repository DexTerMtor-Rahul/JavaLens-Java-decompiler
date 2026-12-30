package com.javalens.vfs;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.ByteSource;
import com.javalens.testkit.SampleArchives;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Nested archives bigger than the in-memory limit (a 1.5 GB WAR of UI XML inside an EAR, scaled
 * down here): they stream to a file instead of being refused.
 */
class LargeNestedArchiveTest {
    /** In-memory limit for these tests; the nested WAR below is several times bigger. */
    private static final long MEMORY_LIMIT = 64 * 1024;

    @TempDir
    static Path tmp;
    static Path ear;

    @BeforeAll
    static void sample() throws IOException {
        Map<String, byte[]> war = new TreeMap<>();
        SampleArchives.compile(Map.of("com/acme/web/Screen.java", "package com.acme.web; public class Screen {}"))
                .forEach((name, bytes) -> war.put("WEB-INF/classes/" + name, bytes));
        StringBuilder xml = new StringBuilder();
        for (int i = 0; i < 4000; i++) {
            xml.append("<FIELD NAME=\"F").append(i).append("\" TYPE=\"TEXT\"/>\n");
        }
        for (int i = 0; i < 8; i++) {
            war.put("UIXML/ENG/SCREEN" + i + ".xml", xml.toString().getBytes(StandardCharsets.UTF_8));
        }
        // Like FCJNeoWeb.war: entries STORED inside the WAR, the WAR itself DEFLATED inside the EAR.
        byte[] warBytes = SampleArchives.zip(war, n -> true);
        assertThat(warBytes.length).isGreaterThan((int) (4 * MEMORY_LIMIT));
        Map<String, byte[]> earEntries = new TreeMap<>();
        earEntries.put("big.war", warBytes);
        earEntries.put("plain.bin", new byte[(int) (3 * MEMORY_LIMIT)]);
        ear = tmp.resolve("big.ear");
        Files.write(ear, SampleArchives.zip(earEntries, n -> n.equals("plain.bin")));
    }

    private static VfsLimits limits(long maxExtract) {
        return new VfsLimits(MEMORY_LIMIT, maxExtract, 1000, 16L << 20, 8, 100_000);
    }

    @Test
    void bigCompressedNestedArchiveStreamsToTheDiskCache() throws IOException {
        Path cacheDir = tmp.resolve("nested-cache");
        Vfs vfs = new Vfs(limits(1L << 30), Vfs.class.getClassLoader(), cacheDir);
        try (Archive a = vfs.open(ear)) {
            Archive war = a.openNested(a.find("big.war").orElseThrow());
            assertThat(((ZipArchive) war).heapBytes()).isZero();
            assertThat(war.findClass("com/acme/web/Screen")).isPresent();
            assertThat(war.find("UIXML/ENG/SCREEN7.xml")).isPresent();
        }
        try (Stream<Path> s = Files.list(cacheDir)) {
            assertThat(s.filter(p -> p.getFileName().toString().startsWith("big-"))).hasSize(1);
        }
    }

    @Test
    void bigUncompressedWarIsRepackedIntoACompactDeterministicCopy() throws IOException {
        Path cacheDir = tmp.resolve("repack-cache");
        // Entries of the packed copy are DEFLATED, so reading one needs an in-memory limit above its size.
        VfsLimits roomy = new VfsLimits(1L << 20, 1L << 30, 1000, 16L << 20, 8, 100_000);
        Vfs vfs = new Vfs(roomy, Vfs.class.getClassLoader(), new NestedArchiveCache(cacheDir, 0, 0));
        byte[] original;
        try (Archive a = vfs.open(ear)) {
            Archive war = a.openNested(a.find("big.war").orElseThrow());
            assertThat(war.findClass("com/acme/web/Screen")).isPresent();
            original = war.find("UIXML/ENG/SCREEN3.xml").orElseThrow().open().readAll();
        }
        Path packed = only(cacheDir);
        assertThat(packed.getFileName().toString()).startsWith("big-").endsWith(NestedArchiveCache.PACKED_SUFFIX);
        long warSize;
        try (Archive a = vfs.open(ear)) {
            warSize = a.find("big.war").orElseThrow().size();
        }
        assertThat(Files.size(packed)).as("packed size").isLessThan(warSize / 4);
        byte[] first = Files.readAllBytes(packed);

        // Reopening reads the packed copy; the same content comes out.
        try (Archive a = vfs.open(ear)) {
            Archive war = a.openNested(a.find("big.war").orElseThrow());
            assertThat(war.find("UIXML/ENG/SCREEN3.xml").orElseThrow().open().readAll()).isEqualTo(original);
            assertThat(war.allEntries()).hasSizeGreaterThan(8);
        }
        // Trimmed by the cache cleanup and made again: byte for byte the same file.
        Files.delete(packed);
        try (Archive a = vfs.open(ear)) {
            a.openNested(a.find("big.war").orElseThrow());
        }
        assertThat(Files.readAllBytes(only(cacheDir))).isEqualTo(first);
    }

    private static Path only(Path dir) throws IOException {
        try (Stream<Path> s = Files.list(dir)) {
            java.util.List<Path> files = s.toList();
            assertThat(files).as("files in %s", dir).hasSize(1);
            return files.get(0);
        }
    }

    @Test
    void withoutADiskCacheItGoesToAScratchFileDeletedOnClose() throws IOException {
        Vfs vfs = new Vfs(limits(1L << 30), Vfs.class.getClassLoader());
        Set<Path> before = scratchFiles();
        try (Archive a = vfs.open(ear)) {
            Archive war = a.openNested(a.find("big.war").orElseThrow());
            assertThat(war.findClass("com/acme/web/Screen")).isPresent();
            Set<Path> during = scratchFiles();
            during.removeAll(before);
            assertThat(during).as("scratch file while open").hasSize(1);
        }
        Set<Path> after = scratchFiles();
        after.removeAll(before);
        assertThat(after).as("scratch files left after close").isEmpty();
    }

    @Test
    void storedEntriesAreNotLimitedBecauseTheyAreReadInPlace() throws IOException {
        Vfs vfs = new Vfs(limits(1L << 30), Vfs.class.getClassLoader());
        try (Archive a = vfs.open(ear)) {
            ByteSource plain = a.find("plain.bin").orElseThrow().open();
            assertThat(plain.size()).isEqualTo(3 * MEMORY_LIMIT);
        }
    }

    @Test
    void theExtractionLimitStillApplies() throws IOException {
        Vfs vfs = new Vfs(limits(MEMORY_LIMIT * 2), Vfs.class.getClassLoader(), tmp.resolve("strict-cache"));
        try (Archive a = vfs.open(ear)) {
            assertThatThrownBy(() -> a.openNested(a.find("big.war").orElseThrow()))
                    .hasMessageContaining("extraction limit");
        }
    }

    private static Set<Path> scratchFiles() throws IOException {
        Path dir = Path.of(System.getProperty("java.io.tmpdir"));
        try (Stream<Path> s = Files.list(dir)) {
            return new HashSet<>(s.filter(p -> p.getFileName().toString().startsWith("javalens-nested-")).toList());
        }
    }
}

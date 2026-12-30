package com.javalens.core;

import com.javalens.api.vfs.Archive;
import com.javalens.core.ExportService.Contents;
import com.javalens.core.ExportService.Layout;
import com.javalens.core.ExportService.Progress;
import com.javalens.core.ExportService.SourceOptions;
import com.javalens.testkit.SampleArchives;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ExportServiceTest {
    @TempDir
    Path tmp;
    private JavaLens lens;
    private Archive war;

    @BeforeEach
    void open() throws Exception {
        lens = new JavaLens(new JavaLensHome(tmp.resolve("home")), false);
        Archive ear = lens.workspace().open(SampleArchives.writeOrderServiceEar(tmp.resolve("order-service.ear"))).get();
        war = ear.openNested(ear.find("order-web.war").orElseThrow());
    }

    @AfterEach
    void close() {
        lens.close();
    }

    private ExportService.Report export(Path target, List<String> folders, java.util.function.BooleanSupplier stop) throws IOException {
        return lens.export().exportFolders(war, target, Layout.SOURCES_ONLY, folders, SourceOptions.PLAIN, Progress.NONE, stop);
    }

    private static List<String> files(Path dir) throws IOException {
        try (Stream<Path> s = Files.walk(dir)) {
            return s.filter(Files::isRegularFile).map(p -> dir.relativize(p).toString().replace('\\', '/')).sorted().toList();
        }
    }

    @Test
    void aPackageInSeveralFoldersIsWrittenWhole() throws IOException {
        List<String> folders = List.of("WEB-INF/classes/com/acme/order/service/", "WEB-INF/classes/com/acme/order/batch/");
        Contents c = ExportService.contents(war, folders);
        Path out = tmp.resolve("out");
        ExportService.Report r = export(out, folders, () -> false);
        assertThat(r.failures()).isZero();
        assertThat(r.classes()).isEqualTo(c.classes()).isGreaterThan(3);
        assertThat(files(out)).hasSize(c.classes() + c.files()).allMatch(f -> f.startsWith("com/acme/order/service/") || f.startsWith("com/acme/order/batch/"))
                .contains("com/acme/order/service/OrderService.java");
    }

    @Test
    void aStoppedZipLeavesTheOldOneAlone() throws IOException {
        Path zip = tmp.resolve("order-sources.zip");
        Files.writeString(zip, "the one of yesterday");
        AtomicInteger asked = new AtomicInteger();
        assertThatThrownBy(() -> export(zip, List.of(), () -> asked.incrementAndGet() > 3)).isInstanceOf(CancellationException.class);
        assertThat(zip).hasContent("the one of yesterday");
        assertThat(files(tmp)).noneMatch(f -> f.endsWith(".part"));
        export(zip, List.of(), () -> false);
        assertThat(Files.size(zip)).isGreaterThan(1000);
        assertThat(files(tmp)).noneMatch(f -> f.endsWith(".part"));
    }

    @Test
    void aFolderThatCannotBeMadeFailsTheExport() throws IOException {
        Path file = Files.writeString(tmp.resolve("file"), "in the way");
        assertThatThrownBy(() -> export(file.resolve("out"), List.of(), () -> false)).isInstanceOf(IOException.class);
    }
}

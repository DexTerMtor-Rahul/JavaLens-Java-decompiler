package com.javalens.vfs;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.Entry;
import com.javalens.api.vfs.EntryKind;
import com.javalens.testkit.SampleArchives;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

/** {@link Entry#openStream()} inflates only what is read and gives the same bytes as {@link Entry#open()}. */
class LazyStreamTest {

    @TempDir
    Path tmp;

    @Test
    void streamsMatchFullReadsAtEveryDepthAndPartialReadsAreCheap() throws IOException {
        Path ear = SampleArchives.writeOrderServiceEar(tmp.resolve("order-service.ear"));
        try (Archive a = new Vfs().open(ear)) {
            List<Archive> all = new ArrayList<>();
            collect(a, all);
            int checked = 0;
            for (Archive x : all) {
                for (Entry e : x.allEntries()) {
                    if (e.kind() == EntryKind.CLASS || e.kind() == EntryKind.RESOURCE) {
                        byte[] full = e.open().readAll();
                        byte[] streamed;
                        try (InputStream in = e.openStream()) {
                            streamed = in.readAllBytes();
                        }
                        assertThat(streamed).as(e.toString()).isEqualTo(full);
                        try (InputStream in = e.openStream()) {
                            byte[] head = in.readNBytes(10);
                            assertThat(head).isEqualTo(java.util.Arrays.copyOf(full, Math.min(10, full.length)));
                        }
                        checked++;
                    }
                }
            }
            assertThat(checked).isGreaterThan(20);
        }
    }

    @Test
    void readingTheStartOfALargeDeflatedEntryInflatesLittleAndStreamsCanNest() throws IOException {
        Path zip = tmp.resolve("big.zip");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 200_000; i++) {
            sb.append("line ").append(i).append('\n');
        }
        byte[] big = sb.toString().getBytes(StandardCharsets.US_ASCII);
        try (OutputStream os = Files.newOutputStream(zip); ZipOutputStream z = new ZipOutputStream(os)) {
            z.putNextEntry(new ZipEntry("big.txt"));
            z.write(big);
            z.closeEntry();
            z.putNextEntry(new ZipEntry("small.txt"));
            z.write("hello".getBytes(StandardCharsets.US_ASCII));
            z.closeEntry();
        }
        try (Archive a = new Vfs().open(zip)) {
            Entry e = a.find("big.txt").orElseThrow();
            Entry s = a.find("small.txt").orElseThrow();
            for (int round = 0; round < 50; round++) {
                try (InputStream in = e.openStream(); InputStream in2 = s.openStream()) {
                    assertThat(new String(in.readNBytes(7), StandardCharsets.US_ASCII)).isEqualTo("line 0\n");
                    assertThat(new String(in2.readAllBytes(), StandardCharsets.US_ASCII)).isEqualTo("hello");
                    assertThat(in.available()).isEqualTo(big.length - 7);
                }
            }
            try (InputStream in = e.openStream()) {
                assertThat(in.readAllBytes()).isEqualTo(big);
                assertThat(in.read()).isEqualTo(-1);
            }
        }
    }

    private static void collect(Archive a, List<Archive> out) throws IOException {
        out.add(a);
        for (Entry e : a.allEntries()) {
            if (e.kind() == EntryKind.ARCHIVE) {
                collect(a.openNested(e), out);
            }
        }
    }
}

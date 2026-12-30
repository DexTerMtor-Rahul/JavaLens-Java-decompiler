package com.javalens.core;

import com.javalens.index.Segment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;

import static org.assertj.core.api.Assertions.assertThat;

class CacheJanitorTest {

    @TempDir
    Path tmp;

    private static Path file(Path p, int kb, long modified) throws IOException {
        Files.createDirectories(p.getParent());
        Files.write(p, new byte[kb * 1024]);
        Files.setLastModifiedTime(p, FileTime.fromMillis(modified));
        return p;
    }

    @Test
    void trimsLeastRecentlyUsedFirstAndKeepsThisSessionsFiles() throws IOException {
        JavaLensHome home = new JavaLensHome(tmp.resolve("home"));
        long session = System.currentTimeMillis();
        String v = "v" + Segment.FORMAT_VERSION + "-";
        Path oldest = file(home.indexDir().resolve(v + "1.seg"), 100, session - 30_000_000);
        Path old = file(home.nestedDir().resolve("lib-1.jar"), 100, session - 20_000_000);
        Path recent = file(home.decompiledDir().resolve("ab").resolve("abcd.jls"), 100, session - 10_000_000);
        Path current = file(home.indexDir().resolve(v + "2.seg"), 100, session + 1_000);

        CacheJanitor j = new CacheJanitor(home, session);
        assertThat(j.usage().total()).isEqualTo(400 * 1024);

        // Limit 250 KB: removing the two oldest files is enough.
        CacheJanitor.Result r = j.trim(250 * 1024);
        assertThat(r.filesDeleted()).isEqualTo(2);
        assertThat(oldest).doesNotExist();
        assertThat(old).doesNotExist();
        assertThat(recent).exists();
        assertThat(current).exists();

        // Limit 0: everything older than the session goes; the session's own file stays.
        r = j.trim(0);
        assertThat(recent).doesNotExist();
        assertThat(recent.getParent()).as("empty shard folder removed").doesNotExist();
        assertThat(current).exists();
        assertThat(r.filesKept()).isEqualTo(1);

        assertThat(j.clear().filesDeleted()).isEqualTo(1);
        assertThat(j.usage().total()).isZero();
    }

    @Test
    void removesOldFormatsTempFilesAndLegacyFolders() throws IOException {
        JavaLensHome home = new JavaLensHome(tmp.resolve("home"));
        long now = System.currentTimeMillis();
        Path v4 = file(home.indexDir().resolve("v4-abc.seg"), 1, now);
        Path cur = file(home.indexDir().resolve("v" + Segment.FORMAT_VERSION + "-abc.seg"), 1, now);
        Path staleTmp = file(home.nestedDir().resolve("x.jar.tmp123-4"), 1, now - 2 * 3600_000);
        Path freshTmp = file(home.nestedDir().resolve("y.jar.tmp123-5"), 1, now);
        Path legacy = file(home.legacyIndexDir().resolve("v3-old.seg"), 1, now);
        Path legacyDecompiled = file(home.legacyDecompiledDir().resolve("ab").resolve("abcd.jls"), 1, now);

        new CacheJanitor(home, now).removeStale();
        assertThat(v4).doesNotExist();
        assertThat(cur).exists();
        assertThat(staleTmp).doesNotExist();
        assertThat(freshTmp).as("may still be written").exists();
        assertThat(legacy).doesNotExist();
        assertThat(home.legacyIndexDir()).doesNotExist();
        assertThat(legacyDecompiled).doesNotExist();
    }

    @Test
    void neverTreatsTheLiveCacheAsLegacy() throws IOException {
        // Cache root moved to the home itself: home/index is then the live index folder.
        Path root = tmp.resolve("home2");
        JavaLensHome home = new JavaLensHome(root, root);
        Path live = file(home.indexDir().resolve("v" + Segment.FORMAT_VERSION + "-1.seg"), 1, System.currentTimeMillis());
        assertThat(home.indexDir()).isEqualTo(home.legacyIndexDir());
        new CacheJanitor(home, System.currentTimeMillis()).removeStale();
        assertThat(live).exists();
    }
}

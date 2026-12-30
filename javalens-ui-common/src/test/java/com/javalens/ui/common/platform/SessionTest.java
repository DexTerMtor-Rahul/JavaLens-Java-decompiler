package com.javalens.ui.common.platform;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SessionTest {
    @TempDir
    Path dir;

    @Test
    void whatWasOpenCanBeReopened() throws IOException {
        Path jar = Files.writeString(dir.resolve("a b.jar"), "x");
        Path file = dir.resolve("home/session.json");
        Session s = new Session(file);
        assertThat(s.lastArchives()).isEmpty();
        s.setArchives(List.of(jar.toString(), dir.resolve("gone.jar").toString()));
        Session.Window w = new Session.Window();
        w.x = 10.5;
        w.width = 1200;
        w.maximized = false;
        s.setWindow(w);
        s.save();

        Session next = new Session(file);
        assertThat(next.lastArchives()).as("without the one that no longer exists").containsExactly(jar);
        assertThat(next.last().window.x).isEqualTo(10.5);
        assertThat(next.last().window.maximized).isFalse();
        assertThat(dir.resolve("home")).isDirectoryContaining(p -> p.endsWith("session.json")).isDirectoryNotContaining(p -> p.toString().endsWith(".part"));
    }

    @Test
    void closingEverythingKeepsTheArchivesOfBefore() throws IOException {
        Path jar = Files.writeString(dir.resolve("a.jar"), "x");
        Path file = dir.resolve("session.json");
        Session s = new Session(file);
        s.setArchives(List.of(jar.toString()));
        s.setArchives(List.of());
        s.save();
        // A start that opens nothing must not lose them either.
        Session second = new Session(file);
        second.save();
        assertThat(new Session(file).lastArchives()).containsExactly(jar);
    }

    @Test
    void aBrokenFileStartsFresh() throws IOException {
        Path file = Files.writeString(dir.resolve("session.json"), "{\"archives\": [null, \"\", ");
        assertThat(new Session(file).lastArchives()).isEmpty();
        Files.writeString(file, "{\"archives\": [null, \"\", \"bad\\u0000name\"], \"window\": null}");
        Session s = new Session(file);
        assertThat(s.lastArchives()).isEmpty();
        assertThat(s.last().window).isNull();
    }

    @Test
    void openFilesComeBackWithTheirPlaces(@org.junit.jupiter.api.io.TempDir Path dir) {
        Path file = dir.resolve("session.json");
        Session.Tab t = new Session.Tab();
        t.key = "D:\\app.ear!/A.class";
        t.view = "SOURCE";
        t.line = 12;
        t.within = 0.5;
        t.beside = true;
        Session s = new Session(file);
        s.setTabs(List.of(t), 40);
        s.save();
        Session.Data again = new Session(file).last();
        assertThat(again.split).isEqualTo(40);
        assertThat(again.tabs).singleElement().satisfies(x -> {
            assertThat(x.key).isEqualTo(t.key);
            assertThat(x.line).isEqualTo(12);
            assertThat(x.within).isEqualTo(0.5);
            assertThat(x.beside).isTrue();
        });
        new Session(file).save();
        assertThat(new Session(file).last().tabs).as("kept until others are set").hasSize(1);
    }
}

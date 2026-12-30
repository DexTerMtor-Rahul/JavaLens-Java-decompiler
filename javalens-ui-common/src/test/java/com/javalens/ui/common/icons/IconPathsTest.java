package com.javalens.ui.common.icons;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IconPathsTest {

    @Test
    void everyIconBecomesOnePath() throws IOException {
        try (Stream<Path> svgs = Files.list(Path.of("src/main/resources/com/javalens/ui/icons"))) {
            for (Path svg : (Iterable<Path>) svgs.filter(p -> p.toString().endsWith(".svg"))::iterator) {
                String name = svg.getFileName().toString().replace(".svg", "");
                String src = Files.readString(svg);
                assertThat(IconPaths.of(name)).as(name).startsWith("M").doesNotContain("null", "NaN");
                // A shape this class doesn't know would be missing from the picture without any error.
                assertThat(src.replaceAll("<(/?svg|path|circle|rect|line|polyline)\\b[^>]*>", "")).as(name).doesNotContain("<");
                assertThat(src).as(name).contains("stroke-width=\"" + IconPaths.STROKE + "\"", "viewBox=\"0 0 24 24\"");
            }
        }
    }

    @Test
    void shapes() {
        assertThat(IconPaths.toPath("<svg><circle cx=\"11\" cy=\"11\" r=\"8\" /></svg>")).isEqualTo("M3 11a8 8 0 1 0 16 0a8 8 0 1 0 -16 0z");
        assertThat(IconPaths.toPath("<line x1=\"1\" x2=\"3\" y1=\"2\" y2=\"4\" />")).isEqualTo("M1 2L3 4");
        assertThat(IconPaths.toPath("<path d=\"m1 1h2\" /><path d=\"m5 5h1\" />")).isEqualTo("M0 0m1 1h2 M0 0m5 5h1");
        assertThat(IconPaths.toPath("<rect width=\"4\" height=\"4\" x=\"1\" y=\"1\" rx=\"1\" />"))
                .isEqualTo("M2 1h2a1 1 0 0 1 1 1v2a1 1 0 0 1 -1 1h-2a1 1 0 0 1 -1 -1v-2a1 1 0 0 1 1 -1z");
    }

    @Test
    void unknownNamesFail() {
        assertThatThrownBy(() -> IconPaths.of("no-such-icon")).hasMessageContaining("no-such-icon");
    }
}

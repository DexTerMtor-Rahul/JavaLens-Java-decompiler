package com.javalens.ui.icons;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** Every icon the UI code asks for by name exists as an SVG resource; every SVG can be recoloured per theme. */
class IconsTest {
    /** {@code Icons.get("name"…)}, {@code toolButton("name"…)}, {@code stripeButton("name"…)}, tab-menu {@code item(text, "icon", action)}. */
    private static final Pattern NAMED = Pattern.compile(
            "(?:Icons\\.get\\(|toolButton\\(|stripeButton\\()\"([a-z0-9-]+)\"|item\\(\"[^\"]*\", \"([a-z0-9-]+)\", ");
    private static final Pattern REGISTERED = Pattern.compile("tools\\.register\\(\"[^\"]+\", \"[^\"]+\", \"([a-z0-9-]+)\"");
    private static final Pattern MENU_ICONS = Pattern.compile("Map\\.entry\\(\"[^\"]+\", \"([a-z0-9-]+)\"\\)");

    @Test
    void everyReferencedIconExists() throws IOException {
        Set<String> referenced = new TreeSet<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path f : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java"))::iterator) {
                String src = Files.readString(f);
                for (Pattern p : new Pattern[]{NAMED, REGISTERED, MENU_ICONS}) {
                    Matcher m = p.matcher(src);
                    while (m.find()) {
                        for (int g = 1; g <= m.groupCount(); g++) {
                            if (m.group(g) != null) {
                                referenced.add(m.group(g));
                            }
                        }
                    }
                }
            }
        }
        assertThat(referenced).as("icon names found in the code").isNotEmpty();
        Path icons = Path.of("../javalens-ui-common/src/main/resources/com/javalens/ui/icons");
        Set<String> missing = new TreeSet<>();
        for (String name : referenced) {
            if (!Files.isRegularFile(icons.resolve(name + ".svg"))) {
                missing.add(name);
            }
        }
        assertThat(missing).as("icons referenced in code but missing from resources").isEmpty();
        assertThat(icons.resolve("LICENSE-lucide.txt")).exists();
    }

    @Test
    void iconsAreRecolourable() throws IOException {
        try (Stream<Path> svgs = Files.list(Path.of("../javalens-ui-common/src/main/resources/com/javalens/ui/icons"))) {
            for (Path svg : (Iterable<Path>) svgs.filter(p -> p.toString().endsWith(".svg"))::iterator) {
                String s = Files.readString(svg);
                assertThat(s).as(svg.getFileName().toString()).doesNotContain("currentColor").contains("#000000");
            }
        }
    }
}

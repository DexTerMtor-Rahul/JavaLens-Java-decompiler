package com.javalens.fx;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** Features use the workbench, the workbench uses the components, and never the other way round. */
class LayersTest {
    private static final Path FX = Path.of("src/main/java/com/javalens/fx");
    private static final Path COMMON = Path.of("../javalens-ui-common/src/main/java");
    private static final Pattern NAME = Pattern.compile("\\b(?:javafx|javax\\.swing|java\\.awt|com\\.javalens)\\.[A-Za-z.]+");

    @Test
    void theSharedPartKnowsNoToolkit() throws IOException {
        assertThat(uses(COMMON, "javafx.", "javax.swing.", "java.awt.", "com.javalens.fx.")).isEmpty();
    }

    @Test
    void componentsAndThemeKnowNoScreen() throws IOException {
        for (String p : List.of("components", "theme")) {
            assertThat(uses(FX.resolve(p), "com.javalens.fx.workbench.", "com.javalens.fx.features.", "com.javalens.fx.dev.")).as(p).isEmpty();
        }
    }

    @Test
    void theWorkbenchKnowsNoFeature() throws IOException {
        assertThat(uses(FX.resolve("workbench"), "com.javalens.fx.features.", "com.javalens.fx.dev.")).isEmpty();
    }

    @Test
    void featuresDoNotKnowEachOtherAndHaveOneEntry() throws IOException {
        List<Path> features;
        try (Stream<Path> s = Files.list(FX.resolve("features"))) {
            features = s.filter(Files::isDirectory).toList();
        }
        assertThat(features).hasSizeGreaterThan(5);
        for (Path f : features) {
            String own = "com.javalens.fx.features." + f.getFileName() + ".";
            assertThat(uses(f, "com.javalens.fx.features.").stream().filter(u -> !(u + ".").contains(own))).as(own).isEmpty();
            List<String> open = new ArrayList<>();
            for (Path j : java(f)) {
                if (Pattern.compile("^public ", Pattern.MULTILINE).matcher(Files.readString(j)).find()) {
                    open.add(j.getFileName().toString());
                }
            }
            assertThat(open).as("what others can see of " + own).hasSize(1).allMatch(n -> n.endsWith("Contribution.java"));
        }
    }

    /** The tests above would also pass if they read nothing. */
    @Test
    void theRulesFindWhatTheyLookFor() throws IOException {
        assertThat(uses(FX.resolve("features"), "com.javalens.fx.workbench.")).hasSizeGreaterThan(5);
        assertThat(uses(FX, "javafx.")).hasSizeGreaterThan(50);
        assertThat(java(COMMON)).hasSizeGreaterThan(20);
    }

    private static List<String> uses(Path root, String... unwanted) throws IOException {
        List<String> found = new ArrayList<>();
        for (Path f : java(root)) {
            Matcher m = NAME.matcher(Files.readString(f));
            while (m.find()) {
                for (String u : unwanted) {
                    if (m.group().startsWith(u)) {
                        found.add(f.getFileName() + ": " + m.group());
                    }
                }
            }
        }
        return found;
    }

    private static List<Path> java(Path root) throws IOException {
        try (Stream<Path> s = Files.walk(root)) {
            return s.filter(p -> p.toString().endsWith(".java")).toList();
        }
    }
}

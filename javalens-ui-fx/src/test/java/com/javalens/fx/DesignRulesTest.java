package com.javalens.fx;

import com.javalens.ui.common.icons.IconPaths;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Screens are built from the design system only. These tests read the source, so a control styled
 * by hand is found when it is written, not when somebody notices that it looks different.
 */
class DesignRulesTest {
    private static final Path MAIN = Path.of("src/main/java/com/javalens/fx");
    private static final Path GALLERY = Path.of("src/gallery/java");
    private static final Path CSS = Path.of("src/main/resources/com/javalens/fx/theme/app.css");

    /** Controls that have a component; a screen asks the component for them. */
    private static final Pattern RAW_CONTROL = Pattern.compile("new (?:Button|ToggleButton|RadioButton|MenuButton|SplitMenuButton|Hyperlink"
            + "|CheckBox|TextField|CustomTextField|PasswordField|ComboBox|ChoiceBox|Spinner|Slider|ToggleSwitch|Label|ListView|TreeView"
            + "|TableView|TabPane|SplitPane|Accordion|TitledPane|Alert|Tooltip|ContextMenu|MenuItem|CheckMenuItem|RadioMenuItem|Menu"
            + "|SeparatorMenuItem|Popup|ProgressBar|ProgressIndicator|SVGPath|FileChooser|DirectoryChooser)(?:<[^>]*>)?\\(");
    private static final Pattern STYLED_BY_HAND = Pattern.compile("\\.?setStyle\\(|new (?:javafx\\.geometry\\.)?Insets\\(|\\bColor\\.|\\bFont\\.|\\bsetFont\\("
            + "|\\bset(?:Spacing|Hgap|Vgap|Padding)\\(|new (?:HBox|VBox|FlowPane|TilePane)\\(\\s*[1-9]");
    private static final Pattern COLOUR = Pattern.compile("\\bColor\\.(?:web|rgb|gray|hsb|color|valueOf|[A-Z]{2,})|\\bsetStyle\\(|\"#[0-9a-fA-F]{3,8}\"");
    /** Two pixels keep a title and its help text together; anything wider is a step of the spacing scale. */
    private static final Pattern TYPED_GAP = Pattern.compile("new (?:HBox|VBox|FlowPane|TilePane)\\(\\s*(?:[3-9]|\\d\\d)|set(?:Spacing|Hgap|Vgap)\\(\\s*(?:[3-9]|\\d\\d)|new (?:javafx\\.geometry\\.)?Insets\\(\\s*\\d");

    @Test
    void screensUseTheComponents() throws IOException {
        List<String> found = new ArrayList<>();
        for (Path f : java(MAIN)) {
            String at = MAIN.relativize(f).toString().replace('\\', '/');
            if (!at.startsWith("components/") && !at.startsWith("theme/") && !at.startsWith("dev/")) {
                found.addAll(lines(f, RAW_CONTROL));
                found.addAll(lines(f, STYLED_BY_HAND));
            }
        }
        assertThat(found).as("use com.javalens.fx.components instead").isEmpty();
    }

    @Test
    void componentsUseTheTokens() throws IOException {
        List<String> found = new ArrayList<>();
        for (Path f : java(MAIN.resolve("components"))) {
            found.addAll(lines(f, COLOUR));
            found.addAll(lines(f, TYPED_GAP));
        }
        assertThat(found).as("use AppTheme or app.css for colours and DesignTokens for gaps").isEmpty();
    }

    /** The two tests above would also pass if their patterns found nothing at all. */
    @Test
    void theRulesFindWhatTheyLookFor() throws IOException {
        List<String> raw = new ArrayList<>();
        for (Path f : java(MAIN.resolve("components"))) {
            raw.addAll(lines(f, RAW_CONTROL));
        }
        assertThat(raw).hasSizeGreaterThan(20);
        for (String bad : List.of("b.setStyle(\"-fx-padding: 3\");", "p.setPadding(new Insets(3));", "g.setFill(Color.RED);", "new VBox(12, a);",
                "l.setFont(Font.font(11));")) {
            assertThat(STYLED_BY_HAND.matcher(bad).find()).as(bad).isTrue();
        }
        assertThat(COLOUR.matcher("Color.web(\"x\")").find()).isTrue();
        assertThat(TYPED_GAP.matcher("new HBox(8)").find()).isTrue();
        assertThat(TYPED_GAP.matcher("new HBox(2, a)").find()).isFalse();
    }

    @Test
    void styleClassesMatchTheStylesheet() throws IOException {
        Set<String> styled = groups(Pattern.compile("\\.(jl-[a-z-]+)"), Files.readString(CSS));
        Set<String> used = new TreeSet<>();
        for (Path root : List.of(MAIN, GALLERY)) {
            for (Path f : java(root)) {
                used.addAll(groups(Pattern.compile("\"(jl-[a-z-]+)\""), Files.readString(f)));
            }
        }
        assertThat(used).as("classes used in code (left) and styled in app.css (right)").isEqualTo(styled);
    }

    @Test
    void everyIconExists() throws IOException {
        Pattern named = Pattern.compile("(?:new Icon|Glyph\\.icon|Buttons\\.(?:icon|toggle|iconMenu)|\\bmark|\\bicon|Menus\\.(?:item|sub)|StateView\\.empty"
                + "|showEmpty|Cards\\.action)\\(\\s*\"([a-z0-9-]+)\"|(?:Buttons\\.(?:normal|quiet|dropDown))\\(\"[^\"]*\", \"([a-z0-9-]+)\"");
        Set<String> names = new TreeSet<>();
        for (Path root : List.of(MAIN, GALLERY)) {
            for (Path f : java(root)) {
                names.addAll(groups(named, Files.readString(f)));
            }
        }
        assertThat(names).hasSizeGreaterThan(20);
        for (String n : names) {
            assertThat(IconPaths.of(n)).as(n).isNotEmpty();
        }
    }

    private static List<Path> java(Path root) throws IOException {
        try (Stream<Path> s = Files.walk(root)) {
            return s.filter(p -> p.toString().endsWith(".java")).toList();
        }
    }

    private static List<String> lines(Path f, Pattern p) throws IOException {
        List<String> hits = new ArrayList<>();
        int n = 0;
        for (String l : Files.readAllLines(f)) {
            n++;
            if (p.matcher(l).find()) {
                hits.add(f.getFileName() + ":" + n + "  " + l.strip());
            }
        }
        return hits;
    }

    private static Set<String> groups(Pattern p, String text) {
        Set<String> s = new TreeSet<>();
        Matcher m = p.matcher(text);
        while (m.find()) {
            for (int g = 1; g <= m.groupCount(); g++) {
                if (m.group(g) != null) {
                    s.add(m.group(g));
                }
            }
        }
        return s;
    }
}

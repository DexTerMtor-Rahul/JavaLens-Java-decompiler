package com.javalens.fx.theme;

import com.javalens.fx.Fx;
import com.javalens.ui.common.theme.ColorToken;
import com.javalens.ui.common.theme.ThemePalette;
import javafx.css.CssParser;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StylesheetTest {
    private static final String APP = AppTheme.resource("/com/javalens/fx/theme/app.css").replaceAll("(?s)/\\*.*?\\*/", "");

    @Test
    void everyThemeParses() {
        Fx.run(() -> {
            for (ThemePalette p : ThemePalette.ALL) {
                for (boolean compact : new boolean[]{false, true}) {
                    CssParser.errorsProperty().clear();
                    assertThat(new CssParser().parse(AppTheme.stylesheet(p, compact, true)).getRules()).hasSizeGreaterThan(500);
                    assertThat(CssParser.errorsProperty()).as(p.name() + ", compact " + compact).isEmpty();
                }
            }
        });
    }

    @Test
    void coloursAndTextSizesComeFromTheTokens() {
        assertThat(found("#[0-9a-fA-F]{3,8}\\b|\\b(?:rgba?|hsba?|derive|ladder)\\([^)]*\\)", APP)).as("colours typed into app.css").isEmpty();
        // The letter in a kind badge is part of a picture, not text to read.
        assertThat(found("-fx-font-size:(?! *\\$\\{)[^;]*", APP)).as("text sizes typed into app.css").containsExactly("-fx-font-size: 10px");
        assertThat(found("-fx-font-family:(?! *\"\\$\\{)[^;]*", APP)).as("fonts typed into app.css").isEmpty();
    }

    /** JavaFX only logs a warning for a misspelled variable, and the part keeps the wrong colour. */
    @Test
    void everyVariableExists() {
        for (ThemePalette p : ThemePalette.ALL) {
            Set<String> defined = found("(?<=[\\s{;])-(?:color|jl)-[a-z0-9-]+(?=\\s*:)", AppTheme.resource(
                    "/atlantafx/base/theme/primer-" + (p.dark() ? "dark" : "light") + ".css") + APP);
            defined.addAll(AppTheme.variables(p).keySet());
            Set<String> used = found("-(?:color|jl)-[a-z0-9-]+", APP);
            assertThat(used).hasSizeGreaterThan(50);
            used.removeAll(defined);
            assertThat(used).as("variables of app.css that " + p.name() + " doesn't have").isEmpty();
        }
    }

    @Test
    void everyTokenIsAVariable() {
        Map<String, String> v = AppTheme.variables(ThemePalette.LIGHT);
        for (ColorToken t : ColorToken.values()) {
            assertThat(v).containsEntry(AppTheme.variable(t), ThemePalette.LIGHT.hex(t));
        }
        assertThat(AppTheme.variable(ColorToken.BADGE_CLASS)).isEqualTo("-jl-badge-class");
    }

    @Test
    void anUnknownSizeFails() {
        assertThat(AppTheme.fill("a: ${s1}px ${s2}px", Map.of("s1", "4", "s2", "8"))).isEqualTo("a: 4px 8px");
        assertThatThrownBy(() -> AppTheme.fill("a: ${s9}", Map.of())).hasMessageContaining("${s9}");
    }

    private static Set<String> found(String pattern, String text) {
        Set<String> s = new TreeSet<>();
        Matcher m = Pattern.compile(pattern).matcher(text);
        while (m.find()) {
            s.add(m.group());
        }
        return s;
    }
}

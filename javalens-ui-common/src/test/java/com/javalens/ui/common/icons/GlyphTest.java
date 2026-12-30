package com.javalens.ui.common.icons;

import com.javalens.api.vfs.ArchiveFormat;
import com.javalens.index.Flags;
import com.javalens.index.SymbolKind;
import com.javalens.ui.common.theme.ColorToken;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class GlyphTest {

    @Test
    void everyIconItNamesExists() throws IOException {
        Matcher m = Pattern.compile("\\bicon\\(\"([a-z-]+)\"").matcher(Files.readString(
                Path.of("src/main/java/com/javalens/ui/common/icons/Glyph.java")));
        int n = 0;
        while (m.find()) {
            assertThat(IconPaths.of(m.group(1))).as(m.group(1)).isNotEmpty();
            n++;
        }
        assertThat(n).isGreaterThan(10);
    }

    @Test
    void everyKindAndArchiveHasAPicture() {
        for (SymbolKind k : SymbolKind.values()) {
            assertThat(Glyph.of(k)).as(k.name()).isInstanceOf(Glyph.Badge.class);
        }
        for (ArchiveFormat f : ArchiveFormat.values()) {
            assertThat(Glyph.of(f)).as(f.name()).isInstanceOf(Glyph.Line.class);
        }
        assertThat(Glyph.of(SymbolKind.CLASS, Flags.ABSTRACT)).isEqualTo(new Glyph.Badge("A", ColorToken.BADGE_CLASS));
        assertThat(Glyph.of(SymbolKind.CLASS, 0)).isEqualTo(new Glyph.Badge("C", ColorToken.BADGE_CLASS));
        assertThat(Glyph.of(SymbolKind.METHOD, Flags.ABSTRACT)).isEqualTo(Glyph.of(SymbolKind.METHOD));
        assertThat(Glyph.Tone.ON_ACCENT.id()).isEqualTo("on-accent");
    }

    @ParameterizedTest
    @CsvSource({
            "WEB-INF/web.xml, file-cog, ACTIVE",
            "META-INF/MANIFEST.MF, file-cog, ACTIVE",
            "META-INF/services/javax.sql.Driver, file-cog, ACTIVE",
            "weblogic-ejb-jar.xml, file-cog, ACTIVE",
            "com/acme/Order.java, file-code, ACTIVE",
            "layout.xhtml, file-code, NORMAL",
            "messages_en.properties, file-text, NORMAL",
            "LICENSE, file-text, NORMAL",
            "logo.PNG, file-image, NORMAL",
            "META-INF/ACME.RSA, file-key, NORMAL",
            "server.log, log, NORMAL",
            "data.bin, file, NORMAL",
            "Makefile, file, NORMAL"
    })
    void files(String path, String icon, Glyph.Tone tone) {
        assertThat(Glyph.ofFile(path)).isEqualTo(new Glyph.Line(icon, tone));
    }
}

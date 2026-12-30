package com.javalens.ui.common.icons;

import com.javalens.api.vfs.ArchiveFormat;
import com.javalens.api.vfs.Entry;
import com.javalens.index.Flags;
import com.javalens.index.SymbolKind;
import com.javalens.ui.common.theme.ColorToken;

import java.util.Locale;
import java.util.Set;

/**
 * The small picture in front of a name: a line icon, or a letter badge for a kind of symbol.
 * Says what to draw, not how, so both desktop UIs show the same picture for the same thing.
 */
public sealed interface Glyph {

    /** What a line icon is drawn in. */
    enum Tone {
        NORMAL, ACTIVE, MUTED, SUCCESS, WARNING, DANGER, ON_ACCENT;

        /** Style class of the tone, for example {@code on-accent}. */
        public String id() {
            return name().toLowerCase(Locale.ROOT).replace('_', '-');
        }
    }

    /** A line icon; see {@link IconPaths} for the names. */
    record Line(String name, Tone tone) implements Glyph {
    }

    /** A rounded square with a letter. */
    record Badge(String letter, ColorToken color) implements Glyph {
    }

    static Glyph icon(String name) {
        return new Line(name, Tone.NORMAL);
    }

    static Glyph icon(String name, Tone tone) {
        return new Line(name, tone);
    }

    // ------------------------------------------------------------------ symbols

    static Glyph of(SymbolKind k) {
        return switch (k) {
            case CLASS -> new Badge("C", ColorToken.BADGE_CLASS);
            case INTERFACE -> new Badge("I", ColorToken.BADGE_INTERFACE);
            case ENUM -> new Badge("E", ColorToken.BADGE_ENUM);
            case RECORD -> new Badge("R", ColorToken.BADGE_CLASS);
            case ANNOTATION -> new Badge("@", ColorToken.BADGE_ANNOTATION);
            case METHOD, CONSTRUCTOR -> new Badge("m", ColorToken.BADGE_METHOD);
            case FIELD -> new Badge("f", ColorToken.BADGE_FIELD);
            case STRING -> new Badge("S", ColorToken.BADGE_STRING);
            case NUMBER -> new Badge("#", ColorToken.BADGE_STRING);
            case RESOURCE -> new Badge("X", ColorToken.BADGE_OTHER);
            case TEXT -> new Badge("P", ColorToken.BADGE_OTHER);
        };
    }

    /** Badge for a symbol kind and its access flags: an abstract class gets its own letter. */
    static Glyph of(SymbolKind k, int flags) {
        return k == SymbolKind.CLASS && Flags.has(flags, Flags.ABSTRACT) ? new Badge("A", ColorToken.BADGE_CLASS) : of(k);
    }

    // ------------------------------------------------------------------ files

    static Glyph of(ArchiveFormat f) {
        return switch (f) {
            case JRT -> icon("globe");
            case DIRECTORY -> icon("folder");
            default -> icon("jar");
        };
    }

    static Glyph of(Entry e) {
        return switch (e.kind()) {
            case DIRECTORY -> icon("folder");
            case ARCHIVE -> icon("jar");
            case CLASS -> of(SymbolKind.CLASS);
            default -> ofFile(e.path());
        };
    }

    /** A file by its path or name: descriptors, sources, code, text, images, keys, logs. */
    static Glyph ofFile(String path) {
        String n = path.toLowerCase(Locale.ROOT);
        String name = n.substring(n.lastIndexOf('/') + 1);
        if (Files.DESCRIPTORS.contains(name) || n.contains("meta-inf/services/")
                || name.endsWith(".xml") && (name.startsWith("weblogic") || name.startsWith("applicationcontext"))) {
            return icon("file-cog", Tone.ACTIVE);
        }
        int dot = name.lastIndexOf('.');
        String ext = dot < 0 ? "" : name.substring(dot + 1);
        if (ext.equals("java")) {
            return icon("file-code", Tone.ACTIVE);
        }
        if (ext.equals("log") || ext.equals("out")) {
            return icon("log");
        }
        if (Files.CODE.contains(ext)) {
            return icon("file-code");
        }
        if (Files.IMAGES.contains(ext)) {
            return icon("file-image");
        }
        if (Files.KEYS.contains(ext)) {
            return icon("file-key");
        }
        if (Files.TEXT.contains(ext) || name.startsWith("license") || name.startsWith("notice")
                || name.startsWith("copyright") || name.startsWith("readme") || name.equals("dependencies")) {
            return icon("file-text");
        }
        return icon("file");
    }

    /** File extensions by what they hold. */
    final class Files {
        private static final Set<String> CODE = Set.of("xml", "xsd", "wsdl", "xhtml", "html", "htm", "jsp", "jspx",
                "jspf", "tag", "tagx", "tld", "dtd", "xsl", "xslt", "fxml", "json", "js", "ts", "css", "scss", "groovy",
                "gradle", "kt", "sh", "bat", "cmd", "py", "vm", "ftl", "jrxml", "wsdd", "xmi");
        private static final Set<String> TEXT = Set.of("properties", "yml", "yaml", "mf", "txt", "md", "sql", "csv",
                "conf", "cfg", "ini", "policy", "list", "factories", "imports", "toml", "env");
        private static final Set<String> IMAGES = Set.of("png", "gif", "jpg", "jpeg", "bmp", "svg", "ico", "webp");
        private static final Set<String> KEYS = Set.of("sf", "rsa", "dsa", "ec", "p12", "pfx", "jks", "keystore", "cer",
                "crt", "pem", "der");
        /** Deployment descriptors and other files that wire classes together; they carry links. */
        private static final Set<String> DESCRIPTORS = Set.of("web.xml", "ejb-jar.xml", "application.xml",
                "faces-config.xml", "persistence.xml", "beans.xml", "ra.xml", "web-fragment.xml", "manifest.mf",
                "module-info.java", "application-client.xml", "webservices.xml", "spring.factories");

        private Files() {
        }
    }
}

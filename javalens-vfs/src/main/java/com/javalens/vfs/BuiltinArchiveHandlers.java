package com.javalens.vfs;

import com.javalens.api.spi.ArchiveHandler;
import com.javalens.api.vfs.ArchiveFormat;
import com.javalens.api.vfs.ArchiveLayout;
import com.javalens.api.vfs.ArchiveProbe;

import java.util.Locale;
import java.util.Optional;

/** The archive handlers that ship with JavaLens. Detection is by content first, extension second. */
public final class BuiltinArchiveHandlers {
    private BuiltinArchiveHandlers() {
    }

    private static String ext(ArchiveProbe p) {
        String n = p.fileName().toLowerCase(Locale.ROOT);
        int dot = n.lastIndexOf('.');
        return dot < 0 ? "" : n.substring(dot + 1);
    }

    /** EAR: {@code META-INF/application.xml}, or .ear with modules inside. */
    public static final class Ear implements ArchiveHandler {
        @Override
        public String id() {
            return "ear";
        }

        @Override
        public int priority() {
            return 100;
        }

        @Override
        public Optional<ArchiveLayout> detect(ArchiveProbe p) {
            if (p.hasEntry("META-INF/application.xml") || ext(p).equals("ear")) {
                return Optional.of(ArchiveLayout.of(ArchiveFormat.EAR));
            }
            return Optional.empty();
        }
    }

    /** JCA resource adapter: {@code META-INF/ra.xml}. */
    public static final class Rar implements ArchiveHandler {
        @Override
        public String id() {
            return "rar";
        }

        @Override
        public int priority() {
            return 95;
        }

        @Override
        public Optional<ArchiveLayout> detect(ArchiveProbe p) {
            if (p.hasEntry("META-INF/ra.xml")) {
                return Optional.of(ArchiveLayout.of(ArchiveFormat.RAR, ""));
            }
            return Optional.empty();
        }
    }

    /** Spring Boot fat jar or war: {@code BOOT-INF/classes} and {@code BOOT-INF/lib}. */
    public static final class SpringBoot implements ArchiveHandler {
        @Override
        public String id() {
            return "spring-boot";
        }

        @Override
        public int priority() {
            return 90;
        }

        @Override
        public Optional<ArchiveLayout> detect(ArchiveProbe p) {
            if (p.hasPrefix("BOOT-INF/")) {
                return Optional.of(ArchiveLayout.of(ArchiveFormat.SPRING_BOOT, "BOOT-INF/classes/"));
            }
            return Optional.empty();
        }
    }

    /** WAR: {@code WEB-INF/}. */
    public static final class War implements ArchiveHandler {
        @Override
        public String id() {
            return "war";
        }

        @Override
        public int priority() {
            return 80;
        }

        @Override
        public Optional<ArchiveLayout> detect(ArchiveProbe p) {
            if (p.hasPrefix("WEB-INF/") || ext(p).equals("war")) {
                return Optional.of(ArchiveLayout.of(ArchiveFormat.WAR, "WEB-INF/classes/"));
            }
            return Optional.empty();
        }
    }

    /** Android library: {@code AndroidManifest.xml} plus {@code classes.jar}. */
    public static final class Aar implements ArchiveHandler {
        @Override
        public String id() {
            return "aar";
        }

        @Override
        public int priority() {
            return 70;
        }

        @Override
        public Optional<ArchiveLayout> detect(ArchiveProbe p) {
            if (p.hasEntry("AndroidManifest.xml") && p.hasEntry("classes.jar")) {
                return Optional.of(ArchiveLayout.of(ArchiveFormat.AAR));
            }
            return Optional.empty();
        }
    }

    /** JDK module file: {@code JM} header and a {@code classes/} root. */
    public static final class Jmod implements ArchiveHandler {
        @Override
        public String id() {
            return "jmod";
        }

        @Override
        public int priority() {
            return 70;
        }

        @Override
        public Optional<ArchiveLayout> detect(ArchiveProbe p) {
            byte[] h = p.header();
            if ((h.length >= 2 && h[0] == 'J' && h[1] == 'M') || (ext(p).equals("jmod") && p.hasPrefix("classes/"))) {
                return Optional.of(ArchiveLayout.of(ArchiveFormat.JMOD, "classes/"));
            }
            return Optional.empty();
        }
    }

    /** Apache Karaf archive: a Maven-layout {@code repository/}. */
    public static final class Kar implements ArchiveHandler {
        @Override
        public String id() {
            return "kar";
        }

        @Override
        public int priority() {
            return 60;
        }

        @Override
        public Optional<ArchiveLayout> detect(ArchiveProbe p) {
            if (p.hasPrefix("repository/") && (ext(p).equals("kar") || !p.hasEntry("META-INF/MANIFEST.MF"))) {
                return Optional.of(ArchiveLayout.of(ArchiveFormat.KAR));
            }
            return Optional.empty();
        }
    }

    /** Plain JAR: a manifest, class files at the root, or a .jar name. */
    public static final class Jar implements ArchiveHandler {
        @Override
        public String id() {
            return "jar";
        }

        @Override
        public int priority() {
            return 10;
        }

        @Override
        public Optional<ArchiveLayout> detect(ArchiveProbe p) {
            if (ext(p).equals("jar") || p.hasEntry("META-INF/MANIFEST.MF")
                    || p.entryNames().stream().anyMatch(n -> n.endsWith(".class"))) {
                return Optional.of(ArchiveLayout.of(ArchiveFormat.JAR, ""));
            }
            return Optional.empty();
        }
    }

    /** Anything else ZIP-based; nested archives inside become child archives. */
    public static final class Zip implements ArchiveHandler {
        @Override
        public String id() {
            return "zip";
        }

        @Override
        public int priority() {
            return 0;
        }

        @Override
        public Optional<ArchiveLayout> detect(ArchiveProbe p) {
            return Optional.of(ArchiveLayout.of(ArchiveFormat.ZIP, ""));
        }
    }
}

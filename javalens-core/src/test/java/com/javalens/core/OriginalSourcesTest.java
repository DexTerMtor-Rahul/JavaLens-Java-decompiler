package com.javalens.core;

import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.Entry;
import com.javalens.testkit.SampleArchives;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/** Maven source downloads against a local server: no real network in tests. */
class OriginalSourcesTest {
    @TempDir
    static Path tmp;
    static HttpServer server;
    static final List<String> requests = new CopyOnWriteArrayList<>();
    static JavaLens lens;
    static Path withPom;
    static Path withoutPom;
    static Path inHouse;

    @BeforeAll
    static void start() throws Exception {
        Map<String, byte[]> lib = new TreeMap<>(SampleArchives.compile(Map.of("org/acme/Lib.java",
                "package org.acme; public class Lib { public int answer() { return 42; } }")));
        lib.put("META-INF/maven/org.acme/lib/pom.properties", "groupId=org.acme\nartifactId=lib\nversion=1.0\n".getBytes());
        withPom = Files.write(tmp.resolve("lib-1.0.jar"), SampleArchives.zip(lib, n -> false));
        Map<String, byte[]> other = new TreeMap<>(SampleArchives.compile(Map.of("org/other/Thing.java",
                "package org.other; public class Thing {}")));
        withoutPom = Files.write(tmp.resolve("thing.jar"), SampleArchives.zip(other, n -> false));
        inHouse = Files.write(tmp.resolve("inhouse.jar"), SampleArchives.zip(new TreeMap<>(SampleArchives.compile(Map.of(
                "com/ofss/Secret.java", "package com.ofss; public class Secret {}"))), n -> false));
        String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(Files.readAllBytes(withoutPom)));

        byte[] libSources = SampleArchives.zip(Map.of("org/acme/Lib.java",
                "package org.acme;\n\n/** The real thing. */\npublic class Lib {\n}\n".getBytes()), n -> false);
        byte[] thingSources = SampleArchives.zip(Map.of("org/other/Thing.java",
                "package org.other;\npublic class Thing {}\n".getBytes()), n -> false);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            String uri = ex.getRequestURI().toString();
            requests.add(uri);
            byte[] body;
            int code = 200;
            if (uri.equals("/repo/org/acme/lib/1.0/lib-1.0-sources.jar")) {
                body = libSources;
            } else if (uri.equals("/repo/org/other/thing/3.1/thing-3.1-sources.jar")) {
                body = thingSources;
            } else if (uri.startsWith("/search?") && java.net.URLDecoder.decode(uri, StandardCharsets.UTF_8).contains(sha)) {
                body = "{\"response\":{\"numFound\":1,\"docs\":[{\"g\":\"org.other\",\"a\":\"thing\",\"v\":\"3.1\"}]}}".getBytes();
            } else {
                code = 404;
                body = new byte[0];
            }
            ex.sendResponseHeaders(code, body.length == 0 ? -1 : body.length);
            if (body.length > 0) {
                ex.getResponseBody().write(body);
            }
            ex.close();
        });
        server.start();
        lens = new JavaLens(new JavaLensHome(tmp.resolve("home")), true);
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        lens.settings().mavenRepository = base + "/repo/";
        lens.settings().mavenSearch = base + "/search";
    }

    @AfterAll
    static void stop() {
        server.stop(0);
        lens.close();
    }

    private static Entry classIn(Path jar, String internal) throws IOException {
        Archive a = lens.vfs().open(jar);
        return a.findClass(internal).orElseThrow();
    }

    @Test
    void nothingIsSentWhileOffAndInHouseCodeIsNeverLookedUp() throws Exception {
        lens.settings().mavenSources = false;
        requests.clear();
        assertThat(lens.originalSources().download("org/acme/Lib", classIn(withPom, "org/acme/Lib"))).isEmpty();
        assertThat(requests).isEmpty();
        lens.settings().mavenSources = true;
        Entry secret = classIn(inHouse, "com/ofss/Secret");
        assertThat(lens.originalSources().mayDownload("com/ofss/Secret", secret)).isFalse();
        assertThat(lens.originalSources().download("com/ofss/Secret", secret)).isEmpty();
        assertThat(requests).isEmpty();
    }

    @Test
    void downloadsByPomCoordinatesThenServesFromTheCache() throws Exception {
        lens.settings().mavenSources = true;
        Entry lib = classIn(withPom, "org/acme/Lib");
        assertThat(lens.originalSources().mayDownload("org/acme/Lib", lib)).isTrue();
        var found = lens.originalSources().download("org/acme/Lib", lib).orElseThrow();
        assertThat(found.origin()).isEqualTo("Maven org.acme:lib:1.0");
        assertThat(new String(found.entry().open().readAll(), StandardCharsets.UTF_8)).contains("The real thing.");
        requests.clear();
        assertThat(lens.originalSources().findLocal("org/acme/Lib", lib)).isPresent(); // no network
        assertThat(requests).isEmpty();
    }

    @Test
    void identifiesAJarWithoutPomBySha1() throws Exception {
        lens.settings().mavenSources = true;
        Entry thing = classIn(withoutPom, "org/other/Thing");
        var found = lens.originalSources().download("org/other/Thing", thing).orElseThrow();
        assertThat(found.origin()).isEqualTo("Maven org.other:thing:3.1");
        assertThat(requests).anyMatch(r -> r.startsWith("/search?"));
    }

    @Test
    void missingSourcesAreRememberedAndFiltersUseTheLongestPrefix() throws Exception {
        assertThat(OriginalSources.accepts("+org +com.google -com", "com.google.common")).isTrue();
        assertThat(OriginalSources.accepts("+org +com.google -com", "com.ofss.fc")).isFalse();
        assertThat(OriginalSources.accepts("+org -org.secret", "org.secret.x")).isFalse();
        assertThat(OriginalSources.accepts("+org", "orgx.y")).isFalse();
        assertThat(OriginalSources.accepts("", "org.acme")).isFalse();
        // A library whose sources jar is not in the repository: asked once, then remembered.
        Map<String, byte[]> nos = new TreeMap<>(SampleArchives.compile(Map.of("org/nos/N.java", "package org.nos; public class N {}")));
        nos.put("META-INF/maven/org.nos/nos/pom.properties", "groupId=org.nos\nartifactId=nos\nversion=2\n".getBytes());
        Path jar = Files.write(tmp.resolve("nos.jar"), SampleArchives.zip(nos, n -> false));
        lens.settings().mavenSources = true;
        Entry n = classIn(jar, "org/nos/N");
        requests.clear();
        assertThat(lens.originalSources().download("org/nos/N", n)).isEmpty();
        assertThat(requests).hasSize(1);
        assertThat(lens.originalSources().mayDownload("org/nos/N", n)).isFalse();
        assertThat(lens.originalSources().download("org/nos/N", n)).isEmpty();
        assertThat(requests).hasSize(1);
    }
}

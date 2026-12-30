package com.javalens.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.javalens.api.vfs.Archive;
import com.javalens.api.vfs.Entry;
import com.javalens.index.Sym;

import java.io.IOException;
import java.io.InputStream;
import java.net.ProxySelector;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The original {@code .java} source of a class, when there is one: in an open archive (a sources
 * jar, {@code src/} in a WAR) or downloaded from a Maven repository, as JD-GUI's Maven.org source
 * loader does.
 *
 * <p>Downloading is off until the user turns it on (Settings › Sources, or by confirming the
 * first time they ask). Only libraries whose package passes the include/exclude filters are looked
 * up; the default filters exclude {@code com.*} apart from well-known open-source groups, so
 * in-house code never causes a request. A library is identified by its
 * {@code META-INF/maven/…/pom.properties}, else by the SHA-1 of the jar: only those coordinates or
 * that hash are sent. Results, including "not found", are cached under {@code ~/.javalens/sources}.
 */
public final class OriginalSources {
    /** Where a source came from. */
    public record Found(Entry entry, String origin) {
    }

    /** Maven coordinates. */
    public record Gav(String group, String artifact, String version) {
        String path(String classifier) {
            return group.replace('.', '/') + "/" + artifact + "/" + version + "/" + artifact + "-" + version
                    + (classifier == null ? "" : "-" + classifier) + ".jar";
        }

        @Override
        public String toString() {
            return group + ":" + artifact + ":" + version;
        }
    }

    private final JavaLens lens;
    private final Map<Path, Archive> mounted = new ConcurrentHashMap<>();
    private final Map<Archive, Optional<Gav>> gavs = new ConcurrentHashMap<>();
    private volatile HttpClient http;

    OriginalSources(JavaLens lens) {
        this.lens = lens;
    }

    // ------------------------------------------------------------------ local

    /** The source if it is already here (an open archive or an earlier download); never uses the network. */
    public Optional<Found> findLocal(String internalName, Entry classEntry) {
        Archive context = classEntry == null ? null : classEntry.archive();
        Sym s = lens.workspace().index().findSourceFile(internalName, context);
        if (s != null) {
            Optional<Entry> e = s.archive().archive().find(s.entryPath());
            if (e.isPresent()) {
                return Optional.of(new Found(e.get(), s.archive().name()));
            }
        }
        if (context == null) {
            return Optional.empty();
        }
        Optional<Gav> gav = coordinatesIfKnown(context);
        if (gav.isPresent()) {
            Path jar = cachedJar(gav.get());
            if (Files.isRegularFile(jar)) {
                return entryIn(jar, internalName).map(e -> new Found(e, "Maven " + gav.get()));
            }
        }
        return Optional.empty();
    }

    /** True when the class is in a library that the filters allow and that is not known to have no sources. */
    public boolean mayDownload(String internalName, Entry classEntry) {
        if (classEntry == null || !accepts(lens.settings().mavenFilters, packageOf(internalName))) {
            return false;
        }
        Archive jar = classEntry.archive();
        Optional<Gav> gav = coordinatesIfKnown(jar);
        return gav.isEmpty() || !Files.exists(missingMarker(gav.get()));
    }

    // ------------------------------------------------------------------ download

    /**
     * Looks the library up and downloads its sources jar (blocking; call off the UI thread). Empty
     * when downloading is off, the filters exclude the package, or the repository has no sources.
     */
    public Optional<Found> download(String internalName, Entry classEntry) throws IOException {
        if (!lens.settings().mavenSources || classEntry == null
                || !accepts(lens.settings().mavenFilters, packageOf(internalName))) {
            return Optional.empty();
        }
        Archive jar = classEntry.archive();
        Optional<Gav> gav = coordinates(jar);
        if (gav.isEmpty()) {
            return Optional.empty();
        }
        Path target = cachedJar(gav.get());
        if (!Files.isRegularFile(target)) {
            if (Files.exists(missingMarker(gav.get()))) {
                return Optional.empty();
            }
            String url = trimSlash(lens.settings().mavenRepository) + "/" + gav.get().path("sources");
            HttpResponse<InputStream> r = send(url);
            if (r.statusCode() == 404) {
                r.body().close();
                touch(missingMarker(gav.get()));
                return Optional.empty();
            }
            if (r.statusCode() != 200) {
                r.body().close();
                throw new IOException("Repository answered " + r.statusCode() + " for " + gav.get());
            }
            Files.createDirectories(target.getParent());
            Path tmp = Files.createTempFile(target.getParent(), "dl-", ".part");
            try (InputStream in = r.body()) {
                Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(tmp);
            }
        }
        Gav g = gav.get();
        return entryIn(target, internalName).map(e -> new Found(e, "Maven " + g));
    }

    /** Coordinates from pom.properties, else by SHA-1 search (network); cached per archive. */
    Optional<Gav> coordinates(Archive jar) throws IOException {
        Optional<Gav> known = coordinatesIfKnown(jar);
        if (known.isPresent()) {
            return known;
        }
        String sha1 = sha1(jar);
        Path memo = lens.home().sourcesDir().resolve("sha1").resolve(sha1 + ".gav");
        if (Files.isRegularFile(memo)) {
            String v = Files.readString(memo, StandardCharsets.UTF_8).strip();
            Optional<Gav> g = parseGav(v);
            gavs.put(jar, g);
            return g;
        }
        String q = URLEncoder.encode("1:\"" + sha1 + "\"", StandardCharsets.UTF_8);
        HttpResponse<InputStream> r = send(lens.settings().mavenSearch + "?q=" + q + "&rows=1&wt=json");
        Optional<Gav> g = Optional.empty();
        try (InputStream in = r.body()) {
            if (r.statusCode() == 200) {
                JsonObject resp = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8))
                        .getAsJsonObject().getAsJsonObject("response");
                JsonArray docs = resp == null ? null : resp.getAsJsonArray("docs");
                if (docs != null && !docs.isEmpty()) {
                    JsonObject d = docs.get(0).getAsJsonObject();
                    g = Optional.of(new Gav(d.get("g").getAsString(), d.get("a").getAsString(), d.get("v").getAsString()));
                }
            } else {
                throw new IOException("Search answered " + r.statusCode());
            }
        }
        Files.createDirectories(memo.getParent());
        Files.writeString(memo, g.map(Gav::toString).orElse("missing"), StandardCharsets.UTF_8);
        gavs.put(jar, g);
        return g;
    }

    /** Coordinates without the network: pom.properties inside the jar, or an earlier SHA-1 lookup. */
    Optional<Gav> coordinatesIfKnown(Archive jar) {
        Optional<Gav> bySha = gavs.get(jar);
        if (bySha != null && bySha.isPresent()) {
            return bySha;
        }
        return poms.computeIfAbsent(jar, OriginalSources::pomCoordinates);
    }

    private final Map<Archive, Optional<Gav>> poms = new ConcurrentHashMap<>();

    /** {@code META-INF/maven/<group>/<artifact>/pom.properties}; only that folder is walked. */
    static Optional<Gav> pomCoordinates(Archive jar) {
        Optional<Entry> maven = jar.find("META-INF/maven");
        if (maven.isEmpty()) {
            return Optional.empty();
        }
        for (Entry group : maven.get().children()) {
            for (Entry artifact : group.children()) {
                for (Entry f : artifact.children()) {
                    if (!f.name().equals("pom.properties")) {
                        continue;
                    }
                    try (InputStream in = f.open().openStream()) {
                        Properties props = new Properties();
                        props.load(in);
                        String g = props.getProperty("groupId");
                        String a = props.getProperty("artifactId");
                        String v = props.getProperty("version");
                        if (g != null && a != null && v != null) {
                            return Optional.of(new Gav(g.strip(), a.strip(), v.strip()));
                        }
                    } catch (IOException ignored) {
                        // try the next one
                    }
                }
            }
        }
        return Optional.empty();
    }

    // ------------------------------------------------------------------ filters

    /**
     * JD-GUI style filters: {@code +org +com.google -com}. The longest matching prefix decides;
     * a package that matches none is excluded.
     */
    public static boolean accepts(String filters, String packageName) {
        if (filters == null || packageName == null || packageName.isEmpty()) {
            return false;
        }
        int best = -1;
        boolean accept = false;
        for (String f : filters.trim().split("[\\s,;]+")) {
            if (f.length() < 2 || f.charAt(0) != '+' && f.charAt(0) != '-') {
                continue;
            }
            String prefix = f.substring(1);
            boolean match = packageName.equals(prefix) || packageName.startsWith(prefix + ".");
            if (match && prefix.length() > best) {
                best = prefix.length();
                accept = f.charAt(0) == '+';
            }
        }
        return accept;
    }

    static String packageOf(String internalName) {
        int s = internalName.lastIndexOf('/');
        return s < 0 ? "" : internalName.substring(0, s).replace('/', '.');
    }

    // ------------------------------------------------------------------ helpers

    private Optional<Entry> entryIn(Path sourcesJar, String internalName) {
        try {
            Archive a = mounted.computeIfAbsent(sourcesJar, p -> {
                try {
                    return lens.vfs().open(p);
                } catch (IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            });
            String outer = internalName;
            int d = outer.indexOf('$', outer.lastIndexOf('/') + 1);
            if (d > 0) {
                outer = outer.substring(0, d);
            }
            return a.find(outer + ".java");
        } catch (java.io.UncheckedIOException e) {
            return Optional.empty();
        }
    }

    private Path cachedJar(Gav g) {
        return lens.home().sourcesDir().resolve(g.path("sources"));
    }

    private Path missingMarker(Gav g) {
        return lens.home().sourcesDir().resolve("missing").resolve(g.toString().replace(':', '_'));
    }

    private static void touch(Path p) throws IOException {
        Files.createDirectories(p.getParent());
        Files.writeString(p, "");
    }

    private static Optional<Gav> parseGav(String s) {
        String[] p = s.split(":");
        return p.length == 3 ? Optional.of(new Gav(p[0], p[1], p[2])) : Optional.empty();
    }

    private static String trimSlash(String s) {
        return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
    }

    private static String sha1(Archive jar) throws IOException {
        Entry e = jar.entryInParent();
        try (InputStream in = e != null ? e.open().openStream() : Files.newInputStream(Path.of(jar.location()))) {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) {
                md.update(buf, 0, n);
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException ex) {
            throw new IOException(ex);
        }
    }

    private HttpResponse<InputStream> send(String url) throws IOException {
        HttpClient c = http;
        if (c == null) {
            c = HttpClient.newBuilder().proxy(ProxySelector.getDefault()).connectTimeout(Duration.ofSeconds(10))
                    .followRedirects(HttpClient.Redirect.NORMAL).build();
            http = c;
        }
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30))
                .header("User-Agent", "JavaLens").GET().build();
        try {
            return c.send(req, HttpResponse.BodyHandlers.ofInputStream());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted", ex);
        }
    }
}

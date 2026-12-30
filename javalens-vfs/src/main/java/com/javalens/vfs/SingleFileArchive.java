package com.javalens.vfs;

import com.javalens.api.vfs.ArchiveFormat;
import com.javalens.api.vfs.ByteSource;
import net.openhft.hashing.LongHashFunction;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Any single file that is neither a class file nor an archive: a {@code .java} source, a log, an
 * XML or properties file, an image… It holds one entry. A {@code .java} file is placed at the path
 * of its {@code package} declaration, as JD-GUI does. Nothing is read up front except the first
 * 64 KB of a {@code .java} file, so opening a big log is instant.
 */
final class SingleFileArchive extends TreeArchive {
    private static final Pattern PACKAGE = Pattern.compile(
            "^\\s*package\\s+([\\p{javaJavaIdentifierStart}][\\p{javaJavaIdentifierPart}.]*)\\s*;", Pattern.MULTILINE);
    private final Path file;
    private final long size;
    private final long lastModified;
    private final long hash;
    private final String entryPath;

    SingleFileArchive(Vfs vfs, Path file) throws IOException {
        super(vfs, file.getFileName().toString(), file.toAbsolutePath().toString(), null, null);
        this.file = file.toAbsolutePath();
        this.size = Files.size(file);
        this.lastModified = Files.getLastModifiedTime(file).toMillis();
        String name = file.getFileName().toString();
        String pkg = name.toLowerCase(Locale.ROOT).endsWith(".java") ? packageOf(file) : null;
        this.entryPath = pkg == null || pkg.isEmpty() ? name : pkg.replace('.', '/') + "/" + name;
        add(entryPath, size, 0);
        seal();
        setLayout(ArchiveFormat.FILE, List.of(""));
        String id = this.file + "|" + size + "|" + lastModified;
        this.hash = LongHashFunction.xx().hashBytes(id.getBytes(StandardCharsets.UTF_8));
    }

    /** The package declared in a Java source, or null; comments before it are skipped. */
    static String packageOf(Path file) {
        byte[] head = new byte[64 * 1024];
        int n = 0;
        try (InputStream in = Files.newInputStream(file)) {
            int r;
            while (n < head.length && (r = in.read(head, n, head.length - n)) > 0) {
                n += r;
            }
        } catch (IOException e) {
            return null;
        }
        String text = new String(head, 0, n, StandardCharsets.UTF_8)
                .replaceAll("(?s)/\\*.*?\\*/", " ")
                .replaceAll("//[^\\n]*", " ");
        Matcher m = PACKAGE.matcher(text);
        return m.find() ? m.group(1) : null;
    }

    /** The only entry's path. */
    String entryPath() {
        return entryPath;
    }

    /** Larger files would not be usable in an editor anyway; reading them whole keeps no handle open. */
    static final long MAX_BYTES = 512L << 20;

    @Override
    ByteSource openHandle(int handle) throws IOException {
        long now = Files.size(file);
        if (now > MAX_BYTES) {
            throw new IOException(file.getFileName() + " is " + (now >> 20) + " MB; files up to "
                    + (MAX_BYTES >> 20) + " MB can be opened");
        }
        return ByteSource.of(Files.readAllBytes(file));
    }

    @Override
    public long contentHash() {
        return hash;
    }

    @Override
    public long size() {
        return size;
    }

    @Override
    public long lastModified() {
        return lastModified;
    }
}

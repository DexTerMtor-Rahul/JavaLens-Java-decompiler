package com.javalens.vfs;

import com.javalens.api.vfs.ArchiveFormat;
import com.javalens.api.vfs.ByteSource;
import net.openhft.hashing.LongHashFunction;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * A single {@code .class} file opened on its own. Its sibling inner classes ({@code Outer$*.class})
 * are included, and entries are placed at their package path read from the class bytes.
 */
final class ClassFileArchive extends TreeArchive {
    private final List<Path> files = new ArrayList<>();
    private final long hash;
    private final long size;
    private final long lastModified;

    ClassFileArchive(Vfs vfs, Path file) throws IOException {
        super(vfs, file.getFileName().toString(), file.toAbsolutePath().toString(), null, null);
        String base = file.getFileName().toString();
        base = base.substring(0, base.length() - ".class".length());
        files.add(file);
        Path dir = file.toAbsolutePath().getParent();
        if (dir != null) {
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, base + "$*.class")) {
                for (Path p : ds) {
                    files.add(p);
                }
            }
        }
        long h = 0;
        long total = 0;
        for (int i = 0; i < files.size(); i++) {
            byte[] bytes = Files.readAllBytes(files.get(i));
            String internal = ClassNames.internalName(bytes);
            if (internal == null) {
                internal = files.get(i).getFileName().toString().replace(".class", "");
            }
            add(internal + ".class", bytes.length, i);
            h = h * 31 + LongHashFunction.xx().hashBytes(bytes);
            total += bytes.length;
        }
        seal();
        setLayout(ArchiveFormat.CLASS, List.of(""));
        this.hash = h;
        this.size = total;
        this.lastModified = Files.getLastModifiedTime(file).toMillis();
    }

    @Override
    ByteSource openHandle(int handle) throws IOException {
        return ByteSource.of(Files.readAllBytes(files.get(handle)));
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

package com.javalens.bench;

import com.javalens.api.vfs.Archive;
import com.javalens.vfs.FileByteSource;
import com.javalens.vfs.Vfs;
import com.javalens.vfs.VfsLimits;

import java.nio.file.Path;

/** Times archive opening, cold and warm, to find where "tree visible" time goes. */
public final class OpenProfile {
    public static void main(String[] args) throws Exception {
        Path jar = Path.of(args.length > 0 ? args[0] : "build/speed-gate/synthetic-50k.jar");
        for (int run = 0; run < 4; run++) {
            long t0 = System.nanoTime();
            Vfs vfs = new Vfs();
            long t1 = System.nanoTime();
            try (FileByteSource src = FileByteSource.open(jar)) {
                long t2 = System.nanoTime();
                var idx = com.javalens.vfs.ZipIndexAccess.read(src, VfsLimits.DEFAULT);
                long t3 = System.nanoTime();
                System.out.printf("run %d: new Vfs %d ms, open file %d ms, read central directory (%d entries) %d ms%n", run,
                        (t1 - t0) / 1_000_000, (t2 - t1) / 1_000_000, idx, (t3 - t2) / 1_000_000);
            }
            long t4 = System.nanoTime();
            try (Archive a = vfs.open(jar)) {
                long t5 = System.nanoTime();
                System.out.printf("        full open + tree: %d ms (%d entries)%n", (t5 - t4) / 1_000_000, a.allEntries().size());
            }
        }
    }
}

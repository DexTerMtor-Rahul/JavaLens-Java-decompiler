package com.javalens.vfs;

import com.javalens.api.vfs.ByteSource;
import net.openhft.hashing.LongHashFunction;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;
import java.util.zip.ZipException;

/**
 * Minimal ZIP reader over any {@link ByteSource}. Only the central directory is read up front,
 * so listing a 200 MB archive costs one small read. Entry data is located and inflated lazily.
 * Supports ZIP64 and archives with prepended data (JMOD headers, launcher stubs).
 */
public final class ZipIndex {
    private static final int EOCD_SIG = 0x06054b50;
    private static final int EOCD64_LOC_SIG = 0x07064b50;
    private static final int EOCD64_SIG = 0x06064b50;
    private static final int CEN_SIG = 0x02014b50;
    private static final int LOC_SIG = 0x04034b50;
    public static final int STORED = 0;
    public static final int DEFLATED = 8;

    private final ByteSource source;
    private final VfsLimits limits;
    private final String[] names;
    private final int[] methods;
    private final int[] flags;
    private final int[] crcs;
    private final long[] compressedSizes;
    private final long[] sizes;
    private final long[] localOffsets;
    private final long[] dataOffsets;
    private final long baseOffset;
    private final long centralDirectoryHash;

    private ZipIndex(ByteSource source, VfsLimits limits, int count, long baseOffset, long hash) {
        this.source = source;
        this.limits = limits;
        this.names = new String[count];
        this.methods = new int[count];
        this.flags = new int[count];
        this.crcs = new int[count];
        this.compressedSizes = new long[count];
        this.sizes = new long[count];
        this.localOffsets = new long[count];
        this.dataOffsets = new long[count];
        java.util.Arrays.fill(dataOffsets, -1);
        this.baseOffset = baseOffset;
        this.centralDirectoryHash = hash;
    }

    /** True when the first bytes look like a ZIP (local header, empty archive or JMOD header). */
    public static boolean looksLikeZip(byte[] header) {
        if (header.length >= 4 && header[0] == 'P' && header[1] == 'K'
                && (header[2] == 3 || header[2] == 5) && (header[3] == 4 || header[3] == 6)) {
            return true;
        }
        return header.length >= 8 && header[0] == 'J' && header[1] == 'M' && header[4] == 'P' && header[5] == 'K';
    }

    public static ZipIndex read(ByteSource source, VfsLimits limits) throws IOException {
        long size = source.size();
        if (size < 22) {
            throw new ZipException("Too small to be a ZIP archive");
        }
        int tailLen = (int) Math.min(size, 22 + 0xFFFF);
        byte[] tail = source.readBytes(size - tailLen, tailLen);
        int eocd = -1;
        for (int i = tailLen - 22; i >= 0; i--) {
            if (le32(tail, i) == EOCD_SIG) {
                int commentLen = le16(tail, i + 20);
                if (i + 22 + commentLen <= tailLen) {
                    eocd = i;
                    break;
                }
            }
        }
        if (eocd < 0) {
            throw new ZipException("End of central directory not found");
        }
        long eocdPos = size - tailLen + eocd;
        long total = le16(tail, eocd + 10);
        long cdSize = le32u(tail, eocd + 12);
        long cdOffset = le32u(tail, eocd + 16);
        long cdEnd = eocdPos;

        if (total == 0xFFFF || cdSize == 0xFFFFFFFFL || cdOffset == 0xFFFFFFFFL) {
            long locPos = eocdPos - 20;
            if (locPos >= 0) {
                byte[] loc = source.readBytes(locPos, 20);
                if (le32(loc, 0) == EOCD64_LOC_SIG) {
                    long declared64 = le64(loc, 8);
                    // Find the ZIP64 EOCD record; it sits right before the locator.
                    long eocd64Pos = locPos - 56;
                    byte[] rec = source.readBytes(eocd64Pos, 56);
                    if (le32(rec, 0) != EOCD64_SIG) {
                        rec = source.readBytes(declared64, 56);
                        eocd64Pos = declared64;
                        if (le32(rec, 0) != EOCD64_SIG) {
                            throw new ZipException("Bad ZIP64 end of central directory");
                        }
                    }
                    total = le64(rec, 32);
                    cdSize = le64(rec, 40);
                    cdOffset = le64(rec, 48);
                    cdEnd = eocd64Pos;
                }
            }
        }
        long cdStart = cdEnd - cdSize;
        if (cdStart < 0 || cdSize > Integer.MAX_VALUE) {
            throw new ZipException("Corrupt central directory");
        }
        long base = cdStart - cdOffset;
        if (total > limits.maxEntries()) {
            throw new ZipException("Archive has " + total + " entries; limit is " + limits.maxEntries());
        }
        byte[] cd = source.readBytes(cdStart, (int) cdSize);
        long hash = LongHashFunction.xx().hashBytes(cd);
        ZipIndex z = new ZipIndex(source, limits, (int) total, base, hash);
        z.parseCentralDirectory(cd);
        return z;
    }

    private void parseCentralDirectory(byte[] cd) throws ZipException {
        int p = 0;
        for (int i = 0; i < names.length; i++) {
            if (p + 46 > cd.length || le32(cd, p) != CEN_SIG) {
                throw new ZipException("Bad central directory entry " + i);
            }
            int flag = le16(cd, p + 8);
            int method = le16(cd, p + 10);
            int crc = le32(cd, p + 16);
            long comp = le32u(cd, p + 20);
            long uncomp = le32u(cd, p + 24);
            int nameLen = le16(cd, p + 28);
            int extraLen = le16(cd, p + 30);
            int commentLen = le16(cd, p + 32);
            long lho = le32u(cd, p + 42);
            String name = new String(cd, p + 46, nameLen, StandardCharsets.UTF_8);
            int ep = p + 46 + nameLen;
            int eEnd = ep + extraLen;
            while (ep + 4 <= eEnd) {
                int id = le16(cd, ep);
                int sz = le16(cd, ep + 2);
                if (id == 0x0001) {
                    int q = ep + 4;
                    if (uncomp == 0xFFFFFFFFL && q + 8 <= ep + 4 + sz) {
                        uncomp = le64(cd, q);
                        q += 8;
                    }
                    if (comp == 0xFFFFFFFFL && q + 8 <= ep + 4 + sz) {
                        comp = le64(cd, q);
                        q += 8;
                    }
                    if (lho == 0xFFFFFFFFL && q + 8 <= ep + 4 + sz) {
                        lho = le64(cd, q);
                    }
                }
                ep += 4 + sz;
            }
            names[i] = sanitize(name);
            flags[i] = flag;
            methods[i] = method;
            crcs[i] = crc;
            compressedSizes[i] = comp;
            sizes[i] = uncomp;
            localOffsets[i] = lho;
            p += 46 + nameLen + extraLen + commentLen;
        }
    }

    /** Strips leading slashes and backslashes and refuses "..": names are never used as disk paths. */
    private static String sanitize(String name) {
        String n = name.replace('\\', '/');
        while (n.startsWith("/")) {
            n = n.substring(1);
        }
        if (n.contains("../") || n.equals("..")) {
            n = n.replace("../", "__/");
        }
        return n;
    }

    public int size() {
        return names.length;
    }

    public String name(int i) {
        return names[i];
    }

    public long uncompressedSize(int i) {
        return sizes[i];
    }

    public long compressedSize(int i) {
        return compressedSizes[i];
    }

    public int method(int i) {
        return methods[i];
    }

    /** CRC-32 of the entry's uncompressed data, from the central directory. */
    public int crc(int i) {
        return crcs[i];
    }

    public boolean isDirectory(int i) {
        return names[i].endsWith("/");
    }

    /** xxHash64 of the raw central directory: a cheap, stable content fingerprint. */
    public long centralDirectoryHash() {
        return centralDirectoryHash;
    }

    private long dataOffset(int i) throws IOException {
        long off = dataOffsets[i];
        if (off >= 0) {
            return off;
        }
        long lh = baseOffset + localOffsets[i];
        byte[] h = source.readBytes(lh, 30);
        if (le32(h, 0) != LOC_SIG) {
            throw new ZipException("Bad local header for " + names[i]);
        }
        off = lh + 30 + le16(h, 26) + le16(h, 28);
        dataOffsets[i] = off;
        return off;
    }

    /**
     * Content of entry {@code i}. STORED entries are zero-copy slices of the archive, whatever their
     * size; DEFLATED entries are inflated into memory after the size and ratio limits are checked
     * (a DEFLATED entry too big for memory has to go through {@link #openStream} to a file).
     */
    public ByteSource open(int i) throws IOException {
        if ((flags[i] & 1) != 0) {
            throw new ZipException("Encrypted entry not supported: " + names[i]);
        }
        long size = sizes[i];
        long comp = compressedSizes[i];
        long off = dataOffset(i);
        return switch (methods[i]) {
            case STORED -> source.slice(off, Math.min(comp, source.size() - off));
            case DEFLATED -> {
                if (size > limits.maxEntrySize()) {
                    throw new ZipException("Entry " + names[i] + " is " + size + " bytes; in-memory limit is " + limits.maxEntrySize());
                }
                checkRatio(i);
                yield ByteSource.of(inflate(source.readBytes(off, (int) comp), (int) size, names[i]));
            }
            default -> throw new ZipException("Unsupported compression method " + methods[i] + " for " + names[i]);
        };
    }

    /** The limits this index was read with (applied to archives found inside it too). */
    VfsLimits limits() {
        return limits;
    }

    /** True when entry {@code i} can be {@link #open opened} in memory; otherwise it must be streamed to a file. */
    public boolean fitsInMemory(int i) {
        return methods[i] != DEFLATED || sizes[i] <= limits.maxEntrySize();
    }

    private void checkRatio(int i) throws ZipException {
        long size = sizes[i];
        long comp = compressedSizes[i];
        if (size > limits.ratioFloor() && comp > 0 && size / comp > limits.maxRatio()) {
            throw new ZipException("Entry " + names[i] + " exceeds the compression ratio limit (possible zip bomb)");
        }
    }

    /**
     * Streams the entry's uncompressed data without holding it in memory (used to extract large
     * nested archives to the disk cache). Applies the ratio limit and the extraction size limit,
     * which is far above the in-memory one because nothing is kept on the heap.
     */
    public java.io.InputStream openStream(int i) throws IOException {
        if ((flags[i] & 1) != 0) {
            throw new ZipException("Encrypted entry not supported: " + names[i]);
        }
        long size = sizes[i];
        long comp = compressedSizes[i];
        if (size > limits.maxExtractSize()) {
            throw new ZipException("Entry " + names[i] + " is " + size + " bytes; extraction limit is " + limits.maxExtractSize());
        }
        long off = dataOffset(i);
        ByteSource raw = source.slice(off, Math.min(comp, source.size() - off));
        return switch (methods[i]) {
            case STORED -> raw.openStream();
            case DEFLATED -> {
                checkRatio(i);
                Inflater inf = new Inflater(true);
                yield new java.util.zip.InflaterInputStream(new java.io.BufferedInputStream(raw.openStream(), 1 << 16), inf, 1 << 16) {
                    @Override
                    public void close() throws IOException {
                        super.close();
                        inf.end();
                    }
                };
            }
            default -> throw new ZipException("Unsupported compression method " + methods[i] + " for " + names[i]);
        };
    }

    /**
     * Streams entry {@code i}, inflating only as much as is read (STORED entries are read in
     * place). Reading just the start of a class file this way skips inflating the rest. Close the
     * stream: it holds a pooled inflater.
     */
    public java.io.InputStream openLazy(int i) throws IOException {
        if ((flags[i] & 1) != 0) {
            throw new ZipException("Encrypted entry not supported: " + names[i]);
        }
        long size = sizes[i];
        long off = dataOffset(i);
        long comp = Math.min(compressedSizes[i], source.size() - off);
        return switch (methods[i]) {
            case STORED -> source.slice(off, comp).openStream();
            case DEFLATED -> {
                checkRatio(i);
                yield InflaterPool.stream(source, off, comp, size, names[i]);
            }
            default -> throw new ZipException("Unsupported compression method " + methods[i] + " for " + names[i]);
        };
    }

    private static byte[] inflate(byte[] compressed, int size, String name) throws ZipException {
        InflaterPool.Holder holder = InflaterPool.take();
        Inflater inf = holder.inflater;
        try {
            inf.setInput(compressed);
            byte[] out = new byte[size];
            int n = 0;
            while (n < size && !inf.finished()) {
                int r = inf.inflate(out, n, size - n);
                if (r == 0 && (inf.needsInput() || inf.needsDictionary())) {
                    break;
                }
                n += r;
            }
            if (n != size) {
                throw new ZipException("Entry " + name + " inflated to " + n + " bytes, expected " + size);
            }
            return out;
        } catch (DataFormatException e) {
            throw new ZipException("Corrupt data in " + name + ": " + e.getMessage());
        } finally {
            InflaterPool.give(holder);
        }
    }

    static int le16(byte[] b, int i) {
        return (b[i] & 0xFF) | (b[i + 1] & 0xFF) << 8;
    }

    static int le32(byte[] b, int i) {
        return (b[i] & 0xFF) | (b[i + 1] & 0xFF) << 8 | (b[i + 2] & 0xFF) << 16 | (b[i + 3] & 0xFF) << 24;
    }

    static long le32u(byte[] b, int i) {
        return le32(b, i) & 0xFFFFFFFFL;
    }

    static long le64(byte[] b, int i) {
        return le32u(b, i) | le32u(b, i + 4) << 32;
    }
}

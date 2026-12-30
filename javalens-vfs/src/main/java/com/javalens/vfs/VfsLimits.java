package com.javalens.vfs;

/**
 * Guards against hostile archives: zip bombs, huge entries and absurd nesting.
 *
 * @param maxEntrySize      largest compressed entry we will inflate into memory
 * @param maxExtractSize    largest compressed entry we will stream to a file (a big nested WAR is
 *                          extracted to the disk cache, never held in memory); free disk space is
 *                          checked as well
 * @param maxRatio          largest compression ratio accepted for entries above {@code ratioFloor}
 * @param ratioFloor        entries smaller than this skip the ratio check
 * @param maxDepth          deepest nesting of archives inside archives
 * @param maxEntries        most entries accepted in one archive
 */
public record VfsLimits(long maxEntrySize, long maxExtractSize, int maxRatio, long ratioFloor, int maxDepth, int maxEntries) {

    private static final long DEFAULT_EXTRACT = 32L << 30;

    public static final VfsLimits DEFAULT = new VfsLimits(1L << 30, DEFAULT_EXTRACT, 1000, 16L << 20, 8, 2_000_000);

    /** Limits with the default extraction cap. */
    public VfsLimits(long maxEntrySize, int maxRatio, long ratioFloor, int maxDepth, int maxEntries) {
        this(maxEntrySize, DEFAULT_EXTRACT, maxRatio, ratioFloor, maxDepth, maxEntries);
    }
}

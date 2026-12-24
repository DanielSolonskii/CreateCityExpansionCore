package com.example.examplemod.physics;

import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import java.util.Arrays;

/**
 * Two conservative projections of the XZ footprint. Each bit represents a
 * position in the container's ordered list, modulo 64. Aliases only add
 * candidates. The caller must still check the live 3D bounds with Sable.
 */
public final class SableGrid {
    public interface Holder { SableGrid ccec$grid(); }

    private static final int BINS = 128;
    private final long[] x = new long[BINS], z = new long[BINS];
    private int size = -1;
    public long queries, checks, possible, verified, mismatches;

    public void invalidate() { size = -1; }
    boolean ready(int count) { return count == size; }

    void reset() {
        invalidate();
        Arrays.fill(x, 0);
        Arrays.fill(z, 0);
    }

    void add(int index, BoundingBox3dc box) {
        mark(x, box.minX(), box.maxX(), 1L << index);
        mark(z, box.minZ(), box.maxZ(), 1L << index);
    }

    void finish(int count) { size = count; }

    long candidates(BoundingBox3dc box) {
        return mask(x, box.minX(), box.maxX()) & mask(z, box.minZ(), box.maxZ());
    }

    private static boolean wide(double min, double max) {
        return !(min >= Integer.MIN_VALUE && max <= Integer.MAX_VALUE && min <= max)
                || max - min >= 32 * (BINS - 1);
    }

    private static int cell(double value) { return (int)Math.floor(value / 32.0); }

    private static void mark(long[] bins, double min, double max, long bit) {
        if (wide(min, max)) {
            for (int i = 0; i < BINS; i++) bins[i] |= bit;
            return;
        }
        for (int i = cell(min), end = cell(max); i <= end; i++) bins[i & (BINS - 1)] |= bit;
    }

    private static long mask(long[] bins, double min, double max) {
        if (wide(min, max)) return -1L;
        long bits = 0;
        for (int i = cell(min), end = cell(max); i <= end; i++) bits |= bins[i & (BINS - 1)];
        return bits;
    }
}

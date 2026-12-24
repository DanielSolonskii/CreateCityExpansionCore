package com.example.examplemod.physics;

/** Rolling window per loaded body. No entity references or world persistence. */
public final class SableTiming {
    public interface Holder { SableTiming ccec$timing(); }
    private static final int WINDOW = 100;
    private final long[] nanos = new long[WINDOW];
    private final int[] candidates = new int[WINDOW];
    private int tick;
    private long total;
    private int hits;

    private int advance(int now) {
        int age = now - tick;
        if (age < 0 || age > WINDOW) tick = now - WINDOW;
        while (tick != now) {
            int i = Math.floorMod(++tick, WINDOW);
            total -= nanos[i];
            hits -= candidates[i];
            nanos[i] = 0;
            candidates[i] = 0;
        }
        return Math.floorMod(now, WINDOW);
    }
    public void record(int now, long elapsed) {
        nanos[advance(now)] += elapsed;
        total += elapsed;
    }
    void candidate(int now) {
        candidates[advance(now)]++;
        hits++;
    }
    double millis(int now) { advance(now); return total / 1_000_000.0; }
    int hits(int now) { advance(now); return hits; }
}

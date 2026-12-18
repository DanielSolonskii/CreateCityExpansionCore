package com.example.examplemod.client;

import java.util.Arrays;
import java.util.concurrent.ThreadLocalRandom;

/** One bounded sample reservoir per reporting interval. Stalls are counted across every frame. */
final class FrameMetrics {
    private final int[] micros = new int[4096];
    private int frames, stalls, halfSecond, second;

    record Sample(int frames, int lowFps, int p95, int p99, int stalls, int halfSecond, int second) {}

    void add(long nanos) {
        int us = (int) Math.clamp(nanos / 1_000L, 1, 60_000_000);
        if (us >= 100_000) stalls++;
        if (us >= 500_000) halfSecond++;
        if (us >= 1_000_000) second++;
        int slot = frames < micros.length ? frames : ThreadLocalRandom.current().nextInt(frames + 1);
        if (slot < micros.length) micros[slot] = us;
        frames++;
    }

    Sample snapshot() {
        int n = Math.min(frames, micros.length);
        if (n == 0) return new Sample(0, 0, 0, 0, 0, 0, 0);
        int[] sorted = Arrays.copyOf(micros, n);
        Arrays.sort(sorted);
        int slowest = (n + 99) / 100;
        long total = 0;
        for (int i = n - slowest; i < n; i++) total += sorted[i];
        // 1% low is the reciprocal of the mean duration of the slowest 1% of sampled frames.
        int low = Math.min(2000, (int) Math.round(1_000_000d * slowest / total));
        return new Sample(Math.min(frames, 999999), low, sorted[(95*n-1)/100] / 1000,
            sorted[(99*n-1)/100] / 1000, Math.min(stalls, 100000), Math.min(halfSecond, 100000),
            Math.min(second, 100000));
    }

    void reset() { frames = stalls = halfSecond = second = 0; }
}

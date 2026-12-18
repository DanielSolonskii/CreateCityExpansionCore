package com.example.examplemod.auth;

import com.simibubi.create.Create;
import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.common.util.FakePlayer;

/** Fixed memory, one capture per minute. All work except the tick sample is off the hot path. */
final class ServerHealth {
    static final UUID SYSTEM = new UUID(0, 0);
    private final int[] samples = new int[2048];
    private long started = System.nanoTime(), previousGc = gcMillis();
    private int count;
    private int newChunks;
    private volatile int cpuPercent = -1;
    private volatile long cpuMeasuredAt;

    private static long gcMillis() {
        try {
            long sum = 0;
            for (var collector : ManagementFactory.getGarbageCollectorMXBeans())
                sum += Math.max(0, collector.getCollectionTime());
            return sum;
        } catch (RuntimeException | LinkageError unavailable) { return 0; }
    }

    private static int cpu() {
        try {
            if (ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean bean) {
                double load = bean.getProcessCpuLoad();
                if (load >= 0 && load <= 1) return (int)Math.round(load * 100);
            }
        } catch (RuntimeException | LinkageError unavailable) { /* Optional on stripped runtimes. */ }
        return -1;
    }

    void refreshCpu() {
        // JVM process load can require OS calls. Sample from the existing background worker.
        cpuPercent = cpu();
        cpuMeasuredAt = System.nanoTime();
    }

    static int loadedCount(Iterable<?> loaded, int remaining) {
        // Vanilla's entity lookup wraps a sized collection. Custom implementations may not.
        long size = loaded.spliterator().getExactSizeIfKnown();
        if (size >= 0) return (int)Math.min(remaining, size);
        int n = 0;
        for (var ignored : loaded) if (++n >= remaining) break;
        return n;
    }

    static int percentile(int[] sorted, int length, int percent) {
        return sorted[(length * percent + 99) / 100 - 1];
    }

    void chunkGenerated() {
        if (newChunks < 999999) newChunks++;
    }

    private static int packetRate(double packets) {
        return Double.isFinite(packets) && packets >= 0 ? (int)Math.min(999999, Math.round(packets)) : -1;
    }

    String loadDetail(int trains, int tracks, double received, double sent) {
        int generated = newChunks;
        newChunks = 0;
        // Block tickers, kinetic networks, save duration and world size lack cheap public counters.
        return TelemetryWindow.fields(Math.clamp(trains, -1, 999999), Math.clamp(tracks, -1, 999999),
            -1, -1, generated, packetRate(received), packetRate(sent), -1, -1);
    }

    private String captureLoad(MinecraftServer server) {
        int trains = -1, tracks = -1;
        try {
            var railways = Create.RAILWAYS.sided(server.overworld());
            trains = railways.trains.size();
            tracks = railways.trackNetworks.size();
        } catch (RuntimeException | LinkageError unavailable) { /* Optional Create counters. */ }
        double received = -1, sent = -1;
        try {
            var players = server.getPlayerList().getPlayers();
            // Report the sum of vanilla smoothed rates per 20 ticks. Never publish partial totals.
            if (players.size() <= 1024) {
                received = sent = 0;
                for (var player : players) {
                    if (player instanceof FakePlayer) continue;
                    var connection = player.connection.getConnection();
                    received += connection.getAverageReceivedPackets();
                    sent += connection.getAverageSentPackets();
                }
            }
        } catch (RuntimeException | LinkageError unavailable) { received = sent = -1; }
        return loadDetail(trains, tracks, received, sent);
    }

    void tick(MinecraftServer server, long now, long work) {
        samples[count++ % samples.length] = (int)Math.clamp(Math.round(work / 1_000_000d), 0, 99999);
        long elapsed = now - started;
        if (elapsed < TimeUnit.MINUTES.toNanos(1)) return;
        int n = Math.min(count, samples.length);
        int rate = (int)Math.clamp(Math.round(count * 10_000_000_000d / elapsed), 0, 9999);
        count = 0;
        started = now;
        ServerTelemetryBridge.emit("SERVER_LOAD", SYSTEM, null, captureLoad(server));
        Arrays.sort(samples, 0, n);
        long gc = gcMillis();
        int paused = (int)Math.clamp(gc - previousGc, 0, 9999999);
        previousGc = gc;
        Runtime runtime = Runtime.getRuntime();
        int heap = (int)Math.clamp((runtime.totalMemory() - runtime.freeMemory()) >> 20, 0, 99999999);
        int chunks = 0, entities = 0;
        for (var level : server.getAllLevels()) {
            chunks = Math.min(9999999, chunks + level.getChunkSource().getLoadedChunksCount());
            // Only already-loaded entities, with a hard work cap even on overloaded servers.
            if (entities < 100000) entities += loadedCount(level.getAllEntities(), 100000 - entities);
        }
        int load = now - cpuMeasuredAt <= TimeUnit.SECONDS.toNanos(30) ? cpuPercent : -1;
        ServerTelemetryBridge.emit("SERVER_PERF", SYSTEM, null, TelemetryWindow.fields(rate,
            percentile(samples, n, 50), percentile(samples, n, 95), percentile(samples, n, 99),
            heap, load, paused, chunks, entities));
    }
}

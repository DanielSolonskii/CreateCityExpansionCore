package com.example.examplemod.client;

public final class FrameMetricsCheck {
    public static void main(String[] args) {
        if (GpuMetrics.family("GPU_NVIDIA", "NVIDIA GeForce RTX 4070/PCIe/SSE2") != 1 ||
            GpuMetrics.family("GPU_NVIDIA", "GeForce GTX 1060") != 2 ||
            GpuMetrics.family("GPU_AMD", "AMD Radeon RX 580 Series") != 3 ||
            GpuMetrics.family("GPU_INTEL", "Intel(R) Arc(TM) Graphics") != 4 ||
            GpuMetrics.family("GPU_INTEL", "Intel(R) Iris(R) Xe Graphics") != 5 ||
            GpuMetrics.family("GPU_INTEL", "Intel(R) UHD Graphics") != 6 ||
            GpuMetrics.family("GPU_AMD", "GeForce GTX 1060") != 0 ||
            GpuMetrics.family("GPU_OTHER", "unknown") != 0 ||
            GpuMetrics.family("GPU_INTEL", null) != 0)
            throw new AssertionError("Unexpected GPU classification");
        int gib = 1024 * 1024;
        if (GpuMetrics.dedicatedMemoryBucket(0) != 0 || GpuMetrics.dedicatedMemoryBucket(-1) != 0 ||
            GpuMetrics.dedicatedMemoryBucket(8 * gib) != 8 || GpuMetrics.dedicatedMemoryBucket(8 * gib + 1) != 12 ||
            GpuMetrics.dedicatedMemoryBucket(32 * gib) != 32 || GpuMetrics.dedicatedMemoryBucket(48 * gib) != 0)
            throw new AssertionError("Unexpected VRAM bucket");
        FrameMetrics metrics = new FrameMetrics();
        for (int i = 0; i < 197; i++) metrics.add(10_000_000);
        metrics.add(100_000_000);
        metrics.add(500_000_000);
        metrics.add(1_000_000_000);
        var sample = metrics.snapshot();
        if (sample.frames() != 200 || sample.p95() != 10 || sample.p99() != 100 ||
            sample.lowFps() != 1 || sample.stalls() != 3 || sample.halfSecond() != 2 || sample.second() != 1)
            throw new AssertionError(sample);
        metrics.reset();
        if (metrics.snapshot().frames() != 0) throw new AssertionError("Session counters leaked");
        for (int i = 0; i < 10000; i++) metrics.add(12_500_000);
        sample = metrics.snapshot();
        if (sample.lowFps() != 80 || sample.frames() != 10000 || sample.stalls() != 0)
            throw new AssertionError(sample);
    }
}

package com.example.examplemod.client;

import java.util.Locale;

/** Match only broad product families. Keep the driver-provided renderer text local. */
final class GpuMetrics {
    private GpuMetrics() {}

    static int family(String vendorCode, String renderer) {
        if (renderer == null) return 0;
        String text = renderer.toLowerCase(Locale.ROOT).replace("(r)", "").replace("(tm)", "");
        return switch (vendorCode) {
            case "GPU_NVIDIA" -> text.contains("geforce rtx") ? 1 : text.contains("geforce gtx") ? 2 : 0;
            case "GPU_AMD" -> text.contains("radeon rx") ? 3 : 0;
            case "GPU_INTEL" -> text.contains("intel arc") ? 4 : text.contains("intel iris") ? 5 :
                text.contains("intel uhd") ? 6 : 0;
            default -> 0;
        };
    }

    static int dedicatedMemoryBucket(int kib) {
        if (kib <= 0) return 0;
        for (int gib : new int[]{2, 4, 6, 8, 12, 16, 24, 32}) {
            if (kib <= gib * 1024 * 1024) return gib;
        }
        return 0;
    }
}

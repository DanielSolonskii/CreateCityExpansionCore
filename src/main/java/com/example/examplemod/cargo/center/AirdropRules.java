package com.example.examplemod.cargo.center;

public final class AirdropRules {
    private AirdropRules() {}

    public static final int CAPACITY = 4;
    static final long COOLDOWN = 600_000L;
    static final long ETA = 60_000L;
    static final long DESCENT = 10_000L;

    public static long fee(long goods) {
        return Math.max(10L, Math.ceilDiv(goods, 10L));
    }

    public static int slots(int quantity, int stackSize) {
        if (quantity < 1 || stackSize < 1) throw new IllegalArgumentException("master_cart_invalid");
        return Math.ceilDiv(quantity, stackSize);
    }

    static double altitude(long remaining) {
        return 80 * Math.clamp(remaining / (double) DESCENT, 0, 1);
    }
}

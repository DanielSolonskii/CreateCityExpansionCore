package com.example.examplemod.outpost;

import java.util.UUID;

/** Server time for political decisions, game ticks for combat. */
final class OutpostRules {
    static final long HOUR = 3_600_000L;
    static final long TRUCE = 48 * HOUR, NOTICE = 24 * HOUR, PRODUCTION = HOUR / 2;
    static final int HOLD = 60 * 20, DEADLINE = 30 * 60 * 20, PARTY = 5;

    static boolean eligible(OutpostSite site, UUID city, UUID country, long now) {
        if (city == null || site.own(city, country) || now < site.protectedUntil) return false;
        return !site.occupied() || (city.equals(site.challenger)
                && java.util.Objects.equals(country, site.challengerState)
                && now >= site.opens && now < site.closes);
    }

    static int slots(int level) { return level >= 4 ? 2 : level >= 2 ? 1 : 0; }

    static int progress(int hold, boolean present, boolean contested) {
        if (!present) return 0;
        return contested ? hold : Math.min(HOLD, hold + 1);
    }

    static int installCost(OutpostSite site, int bit) {
        if (bit != 1 && bit != 2 || site.active(bit)) return -1;
        if ((site.damaged & bit) != 0) return site.damaged == 3 ? 0 : 6;
        return Integer.bitCount(site.fitted) < slots(site.level) ? 12 : -1;
    }

    static int health(int level, int fighters) {
        return (100 + 35 * (level - 1)) * (3 + Math.clamp(fighters, 1, PARTY)) / 4;
    }

    static boolean aligned(double x, double z, int post) {
        double dx = x - (post % 2 == 0 ? -9 : 9);
        double dz = z - (post < 2 ? 0 : 9);
        return dx * dx + dz * dz <= 2.4 * 2.4;
    }
}

package com.example.examplemod.client;

import java.util.Objects;
import java.util.UUID;

/** A snapshot refresh, rename or plot seam within the same territory is not an arrival. */
final class TerritoryArrival {
    private static final long SETTLE_MS = 180, COOLDOWN_MS = 850, SHOW_MS = 2600;
    private UUID current, candidate;
    private boolean initialized, showing;
    private long changedAt, enteredAt;

    void reset() {
        current = candidate = null;
        initialized = showing = false;
    }

    /** Null denotes wilderness. The first valid snapshot seeds the state without notifying. */
    boolean observe(UUID id, long now) {
        if (!initialized) {
            current = candidate = id;
            initialized = true;
            return false;
        }
        if (!Objects.equals(candidate, id)) {
            candidate = id;
            changedAt = now;
        }
        if (Objects.equals(current, id) || now - changedAt < SETTLE_MS
                || showing && now - enteredAt < COOLDOWN_MS) return false;
        current = id;
        enteredAt = now;
        showing = true;
        return true;
    }

    double visible(long now) {
        long age = now - enteredAt;
        if (!showing || age <= 0 || age >= SHOW_MS || !Objects.equals(candidate, current)) return 0;
        return Math.min(1, Math.min(age / 140d, (SHOW_MS - age) / 300d));
    }
}

package com.example.examplemod.machine;

import java.util.Objects;

/** Only percentage-only updates may wait for the next half-second sample. */
public final class ProgressSync {
    private long last;
    public boolean send(long now, MachineTelemetry old, MachineTelemetry next, boolean inventoryChanged) {
        if (!inventoryChanged && old.equals(next)) return false;
        var a = old.production();
        var b = next.production();
        if (!inventoryChanged && now >= last && now - last < 10 && next.state().equals("RUNNING")
                && next.state().equals(old.state()) && next.status() == old.status()
                && old.assembled() == next.assembled() && old.tier() == next.tier()
                && Objects.equals(old.product(), next.product()) && old.power().equals(next.power())
                && a.stored() == b.stored() && a.capacity() == b.capacity()
                && a.perMinute() == b.perMinute() && a.cycleSeconds() == b.cycleSeconds()
                && b.progress() > a.progress()) return false;
        last = now;
        return true;
    }
}

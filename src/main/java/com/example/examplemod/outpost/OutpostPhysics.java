package com.example.examplemod.outpost;

import net.minecraft.server.level.ServerLevel;
import net.neoforged.fml.ModList;

/**
 * One rotational degree of freedom per encounter. State and impulses are in radians
 * and seconds, driven exclusively by the server's 20 Hz encounter clock.
 */
public final class OutpostPhysics implements AutoCloseable {
    private static final int SUBSTEPS = 4;
    private static final double DT = 1.0 / (20 * SUBSTEPS);
    private static final double SHIELD_OPEN = 1.4;
    private static final double CHAIN_LENGTH = 1.6;
    private final boolean spider;
    private OutpostRotor rotor;
    private double angle;
    private double speed;
    private double pendingKick;
    private boolean closed;

    /** Standalone deterministic simulation, also used without optional mods. */
    public OutpostPhysics(boolean spider) {
        this.spider = spider;
    }

    public OutpostPhysics(ServerLevel level, boolean spider) {
        this(spider);
        if (level == null || Boolean.getBoolean("ccec.outpost.disableSable")) return;
        try {
            if (ModList.get().getModContainerById("sable")
                    .filter(mod -> "2.0.6".equals(mod.getModInfo().getVersion().toString())).isPresent()) {
                rotor = SableOutpostPhysics.open(level);
            }
        } catch (RuntimeException | LinkageError failure) {
            warn(failure);
        }
    }

    public boolean usingSable() {
        return rotor != null;
    }

    /** Accumulate a bounded hit or a signed kick from a change of travel direction. */
    public void impulse(double strength) {
        if (closed || !Double.isFinite(strength)) return;
        pendingKick = Math.clamp(pendingKick + strength, -1.5, 1.5);
    }

    public double step(boolean vulnerable, boolean charging) {
        if (closed) return angle;
        if (rotor != null) {
            try {
                advance(rotor, vulnerable, charging);
                return angle;
            } catch (RuntimeException | LinkageError failure) {
                releaseRotor();
                warn(failure);
            }
        }
        advance(null, vulnerable, charging);
        return angle;
    }

    private void advance(OutpostRotor body, boolean vulnerable, boolean charging) {
        // Commit only after the entire tick succeeds. A failed native tick can
        // then be replayed locally without losing momentum or applying a hit twice.
        double a = angle;
        double w = speed;
        double kick = pendingKick * (spider ? 2.25 : 5.5);
        double min = spider ? -1.0 : 0.0;
        double max = spider ? 1.0 : 1.5;
        if (body != null) body.beginTick();
        for (int i = 0; i < SUBSTEPS; i++) {
            double moving = w + (i == 0 ? kick : 0.0);
            double acceleration;
            if (spider) {
                // A suspended hopper swings freely. The winch brakes when exposed.
                double damping = vulnerable ? 2.8 : charging ? 0.35 : 0.8;
                acceleration = -(9.81 / CHAIN_LENGTH) * StrictMath.sin(a) - damping * moving;
            } else {
                // A torsion spring drives the shield. Brace harder before firing.
                double target = vulnerable ? SHIELD_OPEN : 0.0;
                acceleration = (charging ? 196 : 144) * (target - a) - 19 * moving;
            }
            double limit = spider ? 3.2 : 8.0;
            double next = Math.clamp(moving + acceleration * DT, -limit, limit);
            // Stop at the mechanical travel limits, including after repeated hits.
            next = Math.clamp(next, (min - a) / DT, (max - a) / DT);
            if (body == null) {
                w = next;
                a += w * DT;
            } else {
                body.rotate(next - w, DT);
                w = body.speed();
                a = body.angle();
                if (!Double.isFinite(a) || !Double.isFinite(w) || a < min - 0.05 || a > max + 0.05
                        || Math.abs(w - next) > 0.25) {
                    throw new IllegalStateException("Outpost rotor failed its motion limits");
                }
            }
        }
        if (body != null) body.endTick();
        angle = Math.clamp(a, min, max);
        speed = w;
        pendingKick = 0;
    }

    @Override
    public void close() {
        closed = true;
        releaseRotor();
    }

    private void releaseRotor() {
        OutpostRotor active = rotor;
        rotor = null;
        if (active == null) return;
        try {
            active.close();
        } catch (RuntimeException | LinkageError failure) {
            warn(failure);
        }
    }

    private static void warn(Throwable failure) {
        System.getLogger(OutpostPhysics.class.getName()).log(System.Logger.Level.WARNING,
                "Outpost Sable rotor unavailable, using local motion", failure);
    }

    /** Keeps optional Sable types out of the encounter's class signatures. */
    interface OutpostRotor {
        void beginTick();
        void rotate(double impulse, double seconds);
        double angle();
        double speed();
        void endTick();
        void close();
    }
}

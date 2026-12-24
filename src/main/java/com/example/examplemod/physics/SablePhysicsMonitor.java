package com.example.examplemod.physics;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.ActiveSableCompanion;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;

public final class SablePhysicsMonitor {
    enum Mode { FAST, VERIFY, STOCK }
    static final boolean SUPPORTED = ModList.get().getModContainerById("sable")
            .map(mod -> mod.getModInfo().getVersion().toString())
            .filter(version -> version.equals("2.0.5") || version.equals("2.0.6")).isPresent();
    static Mode mode = SUPPORTED ? Mode.FAST : Mode.STOCK;

    private SablePhysicsMonitor() {}
    public static boolean enabled() { return SUPPORTED && mode != Mode.STOCK; }

    public static Iterable<SubLevel> nearby(SableGrid grid, List<ServerSubLevel> bodies,
            BoundingBox3dc box, int tick, ActiveSableCompanion helper, Level level,
            Operation<Iterable<SubLevel>> original) {
        int count = bodies.size();
        grid.queries++;
        grid.possible += count;
        long bits = -1L;
        // A short linear scan is cheaper than building an index in a quiet world.
        if (count >= 8) {
            if (!grid.ready(count)) {
                grid.reset();
                for (int i = 0; i < count; i++) grid.add(i, bodies.get(i).boundingBox());
                grid.finish(count);
            }
            bits = grid.candidates(box);
        }
        List<SubLevel> matches = null;
        for (int start = 0; start < count && bits != 0; start += 64) {
            for (long mask = bits; mask != 0; mask &= mask - 1) {
                int i = start + Long.numberOfTrailingZeros(mask);
                if (i >= count) break;
                var body = bodies.get(i);
                grid.checks++;
                if (!body.boundingBox().intersects(box)) continue;
                if (matches == null) matches = new ArrayList<>(2);
                matches.add(body);
            }
        }
        if (matches == null) matches = List.of();
        if (mode == Mode.VERIFY || (grid.queries & 1023) == 1) {
            grid.verified++;
            var expected = new ArrayList<SubLevel>();
            original.call(helper, level, box).forEach(expected::add);
            if (!matches.equals(expected)) {
                grid.mismatches++;
                mode = Mode.STOCK;
                LogUtils.getLogger().error("Sable collision candidate mismatch in {}. Restoring stock search", level.dimension());
                return expected;
            }
        }
        for (int i = 0; i < matches.size(); i++) {
            if (matches.get(i) instanceof SableTiming.Holder holder) holder.ccec$timing().candidate(tick);
        }
        return matches;
    }
}

package com.example.examplemod.multiblock;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/** Lazy per-controller coordinates. Failed orientations usually touch only the first few cells. */
public final class PlanPositions {
    private final Entry[] entries = new Entry[BlueprintCatalog.Tier.values().length * 6];
    private record Entry(BlueprintCatalog.Plan plan, BlockPos origin, BlockPos[] positions) {}

    public BlockPos at(BlueprintCatalog.Plan plan, BlockPos origin, Direction face, int index) {
        int slot = plan.tier().ordinal() * 6 + face.ordinal();
        var entry = entries[slot];
        if (entry == null || entry.plan != plan || !origin.equals(entry.origin)) {
            entries[slot] = entry = new Entry(plan, origin.immutable(), new BlockPos[plan.parts().size()]);
        }
        var result = entry.positions[index];
        if (result == null) {
            result = plan.worldPosition(plan.parts().get(index).position(), origin, face);
            entry.positions[index] = result;
        }
        return result;
    }
}

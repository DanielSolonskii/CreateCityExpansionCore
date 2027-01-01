package com.example.examplemod.territory;

import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.StructureTransform;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** A newly claimed machine may put its blocks back, without acquiring actor rights. */
public interface ContraptionReturn {
    BlockPos ccec$unclaimedBase();

    static BlockPos source(ServerLevel level, Contraption body, StructureTransform transform) {
        if (!(body instanceof ContraptionReturn saved)) return null;
        var base = saved.ccec$unclaimedBase();
        if (base == null || body.anchor == null || !level.hasChunkAt(base)
                || CreateAction.domain(level, base) == null) return null;
        for (var local : body.getBlocks().keySet()) {
            var pos = transform.apply(local);
            if (!pos.equals(body.anchor.offset(local)) || !level.hasChunkAt(pos)
                    || !LandGuard.sameDomain(level, base, pos) || !level.getBlockState(pos).canBeReplaced()
                    || level.getBlockEntity(pos) != null) return null;
        }
        return base;
    }
}

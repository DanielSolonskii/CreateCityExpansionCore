package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandEditScope;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.simibubi.create.content.equipment.zapper.terrainzapper.TerrainTools;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;

import java.util.List;

@Mixin(TerrainTools.class)
public abstract class CreateTerrainGuardMixin {
    @WrapMethod(method = "run")
    private void ccec$boundBrush(Level level, List<BlockPos> targets, Direction facing, BlockState paint,
                                 CompoundTag data, Player user, Operation<Void> original) {
        if (!(level instanceof ServerLevel server)) {
            original.call(level, targets, facing, paint, data, user);
            return;
        }
        if (!(user instanceof ServerPlayer player)) return;
        try (var ignored = LandEditScope.tool(player)) {
            // Validate before the first block or NBT write. Flatten can additionally write
            // outside the sampled points, so retain the scope until it has finished.
            for (var pos : targets) if (!LandEditScope.permits(server, pos)) return;
            original.call(level, targets, facing, paint, data, user);
        }
    }
}

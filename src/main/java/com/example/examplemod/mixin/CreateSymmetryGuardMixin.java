package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandEditScope;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.simibubi.create.content.equipment.symmetryWand.SymmetryWandItem;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(SymmetryWandItem.class)
public abstract class CreateSymmetryGuardMixin {
    // Preflight before Create consumes the first item, damages tools or issues drops.
    @Unique
    private static boolean ccec$allowsMirrors(ServerLevel level, ItemStack wand, BlockPos source, BlockState state) {
        if (!SymmetryWandItem.isEnabled(wand) || !LandEditScope.permits(level, source)) return false;
        for (var target : SymmetryWandItem.getMirror(wand).process(source, state).keySet()) {
            if (!LandEditScope.permits(level, target)) return false;
        }
        return true;
    }

    @WrapMethod(method = "apply")
    private static void ccec$mirrorPlacement(Level level, ItemStack wand, Player user, BlockPos pos, BlockState state,
                                              Operation<Void> original) {
        if (!(level instanceof ServerLevel server)) {
            original.call(level, wand, user, pos, state);
            return;
        }
        if (!(user instanceof ServerPlayer player)) return;
        try (var ignored = LandEditScope.tool(player)) {
            if (ccec$allowsMirrors(server, wand, pos, state)) original.call(level, wand, user, pos, state);
        }
    }

    @WrapMethod(method = "remove")
    private static void ccec$mirrorRemoval(Level level, ItemStack wand, Player user, BlockPos pos, Operation<Void> original) {
        if (!(level instanceof ServerLevel server)) {
            original.call(level, wand, user, pos);
            return;
        }
        if (!(user instanceof ServerPlayer player)) return;
        try (var ignored = LandEditScope.tool(player)) {
            if (ccec$allowsMirrors(server, wand, pos, Blocks.AIR.defaultBlockState())) original.call(level, wand, user, pos);
        }
    }
}

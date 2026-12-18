package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandGuard;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.neoforge.fluids.FluidInteractionRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = FluidInteractionRegistry.class, remap = false)
abstract class LandFluidInteractionMixin {
    // Contact reactions (water turning adjacent lava into obsidian) happen without flow.
    // The later placement event reports the lava position as both source and target.
    @WrapOperation(method = "canInteract", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/fluids/FluidInteractionRegistry$HasFluidInteraction;test(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/material/FluidState;)Z"))
    private static boolean ccec$filterReaction(FluidInteractionRegistry.HasFluidInteraction predicate, Level level,
                                               BlockPos pos, BlockPos neighbor, FluidState state, Operation<Boolean> test) {
        return test.call(predicate, level, pos, neighbor, state) && LandGuard.canTransfer(level, neighbor, pos);
    }
}

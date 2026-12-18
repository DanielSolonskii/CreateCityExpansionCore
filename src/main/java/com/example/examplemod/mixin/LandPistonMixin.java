package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandGuard;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(PistonBaseBlock.class)
abstract class LandPistonMixin {
    // At PistonEvent.Pre a retracting head still blocks the resolver. Check the real
    // move plan after the head retracts, before any drops, pushes or sticky pulls.
    @WrapOperation(method = "moveBlocks", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/piston/PistonStructureResolver;resolve()Z"))
    private boolean ccec$resolveLandMove(PistonStructureResolver plan, Operation<Boolean> resolve,
                                         Level level, BlockPos piston) {
        if (!resolve.call(plan)) return false;
        if (level.isClientSide) return true;
        for (var pos : plan.getToDestroy()) {
            if (!LandGuard.sameDomain(level, piston, pos)) return false;
        }
        for (var pos : plan.getToPush()) {
            if (!LandGuard.sameDomain(level, piston, pos)
                    || !LandGuard.sameDomain(level, piston, pos.relative(plan.getPushDirection()))) return false;
        }
        return true;
    }
}

package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandGuard;
import com.llamalad7.mixinextras.sugar.Local;
import com.simibubi.create.content.fluids.transfer.FluidDrainingBehaviour;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = FluidDrainingBehaviour.class, remap = false)
abstract class LandHoseDrainingMixin {
    // Ownership can change after the search. Rebuild stale queues before removing even
    // flowing water, which Create can clear during a simulated drain.
    @Inject(method = "pullNext", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"),
            cancellable = true)
    private void ccec$validateHoseDrain(BlockPos root, boolean simulate, CallbackInfoReturnable<Boolean> result,
                                        @Local(ordinal = 1) BlockPos target) {
        var hose = (FluidDrainingBehaviour) (Object) this;
        if (!LandGuard.canTransfer(hose.getWorld(), hose.getPos(), target)) {
            hose.reset();
            result.setReturnValue(false);
        }
    }
}

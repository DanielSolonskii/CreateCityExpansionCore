package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FlowingFluid.class)
abstract class LandFluidMixin {
    @Inject(method = "canSpreadTo", at = @At("RETURN"), cancellable = true)
    private void ccec$allowFlow(BlockGetter world, BlockPos from, BlockState fromState, Direction direction,
                                BlockPos to, BlockState toState, FluidState target, Fluid fluid,
                                CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValueZ() && world instanceof ServerLevel level && !LandGuard.canTransfer(level, from, to)) {
            result.setReturnValue(false);
        }
    }
}

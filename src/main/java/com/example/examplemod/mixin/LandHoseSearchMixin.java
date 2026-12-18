package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandGuard;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.fluids.transfer.FluidManipulationBehaviour;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = FluidManipulationBehaviour.class, remap = false)
abstract class LandHoseSearchMixin {
    // Protected sources cannot enter the drain queue or count towards a bottomless supply.
    @WrapOperation(method = "search", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getFluidState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/material/FluidState;"))
    private FluidState ccec$boundFluidSearch(Level level, BlockPos target, Operation<FluidState> inspect) {
        var hose = (FluidManipulationBehaviour) (Object) this;
        return LandGuard.canTransfer(level, hose.getPos(), target)
                ? inspect.call(level, target) : Fluids.EMPTY.defaultFluidState();
    }
}

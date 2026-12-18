package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandGuard;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.fluids.transfer.FluidFillingBehaviour;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = FluidFillingBehaviour.class, remap = false)
abstract class LandHoseFillingMixin {
    // The fill solver treats the boundary as solid before dropResources and waterlogging.
    @WrapOperation(method = "getAtPos", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState ccec$guardHoseFill(Level level, BlockPos target, Operation<BlockState> inspect) {
        var hose = (FluidFillingBehaviour) (Object) this;
        return LandGuard.canTransfer(level, hose.getPos(), target)
                ? inspect.call(level, target) : Blocks.BEDROCK.defaultBlockState();
    }
}

package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandGuard;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** Make the concrete hose treat a foreign plot as solid during both the flood search and placement. */
@Pseudo
@Mixin(targets = "com.drmangotea.tfmg.content.machinery.misc.concrete_hose.ConcreteFillingBehavior", remap = false)
abstract class TfmgHoseGuardMixin {
    @WrapOperation(method = "getAtPos", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState ccec$limitConcrete(Level level, BlockPos pos, Operation<BlockState> read) {
        var source = ((BlockEntityBehaviour) (Object) this).getPos();
        return LandGuard.canTransfer(level, source, pos) ? read.call(level, pos) : Blocks.BEDROCK.defaultBlockState();
    }
}

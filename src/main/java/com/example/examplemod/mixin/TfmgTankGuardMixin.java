package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandGuard;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** A steel tank removes duplicate distillation controllers in adjacent blocks during validation. */
@Pseudo
@Mixin(targets = "com.drmangotea.tfmg.content.decoration.tanks.steel.SteelTankBlockEntity", remap = false)
abstract class TfmgTankGuardMixin {
    @WrapOperation(method = "evaluate", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;destroyBlock(Lnet/minecraft/core/BlockPos;Z)Z"))
    private boolean ccec$protectController(Level level, BlockPos pos, boolean drops, Operation<Boolean> destroy) {
        var source = ((BlockEntity) (Object) this).getBlockPos();
        return LandGuard.canTransfer(level, source, pos) && destroy.call(level, pos, drops);
    }
}

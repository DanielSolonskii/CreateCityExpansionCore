package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.FireBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FireBlock.class)
abstract class LandFireMixin {
    @Inject(method = "checkBurnOut", at = @At("HEAD"), cancellable = true)
    private void ccec$stopBurning(Level level, BlockPos target, int chance, RandomSource random, int age,
                                  Direction face, CallbackInfo ci) {
        if (LandGuard.protectedAt(level, target)) ci.cancel();
    }

    @Inject(method = "getIgniteOdds(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)I",
            at = @At("RETURN"), cancellable = true)
    private void ccec$stopIgnition(LevelReader world, BlockPos target, CallbackInfoReturnable<Integer> result) {
        if (result.getReturnValueI() > 0 && world instanceof ServerLevel level && LandGuard.protectedAt(level, target)) {
            result.setReturnValue(0);
        }
    }
}

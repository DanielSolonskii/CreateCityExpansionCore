package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** TFMG's coloured thermite fires implement their own spread and TNT ignition after the projectile is gone. */
@Pseudo
@Mixin(targets = {
        "com.drmangotea.tfmg.content.items.weapons.explosives.thermite_grenades.fire.BlueFireBlock",
        "com.drmangotea.tfmg.content.items.weapons.explosives.thermite_grenades.fire.GreenFireBlock",
        "com.drmangotea.tfmg.content.items.weapons.explosives.thermite_grenades.fire.LithiumFireBlock"
}, remap = false)
abstract class TfmgThermiteMixin {
    @Inject(method = "tryCatchFire", at = @At("HEAD"), cancellable = true)
    private void ccec$stopThermite(Level level, BlockPos target, int chance, RandomSource random, int age,
                                    Direction face, CallbackInfo ci) {
        if (LandGuard.protectedAt(level, target)) ci.cancel();
    }

    @Inject(method = "getIgniteOdds(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)I",
            at = @At("HEAD"), cancellable = true)
    private void ccec$stopThermiteSpread(LevelReader world, BlockPos target, CallbackInfoReturnable<Integer> ci) {
        if (world instanceof ServerLevel level && LandGuard.protectedAt(level, target)) ci.setReturnValue(0);
    }
}

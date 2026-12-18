package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandGuard;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class LandProjectileMixin {
    // Suppress block reactions (priming TNT, ringing targets, etc.), not projectile collisions.
    @Inject(method = "onProjectileHit", at = @At("HEAD"), cancellable = true)
    private void ccec$protectImpact(Level level, BlockState state, BlockHitResult hit, Projectile projectile,
                                    CallbackInfo ci) {
        if (LandGuard.protectedAt(level, hit.getBlockPos())) ci.cancel();
    }
}

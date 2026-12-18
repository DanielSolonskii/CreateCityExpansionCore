package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandEditScope;
import com.example.examplemod.territory.LandGuard;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.List;

@Mixin(Explosion.class)
abstract class LandExplosionMixin {
    @Shadow @Final private Level level;
    @Shadow public abstract List<BlockPos> getToBlow();

    // CBC can edit terrain while the blast is being traced, before NeoForge's Detonate.
    @WrapMethod(method = "explode")
    private void ccec$traceBlast(Operation<Void> original) {
        try (var ignored = LandEditScope.destruction()) {
            original.call();
        }
    }

    // Also cover explosions with precomputed block lists and blocks added after Detonate.
    @WrapMethod(method = "finalizeExplosion")
    private void ccec$applyBlast(boolean particles, Operation<Void> original) {
        LandGuard.filterExplosion(level, getToBlow());
        try (var ignored = LandEditScope.destruction()) {
            original.call(particles);
        }
    }
}

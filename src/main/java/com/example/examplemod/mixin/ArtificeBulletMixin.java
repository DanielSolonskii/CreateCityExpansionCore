package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandEditScope;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = "io.redspace.irons_artifice.entity.Bullet", remap = false)
abstract class ArtificeBulletMixin {
    // Artifice 1.2.0 reports penetration even when destroyBlock returns false.
    // Leave discard and ricochet decisions to the normal solid-hit path.
    @WrapMethod(method = "attemptApplyBlockDamage")
    private boolean ccec$verifyPenetration(BlockHitResult hit, Operation<Boolean> original) {
        if (!(((Projectile) (Object) this).level() instanceof ServerLevel level)) {
            return original.call(hit);
        }
        var pos = hit.getBlockPos();
        if (!LandEditScope.permits(level, pos)) return false;

        var before = level.getBlockState(pos);
        return original.call(hit) && level.getBlockState(pos) != before;
    }
}

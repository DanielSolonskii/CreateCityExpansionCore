package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandEditScope;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.projectile.Projectile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerLevel.class)
abstract class LandServerLevelMixin {
    // Some projectiles trace many blocks per tick and never post ProjectileImpactEvent.
    @WrapOperation(method = {"tickNonPassenger", "tickPassenger"}, at = {
            @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;tick()V"),
            @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;rideTick()V")
    }, require = 2)
    private void ccec$projectileWrites(Entity entity, Operation<Void> original) {
        if (entity instanceof Projectile || entity instanceof LightningBolt) {
            try (var ignored = entity instanceof LightningBolt
                    ? LandEditScope.lightning(entity.blockPosition()) : LandEditScope.destruction()) {
                original.call(entity);
            }
        } else {
            original.call(entity);
        }
    }
}

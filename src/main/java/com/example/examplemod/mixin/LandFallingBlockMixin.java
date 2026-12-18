package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandEnvironmentEvents;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.GameRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Predicate;

@Mixin(FallingBlockEntity.class)
abstract class LandFallingBlockMixin {
    @Shadow private boolean cancelDrop;

    // Concrete powder may land at a water hit along its path, away from the entity's position.
    @Inject(method = "tick", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"),
            cancellable = true)
    private void ccec$stopForeignLanding(CallbackInfo ci, @Local BlockPos landing) {
        var falling = (FallingBlockEntity) (Object) this;
        if (LandEnvironmentEvents.canAffectLand(falling, landing)) return;
        if (falling.isAlive() && falling.dropItem && !cancelDrop
                && falling.level().getGameRules().getBoolean(GameRules.RULE_DOENTITYDROPS)) {
            falling.spawnAtLocation(falling.getBlockState().getBlock());
        }
        falling.discard();
        ci.cancel();
    }

    @ModifyArg(method = "causeFallDamage", index = 2, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"))
    private Predicate<Entity> ccec$filterFallTargets(Predicate<Entity> original) {
        var falling = (FallingBlockEntity) (Object) this;
        return entity -> original.test(entity) && LandEnvironmentEvents.canAffectLand(falling, entity.blockPosition());
    }
}

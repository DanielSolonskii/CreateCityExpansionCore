package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.ICancellableEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * CBC asks this question before penetration, accumulated autocannon/shrapnel damage,
 * and shell explosions. The event already contains world coordinates after CBC's
 * sub-level transform. Keep the dependency optional, including on headless servers.
 */
@Pseudo
@Mixin(targets = "rbasamoyai.createbigcannons.events.ProjectileDamageEvent", remap = false)
abstract class CannonDamageMixin {
    @Inject(method = "<init>", at = @At("RETURN"))
    private void ccec$protectTerrain(Level level, BlockPos pos, CallbackInfo ci) {
        if (LandGuard.protectedAt(level, pos)) ((ICancellableEvent) this).setCanceled(true);
    }
}

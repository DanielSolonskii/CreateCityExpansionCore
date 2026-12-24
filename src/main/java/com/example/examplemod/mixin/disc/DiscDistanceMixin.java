package com.example.examplemod.mixin.disc;

import com.example.examplemod.disc.DiscPosition;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

// Keep the local block key for sessions and packets. Only listener range uses world coordinates.
@Pseudo
@Mixin(targets = {
        "com.motvard.customdiscs.server.JukeboxTicker",
        "com.motvard.customdiscs.event.JukeboxEventHandler",
        "com.motvard.customdiscs.event.ServerEventHandler"
}, remap = false)
abstract class DiscDistanceMixin {
    @Redirect(method = {"syncWithNearbyPlayers", "onDiscRemoved", "hasPlayerWithin"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/core/BlockPos;distSqr(Lnet/minecraft/core/Vec3i;)D"))
    private static double ccec$distance(BlockPos listener, Vec3i source, @Local(argsOnly = true) ServerLevel level) {
        return listener.getCenter().distanceToSqr(DiscPosition.world(level, (BlockPos) source));
    }
}

package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandGuard;
import com.simibubi.create.foundation.networking.BlockEntityConfigurationPacket;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Create's settings packets can arrive without a right-click, or after a revocation. */
@Mixin(BlockEntityConfigurationPacket.class)
abstract class LandConfigurationMixin {
    @Shadow @Final protected BlockPos pos;

    @Inject(method = "handle(Lnet/minecraft/server/level/ServerPlayer;)V", at = @At("HEAD"), cancellable = true)
    private void ccec$settings(ServerPlayer player, CallbackInfo ci) {
        if (!LandGuard.canEdit(player.serverLevel(), player, pos)) ci.cancel();
    }
}

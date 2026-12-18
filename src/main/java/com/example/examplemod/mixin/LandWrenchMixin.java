package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandGuard;
import com.simibubi.create.content.contraptions.wrench.RadialWrenchMenuSubmitPacket;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RadialWrenchMenuSubmitPacket.class)
abstract class LandWrenchMixin {
    @Inject(method = "handle(Lnet/minecraft/server/level/ServerPlayer;)V", at = @At("HEAD"), cancellable = true)
    private void ccec$rotate(ServerPlayer player, CallbackInfo ci) {
        var pos = ((RadialWrenchMenuSubmitPacket) (Object) this).blockPos();
        if (!player.serverLevel().hasChunkAt(pos) || !player.canInteractWithBlock(pos, 1)
                || !LandGuard.canEdit(player.serverLevel(), player, pos)) ci.cancel();
    }
}

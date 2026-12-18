package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandGuard;
import com.simibubi.create.content.trains.track.CurvedTrackDestroyPacket;
import com.simibubi.create.content.trains.track.TrackBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(CurvedTrackDestroyPacket.class)
abstract class LandRailMixin {
    @Shadow @Final private BlockPos targetPos;

    // The configuration packet checks the near end. Removing a curve changes the far end too.
    @Inject(method = "applySettings(Lnet/minecraft/server/level/ServerPlayer;Lcom/simibubi/create/content/trains/track/TrackBlockEntity;)V",
            at = @At("HEAD"), cancellable = true)
    private void ccec$railEndpoint(ServerPlayer player, TrackBlockEntity track, CallbackInfo ci) {
        if (!LandGuard.canEdit(player.serverLevel(), player, targetPos)) ci.cancel();
    }
}

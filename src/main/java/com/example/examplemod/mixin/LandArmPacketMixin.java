package com.example.examplemod.mixin;

import com.example.examplemod.territory.LandGuard;
import com.simibubi.create.content.kinetics.mechanicalArm.ArmPlacementPacket;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ArmPlacementPacket.class, remap = false)
abstract class LandArmPacketMixin {
    @Inject(method = "handle(Lnet/minecraft/server/level/ServerPlayer;)V", at = @At("HEAD"), cancellable = true)
    private void ccec$checkArmOwner(ServerPlayer player, CallbackInfo ci) {
        var arm = ((ArmPlacementPacket) (Object) this).pos();
        if (player == null || !LandGuard.canEdit(player.serverLevel(), player, arm)) ci.cancel();
    }
}

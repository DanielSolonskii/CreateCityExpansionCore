package com.example.examplemod.mixin;

import com.example.examplemod.city.KnockdownService;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class KnockdownInventoryMixin {
    @Shadow public ServerPlayer player;

    // Packet handlers run first on the network thread, then on the main thread.
    @Inject(method={"handleContainerClick","handleContainerButtonClick","handlePlaceRecipe","handleUseItem",
            "handleUseItemOn","handleInteract","handlePlayerAction"}, at=@At("HEAD"), cancellable=true)
    private void ccec$ignoreWhileDown(CallbackInfo ci) {
        if (player.getServer().isSameThread() && KnockdownService.downed(player)) ci.cancel();
    }
}

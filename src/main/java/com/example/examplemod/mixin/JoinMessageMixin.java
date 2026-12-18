package com.example.examplemod.mixin;

import com.example.examplemod.event.PresenceMessages;
import com.example.examplemod.event.ServerWelcomeEvents;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(PlayerList.class)
public abstract class JoinMessageMixin {
    @ModifyArg(method = "placeNewPlayer", index = 0, require = 1,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/players/PlayerList;broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V"))
    private Component ccec$joinMessage(Component original, @Local(argsOnly = true) ServerPlayer player) {
        return (ServerWelcomeEvents.isNewArrival(player) ? PresenceMessages.FIRST : PresenceMessages.RETURN).replace(original);
    }
}

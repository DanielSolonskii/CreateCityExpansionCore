package com.example.examplemod.mixin;

import com.example.examplemod.event.PresenceMessages;
import net.minecraft.network.chat.Component;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(ServerGamePacketListenerImpl.class)
public abstract class LeaveMessageMixin {
    @ModifyArg(method = "removePlayerFromWorld", index = 0, require = 1,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/players/PlayerList;broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V"))
    private Component ccec$leaveMessage(Component original) {
        return PresenceMessages.LEAVE.replace(original);
    }
}

package com.example.examplemod.mixin;

import com.example.examplemod.command.ModerationCommands;
import com.mojang.authlib.GameProfile;
import java.net.SocketAddress;
import net.minecraft.network.chat.Component;
import net.minecraft.server.players.PlayerList;
import net.minecraft.server.players.UserBanList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlayerList.class)
public abstract class TemporaryBanLoginMixin {
    @Shadow @Final private UserBanList bans;

    // In 1.21.1 isBanned checks membership, but get removes expired entries.
    // Read a timed ban once so vanilla never dereferences a freshly expired entry.
    @Inject(method = "canPlayerLogin", at = @At("HEAD"), cancellable = true, require = 1)
    private void ccec$checkExpiry(SocketAddress address, GameProfile profile, CallbackInfoReturnable<Component> result) {
        if (!bans.isBanned(profile)) return;
        var entry = bans.get(profile);
        if (entry != null && entry.getExpires() != null) {
            result.setReturnValue(ModerationCommands.banMessage(entry));
        }
    }

    // The vanilla /ban, /banlist and /pardon commands can read the list before anyone reconnects.
    @Inject(method = "getBans", at = @At("RETURN"), require = 1)
    private void ccec$expireBeforeListing(CallbackInfoReturnable<UserBanList> result) {
        long now = System.currentTimeMillis();
        result.getReturnValue().getEntries().removeIf(entry ->
                entry.getExpires() != null && entry.getExpires().getTime() < now);
    }
}

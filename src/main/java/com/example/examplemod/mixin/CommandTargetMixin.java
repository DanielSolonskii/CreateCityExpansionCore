package com.example.examplemod.mixin;

import com.example.examplemod.auth.CommandNames;
import net.minecraft.commands.arguments.selector.EntitySelector;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(EntitySelector.class)
public abstract class CommandTargetMixin {
    @Redirect(method = {"findPlayers", "findEntities"}, require = 2,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/players/PlayerList;getPlayerByName(Ljava/lang/String;)Lnet/minecraft/server/level/ServerPlayer;"))
    private ServerPlayer ccec$byName(PlayerList players, String input) {
        ServerPlayer vanilla = players.getPlayerByName(input);
        return vanilla != null ? vanilla : CommandNames.verified(players, input);
    }
}

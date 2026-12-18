package com.example.examplemod.auth;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;

/** Resolve command input only. Never change profile names, cache entries or offline UUIDs. */
public final class CommandNames {
    private CommandNames() {}

    public static String suggestion(ServerPlayer player) {
        String name = AuthenticationBootstrap.verifiedDisplayName(player);
        return PlayerNames.usable(name) ? name : player.getGameProfile().getName();
    }

    public static ServerPlayer verified(PlayerList players, String input) {
        if (!PlayerNames.usable(input)) return null;
        ServerPlayer match = null;
        for (ServerPlayer player : players.getPlayers()) {
            if (!input.equalsIgnoreCase(AuthenticationBootstrap.verifiedDisplayName(player))) continue;
            if (match != null) return null;
            match = player;
        }
        return match;
    }
}

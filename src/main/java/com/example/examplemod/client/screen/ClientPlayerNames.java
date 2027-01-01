package com.example.examplemod.client.screen;

import com.example.examplemod.auth.PlayerDisplayNames;
import com.example.examplemod.hud.TabCityLabel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;

import java.util.UUID;

/** Presentation only. Call for a known player field, never for a city, item or free-form text. */
public final class ClientPlayerNames {
    private ClientPlayerNames() {}

    static String unknown() {
        return Component.translatable("gui.createcityexpansioncore.social.unknown_player").getString();
    }

    public static String online(PlayerInfo info) {
        UUID id = info.getProfile().getId();
        String display = TabCityLabel.playerName(info.getTabListDisplayName(), "");
        if (!PlayerDisplayNames.placeholder(id,display)) return display;
        return fallback(id,info.getProfile().getName());
    }

    public static String display(UUID id, String supplied) {
        if (!PlayerDisplayNames.placeholder(id,supplied)) return supplied.strip();
        if (id == null) id = PlayerDisplayNames.id(supplied);
        if (id == null) return unknown();
        var client = Minecraft.getInstance();
        var connection = client == null ? null : client.getConnection();
        var info = connection == null ? null : connection.getPlayerInfo(id);
        return info == null ? fallback(id,"") : online(info);
    }

    private static String fallback(UUID id, String profile) {
        var client = Minecraft.getInstance();
        if (client != null && client.player != null && id.equals(client.player.getUUID())) {
            String own = TabCityLabel.playerName(client.player.getCustomName(),"");
            if (!PlayerDisplayNames.placeholder(id,own)) return own;
            profile = client.player.getGameProfile().getName();
        }
        return PlayerDisplayNames.placeholder(id,profile) ? unknown() : profile;
    }
}

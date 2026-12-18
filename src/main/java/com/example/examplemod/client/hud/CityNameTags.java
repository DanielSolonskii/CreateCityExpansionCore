package com.example.examplemod.client.hud;

import com.example.examplemod.client.screen.ClientPlayerNames;
import com.example.examplemod.hud.WorldAffiliation;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;

@EventBusSubscriber(modid="createcityexpansioncore", value=Dist.CLIENT)
public final class CityNameTags {
    private CityNameTags() {}

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void onNameTag(RenderNameTagEvent event) {
        if (!(event.getEntity() instanceof AbstractClientPlayer player)) return;
        var connection = Minecraft.getInstance().getConnection();
        if (connection == null) return;
        var info = connection.getPlayerInfo(player.getUUID());
        if (info == null || info.getTabListDisplayName() == null) return;
        event.setContent(WorldAffiliation.overhead(event.getContent(), info.getTabListDisplayName(),
                info.getProfile().getName(), ClientPlayerNames.online(info)));
    }
}

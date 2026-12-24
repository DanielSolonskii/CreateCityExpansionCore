package com.example.examplemod.client.hud;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent;

@EventBusSubscriber(modid="createcityexpansioncore", value=Dist.CLIENT)
public final class EstateTitleOverlay {
    private EstateTitleOverlay() {}

    // Leave the normal boss overlay and its spacing alone whenever the full title fits.
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void onBossBar(CustomizeGuiOverlayEvent.BossEventProgress event) {
        var bar=event.getBossEvent();
        var title=bar.getName();
        if (!EstateTitle.matches(title)) return;
        var g=event.getGuiGraphics();
        var font=Minecraft.getInstance().font;
        int available=g.guiWidth()-16;
        if(available<64 || font.width(title)<=available) return;
        var compact=EstateTitle.fit(title,available,font::width);
        event.setCanceled(true);
        // CCEC territory bars are always full. Use the same sprite and in-world coordinates as vanilla.
        var sprite=ResourceLocation.withDefaultNamespace("boss_bar/"+bar.getColor().getName()+"_progress");
        g.blitSprite(sprite,event.getX(),event.getY(),182,5);
        g.drawCenteredString(font,compact,g.guiWidth()/2,event.getY()-9,0xFFFFFFFF);
    }
}

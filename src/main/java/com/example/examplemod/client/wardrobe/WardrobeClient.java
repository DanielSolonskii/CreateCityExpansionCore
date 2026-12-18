package com.example.examplemod.client.wardrobe;

import com.example.examplemod.wardrobe.WardrobeNetwork;
import com.example.examplemod.wardrobe.WardrobeStyle;
import java.util.HashMap;
import java.util.Map;
import com.example.examplemod.wardrobe.WardrobeItem;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = "createcityexpansioncore", value = Dist.CLIENT)
public final class WardrobeClient {
    private static final Map<UUID,Integer> equipped = new HashMap<>();
    private static final Map<UUID,WardrobeStyle> styles = new HashMap<>();
    private static int sequence;

    public static boolean available() {
        var connection = Minecraft.getInstance().getConnection();
        return connection != null && connection.hasChannel(WardrobeNetwork.Request.TYPE);
    }

    static boolean supportsStyles() {
        var connection = Minecraft.getInstance().getConnection();
        return connection != null && connection.hasChannel(WardrobeNetwork.StyleRequest.TYPE)
                && connection.hasChannel(WardrobeNetwork.StyleState.TYPE);
    }

    static int request(WardrobeNetwork.Action action, int outfit, WardrobeStyle style) {
        sequence = sequence == Integer.MAX_VALUE ? 1 : sequence + 1;
        var packet = new WardrobeNetwork.Request(action, sequence, outfit);
        if (supportsStyles()) PacketDistributor.sendToServer(new WardrobeNetwork.StyleRequest(packet, style));
        else PacketDistributor.sendToServer(packet);
        return sequence;
    }

    public static void receive(WardrobeNetwork.State state) {
        receive(state, WardrobeStyle.EMPTY);
    }

    public static void receive(WardrobeNetwork.State state, WardrobeStyle style) {
        if (style.equals(WardrobeStyle.EMPTY)) styles.remove(state.character());
        else styles.put(state.character(), style);
        if (state.equipped() != 0) equipped.put(state.character(),state.equipped());
        else equipped.remove(state.character());
        var client = Minecraft.getInstance();
        if (client.player != null && client.player.getUUID().equals(state.character())
                && client.screen instanceof WardrobeScreen screen) screen.receive(state, style);
    }

    public static WardrobeStyle style(AbstractClientPlayer player) {
        var client = Minecraft.getInstance();
        if (player == client.player && client.screen instanceof WardrobeScreen screen && screen.drawingPreview()) {
            return screen.previewStyle();
        }
        return styles.getOrDefault(player.getUUID(), WardrobeStyle.EMPTY);
    }

    public static boolean showsGlasses(AbstractClientPlayer player) {
        return shows(player, WardrobeItem.ALPHA_SUNGLASSES);
    }

    public static boolean shows(AbstractClientPlayer player, WardrobeItem item) {
        var client = Minecraft.getInstance();
        if (player == client.player && client.screen instanceof WardrobeScreen screen && screen.drawingPreview()) {
            return (screen.previewEquipped() & item.bit) != 0;
        }
        return (equipped.getOrDefault(player.getUUID(),0) & item.bit) != 0;
    }

    @SubscribeEvent
    public static void leave(ClientPlayerNetworkEvent.LoggingOut event) {
        equipped.clear();
        styles.clear();
    }
}

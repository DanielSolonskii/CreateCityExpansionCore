package com.example.examplemod.client.shop;

import com.example.examplemod.client.CommunityFx;
import com.example.examplemod.shop.RrCatalog;
import com.example.examplemod.shop.RrNetwork;
import com.example.examplemod.shop.RrProduct;
import com.example.examplemod.shop.RrStore;
import com.example.examplemod.wardrobe.WardrobeStyle.Slot;
import java.util.EnumMap;
import net.minecraft.commands.Commands;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = "createcityexpansioncore", value = Dist.CLIENT)
public final class RrClient {
    private static final Map<UUID, RrNetwork.Look> LOOKS = new HashMap<>();
    private static final Map<UUID, Map<Slot, RrProduct>> ORNAMENTS = new HashMap<>();
    private static final Map<UUID, RrProduct> AURAS = new HashMap<>();
    private static int sequence;

    @SubscribeEvent public static void commands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("rr").executes(ctx -> {
            var mc = Minecraft.getInstance();
            mc.tell(() -> {
                if (mc.player == null) return;
                if (available()) mc.setScreen(new RrScreen(null));
                else mc.player.displayClientMessage(RrProduct.text("unavailable"), false);
            });
            return 1;
        }));
    }

    public static boolean available() {
        var connection = Minecraft.getInstance().getConnection();
        return connection != null && connection.hasChannel(RrNetwork.Request.TYPE)
                && connection.hasChannel(RrNetwork.State.TYPE) && connection.hasChannel(RrNetwork.Look.TYPE);
    }

    static int request(RrStore.Action action, RrProduct product, long revision, RrCatalog.Offer offer) {
        sequence = sequence == Integer.MAX_VALUE ? 1 : sequence + 1;
        PacketDistributor.sendToServer(new RrNetwork.Request(sequence, action, product.key, revision,
                offer == null ? 0 : offer.price(), offer == null ? 0 : offer.quantity()));
        return sequence;
    }

    public static void receive(RrNetwork.State state) {
        if (Minecraft.getInstance().screen instanceof RrScreen screen) screen.receive(state);
    }

    public static void receive(RrNetwork.Look look) {
        if (look.companion().isEmpty() && look.trail().isEmpty()) LOOKS.remove(look.player());
        else LOOKS.put(look.player(), look);
    }

    public static void receive(RrNetwork.Accents accents) {
        var id = accents.player();
        AURAS.remove(id);
        var pieces = new EnumMap<Slot, RrProduct>(Slot.class);
        for (String key : accents.keys()) {
            var item = RrProduct.find(key);
            if (item == null) continue;
            if (item.delivery == RrProduct.Delivery.AURA) AURAS.put(id,item);
            if (item.delivery.slot != null) pieces.put(item.delivery.slot,item);
        }
        if (pieces.isEmpty()) ORNAMENTS.remove(id);
        else ORNAMENTS.put(id, Map.copyOf(pieces));
    }

    private static RrScreen fitting(AbstractClientPlayer player) {
        var client = Minecraft.getInstance();
        return player == client.player && client.screen instanceof RrScreen screen && screen.previewing() ? screen : null;
    }

    public static Map<Slot,RrProduct> ornaments(AbstractClientPlayer player) {
        var screen = fitting(player);
        var active = ORNAMENTS.getOrDefault(player.getUUID(), Map.of());
        if (screen == null || screen.fittingProduct().delivery.slot == null) return active;
        var pieces = new EnumMap<Slot,RrProduct>(Slot.class);
        pieces.putAll(active);
        pieces.put(screen.fittingProduct().delivery.slot, screen.fittingProduct());
        return pieces;
    }

    static RrProduct aura(AbstractClientPlayer player) {
        var screen = fitting(player);
        if (screen != null) return screen.fittingProduct().delivery == RrProduct.Delivery.AURA
                ? screen.fittingProduct() : null;
        return AURAS.get(player.getUUID());
    }

    static RrProduct companion(AbstractClientPlayer player) {
        var screen = fitting(player);
        if (screen != null) return screen.previewCompanion();
        var look = LOOKS.get(player.getUUID());
        return look == null ? null : RrProduct.find(look.companion());
    }

    @SubscribeEvent public static void step(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof AbstractClientPlayer player) || LOOKS.isEmpty()
                || CommunityFx.reduced || !player.onGround()
                || player.isInvisible() || player.isSpectator() || player.isPassenger()
                || player.isCrouching() || !player.isAlive()) return;
        var look = LOOKS.get(player.getUUID());
        if (look == null || look.trail().isEmpty()) return;
        double dx = player.getX() - player.xo, dz = player.getZ() - player.zo;
        double speed = Math.hypot(dx, dz);
        if (speed < .025 || speed > 1) return;
        var camera = Minecraft.getInstance().getCameraEntity();
        if (camera == null || player.distanceToSqr(camera) > 32*32) return;
        var trail = RrProduct.find(look.trail());
        if (trail != null) RrTrails.step(player,trail,dx/speed,dz/speed);
    }

    @SubscribeEvent public static void leave(ClientPlayerNetworkEvent.LoggingOut event) {
        LOOKS.clear();
        AURAS.clear();
        ORNAMENTS.clear();
    }
}

package com.example.examplemod.compat;

import com.example.examplemod.client.BackpackDiscClient;
import com.mojang.logging.LogUtils;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;

/** Traveler's Backpack stores play/stop on the upgrade. Only the server selects the uploaded track. */
@EventBusSubscriber(modid = "createcityexpansioncore")
public final class BackpackDiscPlayback {
    private static final Map<ServerPlayer, Object> playing = new WeakHashMap<>();
    private static boolean enabled = ModList.get().isLoaded("travelersbackpack") && ModList.get().isLoaded("customdiscs");
    private static Bridge bridge;

    public record Sound(int entity, String source, String stamp, String title) implements CustomPacketPayload {
        static final Type<Sound> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("createcityexpansioncore", "nearby_backpack_disc"));
        static final StreamCodec<RegistryFriendlyByteBuf, Sound> CODEC = StreamCodec.of(
                (b, s) -> b.writeVarInt(s.entity).writeUtf(s.source).writeUtf(s.stamp).writeUtf(s.title),
                b -> new Sound(b.readVarInt(), b.readUtf(), b.readUtf(), b.readUtf()));
        @Override public Type<Sound> type() { return TYPE; }
    }

    @EventBusSubscriber(modid = "createcityexpansioncore", bus = EventBusSubscriber.Bus.MOD)
    public static final class Network {
        @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
            event.registrar("1").playToClient(Sound.TYPE, Sound.CODEC,
                    (sound, context) -> context.enqueueWork(() -> BackpackDiscClient.accept(sound)));
        }
    }

    @SubscribeEvent public static void tick(PlayerTickEvent.Post event) {
        if (!enabled || !(event.getEntity() instanceof ServerPlayer player) || player.tickCount % 4 != 0) return;
        try {
            if (bridge == null) bridge = new Bridge();
            Object track = player.isAlive() && !player.isSpectator() ? bridge.track(player) : null;
            Object old = playing.get(player);
            if (java.util.Objects.equals(old, track)) return;
            if (old != null) {
                playing.remove(player);
                PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, new Sound(player.getId(), "", "", ""));
            }
            if (track == null) return;
            playing.put(player, track);
            String source = (String) bridge.source.invoke(track);
            if (!source.startsWith("server://") || source.length() > 512) return;
            var stamp = (Optional<?>) bridge.stamp.invoke(null, source);
            if (stamp.isEmpty()) return;
            String title = (String) bridge.title.invoke(track);
            var sound = new Sound(player.getId(), source, (String) stamp.get(), title == null || title.length() > 512 ? "" : title);
            for (var listener : player.serverLevel().players()) {
                if (listener != player && listener.distanceToSqr(player) <= 25 * 25) PacketDistributor.sendToPlayer(listener, sound);
            }
        } catch (ReflectiveOperationException | LinkageError | ClassCastException e) {
            enabled = false;
            LogUtils.getLogger().warn("Backpack music disabled: incompatible optional mod API", e);
        }
    }

    // Resolve the optional mods once, after registries are ready. No wrappers or inventory copies per tick.
    private static final class Bridge {
        private static final String TB = "com.tiviacz.travelersbackpack.";
        private static final String CD = "com.motvard.customdiscs.";
        final Method worn = Class.forName(TB + "capability.AttachmentUtils").getMethod("getWearingBackpack", Player.class);
        final Method items = Class.forName(TB + "components.BackpackContainerContents").getMethod("getItems");
        final Method source = Class.forName(CD + "component.CustomDiscData").getMethod("source");
        final Method title = source.getDeclaringClass().getMethod("title");
        final Method stamp = Class.forName(CD + "server.UploadedTracks").getMethod("stamp", String.class);
        final DataComponentType<?> upgrades = component("travelersbackpack:upgrades");
        final DataComponentType<?> playingFlag = component("travelersbackpack:is_playing");
        final DataComponentType<?> contents = component("travelersbackpack:backpack_container");
        final DataComponentType<?> disc = component("customdiscs:disc_data");

        Bridge() throws ReflectiveOperationException {}

        private static DataComponentType<?> component(String id) throws NoSuchFieldException {
            return BuiltInRegistries.DATA_COMPONENT_TYPE.getOptional(ResourceLocation.parse(id))
                    .orElseThrow(() -> new NoSuchFieldException(id));
        }

        Object track(Player player) throws ReflectiveOperationException {
            var backpack = (ItemStack) worn.invoke(null, player);
            if (backpack == null || backpack.isEmpty()) return null;
            var installed = backpack.get(upgrades);
            if (installed == null) return null;
            for (Object slot : (List<?>) items.invoke(installed)) {
                if (!(slot instanceof ItemStack upgrade) || !Boolean.TRUE.equals(upgrade.get(playingFlag))) continue;
                var container = upgrade.get(contents);
                if (container == null) continue;
                var disks = (List<?>) items.invoke(container);
                if (!disks.isEmpty() && disks.getFirst() instanceof ItemStack stack) return stack.get(disc);
            }
            return null;
        }
    }
}

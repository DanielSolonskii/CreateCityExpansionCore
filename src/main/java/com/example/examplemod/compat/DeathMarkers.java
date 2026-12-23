package com.example.examplemod.compat;

import com.example.examplemod.client.map.DeathMarkerLayer;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** YIGD owns grave lifetime and persistence. Send only the owner's outstanding recovery locations. */
@EventBusSubscriber(modid = "createcityexpansioncore")
public final class DeathMarkers {
    private static final int LIMIT = 256;
    private static final Map<ServerPlayer, List<GlobalPos>> last = new WeakHashMap<>();
    private static boolean enabled = ModList.get().isLoaded("yigd");
    private static Graves graves;

    public record Snapshot(List<GlobalPos> positions) implements CustomPacketPayload {
        static final Type<Snapshot> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("createcityexpansioncore", "death_markers"));
        static final StreamCodec<RegistryFriendlyByteBuf, Snapshot> CODEC = StreamCodec.composite(
                GlobalPos.STREAM_CODEC.apply(ByteBufCodecs.list(LIMIT)), Snapshot::positions, Snapshot::new);
        public Snapshot { positions = List.copyOf(positions); }
        @Override public Type<Snapshot> type() { return TYPE; }
    }

    @EventBusSubscriber(modid = "createcityexpansioncore", bus = EventBusSubscriber.Bus.MOD)
    public static final class Network {
        @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
            event.registrar("1").playToClient(Snapshot.TYPE, Snapshot.CODEC,
                    (message, context) -> context.enqueueWork(() -> DeathMarkerLayer.update(message)));
        }
    }

    @SubscribeEvent public static void sync(PlayerTickEvent.Post event) {
        if (!enabled || !(event.getEntity() instanceof ServerPlayer player) || player.tickCount % 10 != 0) return;
        try {
            if (graves == null) graves = new Graves();
            var current = graves.forPlayer(player);
            if (current.equals(last.get(player))) return;
            PacketDistributor.sendToPlayer(player, new Snapshot(current));
            last.put(player, current);
        } catch (ReflectiveOperationException | LinkageError | ClassCastException e) {
            enabled = false;
            LogUtils.getLogger().warn("Death markers disabled: incompatible YIGD API", e);
        }
    }

    // Read saved records, including unloaded chunks, without creating empty backup lists.
    private static final class Graves {
        final Class<?> manager = Class.forName("com.b1n_ry.yigd.data.DeathInfoManager");
        final Field instance = manager.getField("INSTANCE");
        final Method backups = manager.getMethod("getPlayerGraves");
        final Class<?> grave = Class.forName("com.b1n_ry.yigd.components.GraveComponent");
        final Method status = grave.getMethod("getStatus");
        final Method empty = grave.getMethod("isEmpty");
        final Method world = grave.getMethod("getWorldRegistryKey");
        final Method position = grave.getMethod("getPos");

        Graves() throws ReflectiveOperationException {}

        @SuppressWarnings("unchecked")
        List<GlobalPos> forPlayer(ServerPlayer player) throws ReflectiveOperationException {
            var data = instance.get(null);
            if (data == null) return List.of();
            var owned = ((Map<?, ?>) backups.invoke(data)).get(player.getGameProfile());
            if (!(owned instanceof List<?> records) || records.isEmpty()) return List.of();
            var result = new ArrayList<GlobalPos>();
            var iterator = records.listIterator(records.size());
            while (iterator.hasPrevious() && result.size() < LIMIT) {
                var record = iterator.previous();
                if (!"UNCLAIMED".equals(((Enum<?>) status.invoke(record)).name()) || (boolean) empty.invoke(record)) continue;
                var dimension = (ResourceKey<Level>) world.invoke(record);
                var pos = (BlockPos) position.invoke(record);
                if (dimension != null && pos != null) result.add(GlobalPos.of(dimension, pos.immutable()));
            }
            return List.copyOf(result);
        }
    }
}

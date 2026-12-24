package com.example.examplemod.disc;

import com.example.examplemod.mixin.disc.BackpackContentsAccess;
import com.example.examplemod.mixin.disc.WornBackpackAccess;
import com.motvard.customdiscs.init.ModDataComponents;
import com.motvard.customdiscs.server.UploadedTracks;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid = "createcityexpansioncore", bus = EventBusSubscriber.Bus.MOD)
public record BackpackDisc(String source, String stamp, String title) implements CustomPacketPayload {
    private static final Type<BackpackDisc> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("createcityexpansioncore", "backpack_disc"));
    private static final StreamCodec<ByteBuf, BackpackDisc> CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, BackpackDisc::source, ByteBufCodecs.STRING_UTF8, BackpackDisc::stamp,
            ByteBufCodecs.STRING_UTF8, BackpackDisc::title, BackpackDisc::new);

    @Override public Type<BackpackDisc> type() { return TYPE; }

    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
        if (enabled()) event.registrar("1").playToClient(TYPE, CODEC,
                (packet, context) -> context.enqueueWork(() -> BackpackSound.accept(packet)));
    }

    private static boolean enabled() {
        return ModList.get().isLoaded("travelersbackpack") && ModList.get().isLoaded("customdiscs");
    }

    @EventBusSubscriber(modid = "createcityexpansioncore")
    public static final class Tracker {
        private static final Map<ServerPlayer, String> playing = new WeakHashMap<>();
        private static final ResourceLocation UPGRADES = key("upgrades");
        private static final ResourceLocation CONTENTS = key("backpack_container");
        private static final ResourceLocation PLAYING = key("is_playing");
        private static final ResourceLocation JUKEBOX = key("jukebox_upgrade");

        private static ResourceLocation key(String path) {
            return ResourceLocation.fromNamespaceAndPath("travelersbackpack", path);
        }

        private static List<ItemStack> contents(ItemStack stack, ResourceLocation key) {
            var type = BuiltInRegistries.DATA_COMPONENT_TYPE.get(key);
            return type != null && stack.get(type) instanceof BackpackContentsAccess access
                    ? access.ccec$items() : List.of();
        }

        // Read the server's equipped stack, including Curios. No client-supplied filenames.
        @SubscribeEvent public static void tick(PlayerTickEvent.Post event) {
            if (!(event.getEntity() instanceof ServerPlayer player) || player.tickCount % 5 != 0 || !enabled()) return;
            var flag = BuiltInRegistries.DATA_COMPONENT_TYPE.get(PLAYING);
            if (flag == null) return;
            for (var upgrade : contents(WornBackpackAccess.ccec$worn(player), UPGRADES)) {
                if (!JUKEBOX.equals(BuiltInRegistries.ITEM.getKey(upgrade.getItem()))
                        || !Boolean.TRUE.equals(upgrade.get(flag))) continue;
                for (var disc : contents(upgrade, CONTENTS)) {
                    var data = disc.get(ModDataComponents.DISC_DATA.get());
                    if (data == null) continue;
                    if (data.source().equals(playing.get(player))) return;
                    var stamp = UploadedTracks.stamp(data.source());
                    if (stamp.isEmpty()) continue;
                    PacketDistributor.sendToPlayer(player, new BackpackDisc(data.source(), stamp.get(), data.title()));
                    playing.put(player, data.source());
                    return;
                }
            }
            if (playing.remove(player) != null) PacketDistributor.sendToPlayer(player, new BackpackDisc("", "", ""));
        }
    }
}

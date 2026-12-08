package com.example.examplemod.auth;

import com.example.examplemod.client.CityPublicDirectory;
import com.example.examplemod.client.screen.PlayerProfileScreen;
import com.example.examplemod.client.screen.AchievementToast;
import net.minecraft.server.level.ServerPlayer;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Optional supplement to a validated profile. No registration timestamps cross the game connection. */
@EventBusSubscriber(modid="createcityexpansioncore",bus=EventBusSubscriber.Bus.MOD)
public final class AchievementNetwork {
    private AchievementNetwork() {}
    public record Awards(UUID request, UUID player, boolean available, List<String> ids) implements CustomPacketPayload {
        public Awards {
            ids = List.copyOf(ids);
            if (ids.size()>64 || !available && !ids.isEmpty() || ids.stream().anyMatch(id -> !id.matches("[a-z0-9_]{1,48}")))
                throw new IllegalArgumentException("Invalid achievement list");
        }
        public static final Type<Awards> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(
                "createcityexpansioncore","profile_achievements"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Awards> CODEC = StreamCodec.of((buf, value) -> {
            buf.writeUUID(value.request);
            buf.writeUUID(value.player);
            buf.writeBoolean(value.available);
            buf.writeVarInt(value.ids.size());
            for (String id:value.ids) buf.writeUtf(id,48);
        }, buf -> {
            var request = buf.readUUID();
            var target = buf.readUUID();
            boolean available = buf.readBoolean();
            int count = buf.readVarInt();
            if (count<0 || count>64) throw new IllegalArgumentException("Invalid achievement count");
            List<String> ids = new ArrayList<>(count);
            for (int i=0;i<count;i++) ids.add(buf.readUtf(48));
            return new Awards(request,target,available,ids);
        });
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Notice(UUID ticket, String award) implements CustomPacketPayload {
        public Notice {
            if (!award.matches("[a-z0-9_]{1,48}")) throw new IllegalArgumentException("Invalid achievement ID");
        }
        public static final Type<Notice> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(
                "createcityexpansioncore","achievement_notice"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Notice> CODEC = StreamCodec.of((buf,value)->{
            buf.writeUUID(value.ticket);
            buf.writeUtf(value.award,48);
        },buf->new Notice(buf.readUUID(),buf.readUtf(48)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    // Only the server knows which award belongs to this single-use ticket and this connection's player.
    public record Shown(UUID ticket) implements CustomPacketPayload {
        public static final Type<Shown> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(
                "createcityexpansioncore","achievement_shown"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Shown> CODEC = StreamCodec.of(
                (buf,value)->buf.writeUUID(value.ticket), buf->new Shown(buf.readUUID()));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
        var notices=event.registrar("notices-1").optional();
        notices.playToClient(Notice.TYPE,Notice.CODEC,(notice,context)->context.enqueueWork(()->{
            if (CityPublicDirectory.currentConnection(context.connection()))
                AchievementToast.enqueue(context.connection(),notice);
        }));
        notices.playToServer(Shown.TYPE,Shown.CODEC,(shown,context)->context.enqueueWork(()->{
            if (context.player() instanceof ServerPlayer player &&
                    player.getServer().getPlayerList().getPlayer(player.getUUID())==player)
                AchievementNotices.get(player.getServer()).acknowledge(player.getUUID(),shown.ticket());
        }));
        event.registrar("awards-1").optional().playToClient(Awards.TYPE,Awards.CODEC,(message,context)->
                context.enqueueWork(()->{
                    if (CityPublicDirectory.currentConnection(context.connection()))
                        PlayerProfileScreen.acceptAwards(message);
                }));
    }
}

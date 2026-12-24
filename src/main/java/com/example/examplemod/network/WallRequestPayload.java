package com.example.examplemod.network;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.social.SocialWall;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Separate optional channels leave the friends and private chat protocols unchanged. */
@EventBusSubscriber(modid = CreateCityExpansionCore.MODID)
public record WallRequestPayload(UUID request, Action action, Filter filter, UUID author, UUID post,
                                 UUID comment, int page, String text, String query, Topic topic,
                                 Topic category, LinkKind linkKind, UUID linkId) implements CustomPacketPayload {
    public static final int MAX_QUERY = 48;
    // Keep v1 ordinals stable. The additional choices are sent on the negotiated v2 channel.
    public enum Action { LIST, POST, COMMENT, LIKE, DELETE_POST, DELETE_COMMENT, BOOKMARK }
    public enum Filter { ALL, FRIENDS, AUTHOR, SAVED }
    public enum Topic { ANY, GENERAL, TEAM, TRADE, EVENT, HELP }
    public enum LinkKind { NONE, PROJECT, CITY, BOARD }

    public WallRequestPayload(UUID request, Action action, Filter filter, UUID author, UUID post,
                              UUID comment, int page, String text) {
        this(request, action, filter, author, post, comment, page, text, "", Topic.ANY, Topic.GENERAL, LinkKind.NONE, null);
    }

    public static final Type<WallRequestPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(CreateCityExpansionCore.MODID, "wall_request_v1"));
    public static final StreamCodec<RegistryFriendlyByteBuf, WallRequestPayload> CODEC = StreamCodec.of((buf, p) -> {
        buf.writeUUID(p.request);
        buf.writeEnum(p.action);
        buf.writeEnum(p.filter);
        buf.writeNullable(p.author, (b, id) -> b.writeUUID(id));
        buf.writeNullable(p.post, (b, id) -> b.writeUUID(id));
        buf.writeNullable(p.comment, (b, id) -> b.writeUUID(id));
        buf.writeVarInt(p.page);
        buf.writeUtf(p.text, SocialWall.MAX_POST);
    }, buf -> new WallRequestPayload(buf.readUUID(), buf.readEnum(Action.class), buf.readEnum(Filter.class),
            buf.readNullable(b -> b.readUUID()), buf.readNullable(b -> b.readUUID()), buf.readNullable(b -> b.readUUID()),
            buf.readVarInt(), buf.readUtf(SocialWall.MAX_POST)));

    @Override public Type<WallRequestPayload> type() { return TYPE; }

    /** Same page response for both versions. A link contains a reference only, never a client-supplied title. */
    public record Extended(WallRequestPayload request) implements CustomPacketPayload {
        public static final Type<Extended> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(CreateCityExpansionCore.MODID, "wall_request_v2"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Extended> CODEC = StreamCodec.of((buf, payload) -> {
            var p = payload.request();
            WallRequestPayload.CODEC.encode(buf, p);
            buf.writeUtf(p.query(), MAX_QUERY);
            buf.writeEnum(p.topic());
            buf.writeEnum(p.category());
            buf.writeEnum(p.linkKind());
            buf.writeNullable(p.linkId(), (b, id) -> b.writeUUID(id));
        }, buf -> {
            var p = WallRequestPayload.CODEC.decode(buf);
            return new Extended(new WallRequestPayload(p.request(), p.action(), p.filter(), p.author(), p.post(),
                    p.comment(), p.page(), p.text(), buf.readUtf(MAX_QUERY), buf.readEnum(Topic.class),
                    buf.readEnum(Topic.class), buf.readEnum(LinkKind.class), buf.readNullable(b -> b.readUUID())));
        });

        @Override public Type<Extended> type() { return TYPE; }
    }

    public record WallStatePayload(CompoundTag data) implements CustomPacketPayload {
        public static final Type<WallStatePayload> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(CreateCityExpansionCore.MODID, "wall_state_v1"));
        public static final StreamCodec<RegistryFriendlyByteBuf, WallStatePayload> CODEC =
                StreamCodec.of((buf, p) -> buf.writeNbt(p.data), buf -> new WallStatePayload(buf.readNbt()));

        public WallStatePayload {
            if (data == null || !data.hasUUID("Request")) throw new IllegalArgumentException("Invalid wall response");
            var posts = data.getList("Posts", Tag.TAG_COMPOUND);
            if (posts.size() > SocialWall.PAGE_SIZE) throw new IllegalArgumentException("Oversized wall page");
            for (int i = 0; i < posts.size(); i++) {
                var post = posts.getCompound(i);
                if (post.getString("LinkName").length() > 100)
                    throw new IllegalArgumentException("Oversized wall link");
                var comments = post.getList("Comments", Tag.TAG_COMPOUND);
                if (comments.size() > SocialWall.MAX_COMMENTS) throw new IllegalArgumentException("Oversized discussion");
                checkEntry(post, SocialWall.MAX_POST);
                for (int j = 0; j < comments.size(); j++) checkEntry(comments.getCompound(j), SocialWall.MAX_COMMENT);
            }
        }

        private static void checkEntry(CompoundTag entry, int limit) {
            if (!entry.hasUUID("Id") || !entry.hasUUID("Author") || entry.getString("Text").length() > limit)
                throw new IllegalArgumentException("Invalid wall entry");
        }

        @Override public Type<WallStatePayload> type() { return TYPE; }
    }

    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1").optional();
        registrar.playToServer(TYPE, CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player && player.connection.hasChannel(WallStatePayload.TYPE))
                ctx.reply(new WallStatePayload(SocialWall.handle(player, p)));
        }));
        registrar.playToServer(Extended.TYPE, Extended.CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player && player.connection.hasChannel(WallStatePayload.TYPE))
                ctx.reply(new WallStatePayload(SocialWall.handle(player, p.request())));
        }));
        registrar.playToClient(WallStatePayload.TYPE, WallStatePayload.CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (com.example.examplemod.client.CityPublicDirectory.currentConnection(ctx.connection()))
                com.example.examplemod.client.screen.WallScreen.accept(p.data());
        }));
    }
}

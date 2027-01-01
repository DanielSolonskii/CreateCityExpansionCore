package com.example.examplemod.shop;

import com.example.examplemod.client.CityPublicDirectory;
import com.example.examplemod.client.shop.RrClient;
import com.example.examplemod.shop.RrProduct.Delivery;
import com.example.examplemod.shop.RrStore.Account;
import com.example.examplemod.shop.RrStore.Action;
import com.example.examplemod.shop.RrStore.Result;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid = "createcityexpansioncore", bus = EventBusSubscriber.Bus.MOD)
public final class RrNetwork {
    private static final Map<ServerPlayer, Integer> LAST_USE = new WeakHashMap<>();

    private static ResourceLocation id(String key) {
        return ResourceLocation.fromNamespaceAndPath("createcityexpansioncore", "rr_" + key);
    }

    public record Request(int sequence, Action action, String product, long revision,
                          int quote, int quantity) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(id("request"));
        static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.of(
                (buf, r) -> {
                    buf.writeVarInt(r.sequence);
                    buf.writeEnum(r.action);
                    buf.writeUtf(r.product, 48);
                    buf.writeVarLong(r.revision);
                    buf.writeVarInt(r.quote);
                    buf.writeVarInt(r.quantity);
                },
                buf -> new Request(buf.readVarInt(), buf.readEnum(Action.class), buf.readUtf(48),
                        buf.readVarLong(), buf.readVarInt(), buf.readVarInt()));
        @Override public Type<Request> type() { return TYPE; }
    }

    /** Private reply sent only to the account owner. Zero sequence denotes a grant. */
    public record State(int sequence, Result result, Account account, RrCatalog catalog) implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(id("state"));
        static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = StreamCodec.of(
                (buf, state) -> {
                    buf.writeVarInt(state.sequence);
                    buf.writeEnum(state.result);
                    buf.writeVarLong(state.account.revision());
                    buf.writeVarInt(state.account.balance());
                    buf.writeVarInt(RrProduct.CATALOG.size());
                    for (var item : RrProduct.CATALOG) {
                        buf.writeUtf(item.key, 48);
                        var offer = state.catalog.offers().get(item);
                        buf.writeVarInt(offer == null ? 0 : offer.price());
                        buf.writeVarInt(offer == null ? 0 : offer.quantity());
                        buf.writeVarInt(state.account.count(item));
                        buf.writeBoolean(state.account.wearing(item));
                    }
                }, buf -> {
                    int sequence = buf.readVarInt();
                    var result = buf.readEnum(Result.class);
                    long revision = buf.readVarLong();
                    int balance = buf.readVarInt();
                    int size = buf.readVarInt();
                    if (size < 0 || size > 1024) throw new IllegalArgumentException("Invalid shop size");
                    var stock = new HashMap<String, Integer>();
                    var offers = new HashMap<RrProduct, RrCatalog.Offer>();
                    var equipped = new HashMap<Delivery, String>();
                    for (int i = 0; i < size; i++) {
                        var key = buf.readUtf(48);
                        int price = buf.readVarInt(), quantity = buf.readVarInt();
                        int count = buf.readVarInt();
                        boolean active = buf.readBoolean();
                        var item = RrProduct.find(key);
                        if (item == null) continue;
                        if (price > 0) offers.put(item, new RrCatalog.Offer(price, quantity));
                        if (count <= 0) continue;
                        stock.put(key, count);
                        if (active) equipped.put(item.delivery, key);
                    }
                    return new State(sequence, result, new Account(revision, balance, stock, equipped), new RrCatalog(offers));
                });
        @Override public Type<State> type() { return TYPE; }
    }

    public record Look(UUID player, String companion, String trail) implements CustomPacketPayload {
        public static final Type<Look> TYPE = new Type<>(id("look"));
        static final StreamCodec<RegistryFriendlyByteBuf, Look> CODEC = StreamCodec.of(
                (buf, l) -> {
                    buf.writeUUID(l.player);
                    buf.writeUtf(l.companion, 48);
                    buf.writeUtf(l.trail, 48);
                }, buf -> new Look(buf.readUUID(), buf.readUtf(48), buf.readUtf(48)));
        @Override public Type<Look> type() { return TYPE; }
    }

    /** Optional extension. The original Look packet remains readable by earlier clients. */
    public record Accents(UUID player, List<String> keys) implements CustomPacketPayload {
        public static final Type<Accents> TYPE = new Type<>(id("accents"));
        static final StreamCodec<RegistryFriendlyByteBuf, Accents> CODEC = StreamCodec.of(
                (buf, a) -> {
                    buf.writeUUID(a.player);
                    buf.writeVarInt(a.keys.size());
                    for (String key : a.keys) buf.writeUtf(key, 48);
                }, buf -> {
                    var player = buf.readUUID();
                    int count = buf.readVarInt();
                    if (count < 0 || count > 32) throw new IllegalArgumentException("Invalid accessory count");
                    var keys = new ArrayList<String>(count);
                    for (int i=0; i<count; i++) keys.add(buf.readUtf(48));
                    return new Accents(player, List.copyOf(keys));
                });
        @Override public Type<Accents> type() { return TYPE; }
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("rr-trial-1").optional();
        registrar.playToServer(Request.TYPE, Request.CODEC, (r, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player && !(player instanceof FakePlayer)
                    && r.sequence > 0 && player.connection.hasChannel(State.TYPE)) handle(player, r);
        }));
        registrar.playToClient(State.TYPE, State.CODEC, (s, ctx) -> ctx.enqueueWork(() -> {
            if (CityPublicDirectory.currentConnection(ctx.connection())) RrClient.receive(s);
        }));
        registrar.playToClient(Look.TYPE, Look.CODEC, (look, ctx) -> ctx.enqueueWork(() -> {
            if (CityPublicDirectory.currentConnection(ctx.connection())) RrClient.receive(look);
        }));
        registrar.playToClient(Accents.TYPE, Accents.CODEC, (packet, ctx) -> ctx.enqueueWork(() -> {
            if (CityPublicDirectory.currentConnection(ctx.connection())) RrClient.receive(packet);
        }));
    }

    private static void handle(ServerPlayer player, Request request) {
        var store = RrStore.get(player.server);
        var id = player.getUUID();
        var before = store.account(id);
        boolean use = request.action == Action.USE;
        if (use && (!player.isAlive() || player.isSpectator() || player.isInvisible()
                || player.tickCount - LAST_USE.getOrDefault(player, -20) < 20)) {
            PacketDistributor.sendToPlayer(player, new State(request.sequence, Result.WAIT, before, store.catalog));
            return;
        }
        var result = store.apply(id, request);
        var after = store.account(id);
        if (result == Result.USED) {
            LAST_USE.put(player, player.tickCount);
            var particle = RrProduct.find(request.product) == RrProduct.HEARTS
                    ? ParticleTypes.HEART : ParticleTypes.FIREWORK;
            player.serverLevel().sendParticles(particle, player.getX(), player.getEyeY() + .6,
                    player.getZ(), 24, .45, .35, .45, .12);
        }
        PacketDistributor.sendToPlayer(player, new State(request.sequence, result, after, store.catalog));
        if (!before.equipped().equals(after.equipped())) {
            for (var viewer : player.serverLevel().players()) {
                if (viewer == player || viewer.getChunkTrackingView().contains(player.chunkPosition())) {
                    look(viewer, player);
                }
            }
        }
    }

    private static void look(ServerPlayer viewer, ServerPlayer player) {
        if (viewer.connection.hasChannel(Look.TYPE)) {
            var id = player.getUUID();
            var active = RrStore.get(player.server).account(id).equipped();
            PacketDistributor.sendToPlayer(viewer, new Look(id, active.getOrDefault(Delivery.COMPANION, ""),
                    active.getOrDefault(Delivery.TRAIL, "")));
            if (viewer.connection.hasChannel(Accents.TYPE)) {
                var additions = active.entrySet().stream()
                        .filter(e -> e.getKey().slot != null || e.getKey() == Delivery.AURA)
                        .map(Map.Entry::getValue).toList();
                PacketDistributor.sendToPlayer(viewer, new Accents(id, additions));
            }
        }
    }

    @EventBusSubscriber(modid = "createcityexpansioncore")
    public static final class Events {
        @SubscribeEvent public static void start(ServerStartedEvent event) {
            var server = event.getServer();
            RrStore.get(server).catalog = RrCatalog.load(server.getWorldPath(LevelResource.ROOT)
                    .resolve("serverconfig/ccec-rr-shop.json"));
        }

        @SubscribeEvent public static void join(PlayerEvent.PlayerLoggedInEvent event) {
            if (event.getEntity() instanceof ServerPlayer player && !(player instanceof FakePlayer)) look(player, player);
        }

        @SubscribeEvent public static void tracking(PlayerEvent.StartTracking event) {
            if (event.getEntity() instanceof ServerPlayer viewer && event.getTarget() instanceof ServerPlayer player) {
                look(viewer, player);
            }
        }

        @SubscribeEvent public static void commands(RegisterCommandsEvent event) {
            // Bare /rr opens the client shop. Only the server can credit a player's balance.
            var add = Commands.literal("add").requires(source ->
                    source.getEntity() instanceof ServerPlayer player && !(player instanceof FakePlayer)
                            && player.server.getPlayerList().isOp(player.getGameProfile()))
                    .then(Commands.argument("amount", IntegerArgumentType.integer(1, RrStore.LIMIT))
                            .executes(ctx -> credit(ctx, ctx.getSource().getPlayerOrException())));
            event.getDispatcher().register(Commands.literal("rr").then(add));
            var grant = Commands.literal("grant").requires(source -> source.hasPermission(4))
                    .then(Commands.argument("player", EntityArgument.player())
                    .then(Commands.argument("amount", IntegerArgumentType.integer(1, RrStore.LIMIT))
                            .executes(ctx -> credit(ctx, EntityArgument.getPlayer(ctx, "player")))));
            event.getDispatcher().register(Commands.literal("ccec").then(Commands.literal("rr").then(grant)));
        }

        private static int credit(CommandContext<CommandSourceStack> ctx, ServerPlayer player) {
            var store = RrStore.get(player.server);
            int amount = IntegerArgumentType.getInteger(ctx, "amount");
            if (!store.grant(player.getUUID(), amount)) {
                ctx.getSource().sendFailure(Component.literal("Превышен лимит тестового баланса RR."));
                return 0;
            }
            var account = store.account(player.getUUID());
            if (player.connection.hasChannel(State.TYPE)) {
                PacketDistributor.sendToPlayer(player, new State(0, Result.OK, account, store.catalog));
            }
            ctx.getSource().sendSuccess(() -> Component.literal(player.getScoreboardName()
                    + " +" + amount + " RR (тест), баланс " + account.balance() + " RR"), true);
            return 1;
        }
    }
}

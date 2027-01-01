package com.example.examplemod.wardrobe;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.UUID;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.network.PacketDistributor;

// Keep free rewards, appearance sync and commands confined to the integrated server.
@EventBusSubscriber(modid = "createcityexpansioncore", value = Dist.CLIENT)
public final class WardrobeServer {
    @SubscribeEvent
    public static void started(ServerStartedEvent event) {
        var server = event.getServer();
        var data = WardrobeData.get(server);
        if (data.historyImported) return;
        try {
            importVisits(data, server.getWorldPath(LevelResource.PLAYER_DATA_DIR), ".dat");
            importVisits(data, server.getWorldPath(LevelResource.PLAYER_STATS_DIR), ".json");
            data.historyImported = true;
            data.setDirty();
        } catch (IOException error) {
            LogUtils.getLogger().warn("Wardrobe player history import will retry on next startup", error);
        }
    }

    static void importVisits(WardrobeData data, Path directory, String suffix) throws IOException {
        if (Files.notExists(directory)) return;
        try (var files = Files.newDirectoryStream(directory, "*" + suffix)) {
            for (var file : files) {
                String name = file.getFileName().toString();
                if (name.length() != 36 + suffix.length() || !Files.isRegularFile(file)) continue;
                try {
                    var id = UUID.fromString(name.substring(0, 36));
                    // A save already present during alpha proves a visit by the time of this snapshot.
                    data.visit(id, Math.min(System.currentTimeMillis(), Files.getLastModifiedTime(file).toMillis()));
                } catch (IllegalArgumentException ignored) {
                    // Ignore files with non-player names.
                }
            }
        }
    }

    @SubscribeEvent
    public static void join(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && !(player instanceof FakePlayer)) {
            WardrobeData.get(player.server).visit(player.getUUID(), System.currentTimeMillis());
            send(player, player, 0);
        }
    }

    @SubscribeEvent
    public static void tracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer viewer && event.getTarget() instanceof ServerPlayer target) {
            send(viewer, target, 0);
        }
    }

    private static int playTicks(ServerPlayer player) {
        return player.getStats().getValue(net.minecraft.stats.Stats.CUSTOM, net.minecraft.stats.Stats.PLAY_TIME);
    }

    private static int flowerCount(ServerPlayer player) {
        int count = 0;
        var blocks = net.minecraft.core.registries.BuiltInRegistries.BLOCK;
        for (var holder : blocks.getTagOrEmpty(net.minecraft.tags.BlockTags.FLOWERS)) {
            if (!holder.is(net.minecraft.tags.BlockTags.SMALL_FLOWERS) && !holder.is(net.minecraft.tags.BlockTags.TALL_FLOWERS)
                    && holder.value() != net.minecraft.world.level.block.Blocks.PINK_PETALS
                    && holder.value() != net.minecraft.world.level.block.Blocks.SPORE_BLOSSOM
                    && holder.value() != net.minecraft.world.level.block.Blocks.CHORUS_FLOWER) continue;
            if (player.getStats().getValue(net.minecraft.stats.Stats.BLOCK_MINED, holder.value()) > 0 && ++count == 3) break;
        }
        return count;
    }

    @SubscribeEvent
    public static void progress(net.neoforged.neoforge.event.tick.PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer player && !(player instanceof FakePlayer) && player.tickCount % 20 == 0) {
            var data = WardrobeData.get(player.server);
            if ((data.ownedMask(player.getUUID()) & 6) != 6
                    && data.reward(player.getUUID(), playTicks(player), flowerCount(player))) send(player, player, 0);
        }
    }

    private static void send(ServerPlayer viewer, ServerPlayer target, int sequence) {
        if (!viewer.connection.hasChannel(WardrobeNetwork.State.TYPE)) return;
        var data = WardrobeData.get(target.server);
        var id = target.getUUID();
        boolean self = viewer == target;
        int ticks = self ? playTicks(target) : 0;
        int flowers = self ? flowerCount(target) : 0;
        if (self) data.reward(id, ticks, flowers);
        var state = new WardrobeNetwork.State(id, self ? data.ownedMask(id) : 0,
                data.outfit(id), Math.min(ticks, WardrobeData.WATCH_TICKS)/1200, flowers, sequence);
        if (viewer.connection.hasChannel(WardrobeNetwork.StyleState.TYPE)) {
            PacketDistributor.sendToPlayer(viewer, new WardrobeNetwork.StyleState(state, data.style(id)));
        } else PacketDistributor.sendToPlayer(viewer, state);
    }

    private static void publish(ServerPlayer player) {
        for (var viewer : player.serverLevel().players()) {
            if (viewer != player && viewer.getChunkTrackingView().contains(player.chunkPosition())) send(viewer, player, 0);
        }
    }

    static void handle(ServerPlayer player, WardrobeNetwork.Request request) {
        handle(player, request, null);
    }

    static void handle(ServerPlayer player, WardrobeNetwork.Request request, WardrobeStyle style) {
        if (request.sequence() <= 0 || player instanceof FakePlayer) return;
        var data = WardrobeData.get(player.server);
        data.reward(player.getUUID(), playTicks(player), flowerCount(player));
        if (request.action() == WardrobeNetwork.Action.SAVE && data.applyStyle(player.getUUID(), request.outfit(),
                style == null ? data.style(player.getUUID()) : style)) publish(player);
        send(player, player, request.sequence());
    }

    @SubscribeEvent
    public static void commands(RegisterCommandsEvent event) {
        var command = Commands.literal("wardrobe").requires(source -> source.hasPermission(2));
        command.then(Commands.literal("alpha_end").executes(ctx -> {
            long end = WardrobeData.get(ctx.getSource().getServer()).alphaEnd();
            var value = end == Long.MAX_VALUE ? "не задано" : Instant.ofEpochMilli(end).toString();
            ctx.getSource().sendSuccess(() -> Component.literal("Окончание альфы: " + value), false);
            return 1;
        }).then(Commands.argument("instant", StringArgumentType.greedyString()).executes(ctx -> {
            long end;
            try {
                end = Instant.parse(StringArgumentType.getString(ctx, "instant")).toEpochMilli();
                if (end <= 0) throw new DateTimeException("Invalid end");
            } catch (DateTimeException | ArithmeticException invalid) {
                ctx.getSource().sendFailure(Component.literal("Укажите дату и время ISO 8601 с часовым поясом."));
                return 0;
            }
            MinecraftServer server = ctx.getSource().getServer();
            WardrobeData.get(server).setAlphaEnd(end);
            for (var player : server.getPlayerList().getPlayers()) {
                send(player, player, 0);
                publish(player);
            }
            ctx.getSource().sendSuccess(() -> Component.literal("Окончание альфы: " + Instant.ofEpochMilli(end)), true);
            return 1;
        })));
        event.getDispatcher().register(Commands.literal("ccec").then(command));
    }
}

package com.example.examplemod.auth;

import com.example.examplemod.city.CityManager;
import com.example.examplemod.community.CityRecruitment;
import com.google.gson.JsonObject;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import net.minecraft.Util;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

/** Only explicitly confirmed applications leave the game. The backend owns the application list. */
@EventBusSubscriber(modid = "createcityexpansioncore")
public final class CityApplicationRelay {
    private static volatile CityApplicationRelay active;
    private final MinecraftServer server;
    private final GameBackendClient client;
    private final String serverId;
    private final Map<UUID, Long> cooldowns = new HashMap<>();
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(2, 2, 0, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(8), task -> {
                var thread = new Thread(task, "CCEC city applications");
                thread.setDaemon(true);
                return thread;
            });

    private CityApplicationRelay(MinecraftServer server) {
        this.server = server;
        serverId = AuthenticationServerConfig.SERVER_ID.get();
        client = new GameBackendClient(AuthenticationServerConfig.BACKEND.get(), System.getenv("CCEC_BACKEND_SECRET"));
    }

    @SubscribeEvent public static void start(ServerStartedEvent event) {
        if (AuthenticationServerConfig.MODE.get() != AuthenticationServerConfig.Mode.REQUIRED) return;
        try {
            active = new CityApplicationRelay(event.getServer());
        } catch (RuntimeException unavailable) {
            active = null;
        }
    }

    @SubscribeEvent public static void stop(ServerStoppingEvent event) {
        var relay = active;
        if (relay == null || relay.server != event.getServer()) return;
        active = null;
        relay.worker.shutdownNow();
    }

    public static boolean available(ServerPlayer player) {
        var relay = active;
        return relay != null && relay.server.isSameThread() && relay.server == player.server
                && !(player instanceof FakePlayer) && relay.server.getPlayerList().getPlayer(player.getUUID()) == player
                && AuthenticationBootstrap.required() && player.getUUID().equals(player.getGameProfile().getId())
                && AuthenticationBootstrap.verified(player.getGameProfile(), player.connection.getConnection());
    }

    static boolean reserve(Map<UUID, Long> cooldowns, UUID actor, long now) {
        cooldowns.values().removeIf(until -> until <= now);
        return cooldowns.putIfAbsent(actor, now + 15_000L) == null;
    }

    public static String submit(ServerPlayer player, UUID cityId, long expiresAt) {
        var relay = active;
        if (relay == null || !available(player)) return "unavailable";
        UUID actor = player.getUUID();
        var cities = CityManager.get(relay.server.overworld());
        if (cities.getMemberCity(actor) != null) return "membership";
        var listing = CityRecruitment.get(relay.server).active(cities.getCity(cityId), System.currentTimeMillis());
        if (listing == null || listing.expiresAt() != expiresAt) return "closed";
        if (!reserve(relay.cooldowns, actor, Util.getMillis())) return "busy";
        try {
            CompletableFuture.supplyAsync(() -> relay.post(actor, cityId), relay.worker)
                    .orTimeout(7, TimeUnit.SECONDS)
                    .exceptionally(error -> "unavailable")
                    .thenAccept(result -> {
                        if (active == relay) relay.server.execute(() -> {
                            if (active == relay && available(player)) player.sendSystemMessage(
                                    Component.translatable("gui.createcityexpansioncore.recruit.application." + result));
                        });
                    });
            return "sending";
        } catch (RejectedExecutionException full) {
            return "busy";
        }
    }

    private String post(UUID actor, UUID city) {
        if (active != this) return "unavailable";
        try {
            return result(client.post("api/internal/game/city-application",
                    Map.of("serverId", serverId, "actor", actor, "city", city)));
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (Exception unavailable) {
            // An uncertain outcome must never trigger automatic resubmission.
        }
        return "unavailable";
    }

    static String result(JsonObject response) {
        if (response == null || !response.has("result") || !response.get("result").isJsonPrimitive()
                || !response.getAsJsonPrimitive("result").isString()) return "unavailable";
        String code = response.get("result").getAsString();
        return switch (code) {
            case "ok", "pending", "closed", "membership", "busy" -> code;
            default -> "unavailable";
        };
    }
}

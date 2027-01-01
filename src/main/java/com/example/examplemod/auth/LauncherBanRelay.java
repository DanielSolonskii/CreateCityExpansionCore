package com.example.examplemod.auth;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.mixin.StoredUserAccess;
import com.mojang.authlib.GameProfile;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.players.UserBanList;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Snapshot on the game thread. Only UUIDs and expiry times leave the server. */
@EventBusSubscriber(modid = CreateCityExpansionCore.MODID)
public final class LauncherBanRelay {
    private static LauncherBanRelay active;
    private final MinecraftServer server;
    private final GameBackendClient client;
    private final String serverId;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(r -> {
        var thread = new Thread(r, "CCEC launcher bans");
        thread.setDaemon(true);
        return thread;
    });
    private record Snapshot(String serverId, long observedAt, Map<UUID, Long> expiresAt) {}
    private volatile Snapshot latest;
    private Snapshot sent;

    private LauncherBanRelay(MinecraftServer server) {
        this.server = server;
        serverId = AuthenticationServerConfig.SERVER_ID.get();
        client = new GameBackendClient(AuthenticationServerConfig.BACKEND.get(), System.getenv("CCEC_BACKEND_SECRET"));
        capture();
        worker.scheduleWithFixedDelay(this::publish, 0, 2, TimeUnit.SECONDS);
    }

    public static Map<UUID, Long> timedBans(UserBanList bans) {
        var entries = new HashMap<UUID, Long>();
        for (var entry : bans.getEntries()) {
            if (entry.getExpires() != null && ((StoredUserAccess) entry).ccec$user() instanceof GameProfile profile)
                entries.put(profile.getId(), entry.getExpires().getTime());
        }
        return Map.copyOf(entries);
    }

    private void capture() {
        latest = new Snapshot(serverId, System.currentTimeMillis(), timedBans(server.getPlayerList().getBans()));
    }

    private void publish() {
        Snapshot state = latest;
        if (sent != null && state.observedAt() - sent.observedAt() < 30_000
                && state.expiresAt().equals(sent.expiresAt())) return;
        try {
            client.post("api/internal/game/bans", state);
            sent = state;
        } catch (Exception offline) {
            // A lost response might have applied a change. Resend even if a pardon restores the old set.
            sent = null;
        }
    }

    @SubscribeEvent public static void start(ServerStartedEvent event) {
        if (AuthenticationServerConfig.MODE.get() != AuthenticationServerConfig.Mode.REQUIRED) return;
        try { active = new LauncherBanRelay(event.getServer()); }
        catch (IllegalArgumentException unavailable) { active = null; }
    }

    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        if (active != null && active.server == event.getServer() && active.server.getTickCount() % 40 == 0)
            active.capture();
    }

    @SubscribeEvent public static void stop(ServerStoppingEvent event) {
        if (active == null || active.server != event.getServer()) return;
        active.capture();
        active.worker.execute(active::publish);
        active.worker.shutdown();
        active = null;
    }
}

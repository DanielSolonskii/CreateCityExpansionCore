package com.example.examplemod.auth;

import com.example.examplemod.auth.AchievementNetwork.Awards;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.minecraft.Util;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Server-thread cache. Only the bounded HTTP lookup runs off-thread. */
@EventBusSubscriber(modid="createcityexpansioncore")
public final class AchievementRelay {
    private record Entry(long expires, List<String> ids) {}
    private record Viewer(ServerPlayer player, Consumer<List<String>> receive) {}
    private static AchievementRelay active;
    private final Map<UUID,Entry> cache = new LinkedHashMap<>();
    private final Map<UUID,List<Viewer>> waiting = new HashMap<>();
    private final String serverId = AuthenticationServerConfig.SERVER_ID.get();
    private final GameBackendClient backend = new GameBackendClient(AuthenticationServerConfig.BACKEND.get(),
            System.getenv("CCEC_BACKEND_SECRET"));
    private final ExecutorService worker = Executors.newFixedThreadPool(3,r -> {
        var thread = new Thread(r,"Profile achievements");
        thread.setDaemon(true);
        return thread;
    });

    private AchievementRelay() {}

    @SubscribeEvent public static void start(ServerStartedEvent event) {
        if (AuthenticationServerConfig.MODE.get()!=AuthenticationServerConfig.Mode.REQUIRED) return;
        try { active = new AchievementRelay(); }
        catch (IllegalArgumentException unavailable) { active = null; }
    }

    @SubscribeEvent public static void stop(ServerStoppingEvent event) {
        if (active!=null) active.worker.shutdownNow();
        active=null;
    }

    public static void send(ServerPlayer player, UUID request, UUID target) {
        if (!player.connection.hasChannel(Awards.TYPE)) return;
        var viewer=new Viewer(player,ids -> PacketDistributor.sendToPlayer(player,
                new Awards(request,target,ids!=null,ids==null ? List.of() : ids)));
        if (active==null) viewer.receive().accept(null);
        else active.lookup(viewer,target);
    }

    @SubscribeEvent public static void join(PlayerEvent.PlayerLoggedInEvent event) {
        if (active==null || !(event.getEntity() instanceof ServerPlayer player) || player instanceof FakePlayer) return;
        if (!player.connection.hasChannel(AchievementNetwork.Notice.TYPE)
                || !player.connection.hasChannel(AchievementNetwork.Shown.TYPE)) return;
        // A previous profile lookup may predate an award. Always check the account on login.
        active.checkLogin(player,0);
    }

    @SubscribeEvent public static void leave(PlayerEvent.PlayerLoggedOutEvent event) {
        if (active!=null && event.getEntity() instanceof ServerPlayer player && !(player instanceof FakePlayer))
            AchievementNotices.get(player.getServer()).disconnect(player.getUUID());
    }

    private void checkLogin(ServerPlayer player,int attempt) {
        UUID id=player.getUUID();
        var server=player.getServer();
        cache.remove(id);
        lookup(new Viewer(player,ids -> {
            if (ids==null) {
                // A busy login wave or a transient backend failure must not consume any awards.
                if (attempt<2) CompletableFuture.delayedExecutor(attempt==0 ? 6 : 15,TimeUnit.SECONDS)
                        .execute(()->server.execute(()->{
                            if (active==this && server.getPlayerList().getPlayer(id)==player)
                                checkLogin(player,attempt+1);
                        }));
                return;
            }
            if (!ids.isEmpty()) AchievementNotices.get(server).offer(id,ids).forEach((ticket,award)->
                    PacketDistributor.sendToPlayer(player,new AchievementNetwork.Notice(ticket,award)));
        }),id);
    }

    private void lookup(Viewer viewer,UUID target) {
        var entry=cache.get(target);
        if (entry!=null && entry.expires()>Util.getMillis()) {
            viewer.receive().accept(entry.ids());
            return;
        }
        var viewers=waiting.get(target);
        if (viewers!=null) {
            if (viewers.size()<64) viewers.add(viewer);
            else viewer.receive().accept(null);
            return;
        }
        if (waiting.size()>=24) {
            viewer.receive().accept(null);
            return;
        }
        var server=viewer.player().getServer();
        var group=new ArrayList<Viewer>();
        group.add(viewer);
        waiting.put(target,group);
        worker.execute(()->{
            var ids=fetch(target);
            server.execute(()->{
                if (active!=this) return;
                waiting.remove(target);
                if (cache.size()>=512) cache.remove(cache.keySet().iterator().next());
                cache.put(target,new Entry(Util.getMillis()+(ids==null?5000:60000),ids));
                group.forEach(recipient->{
                    if (server.getPlayerList().getPlayer(recipient.player().getUUID())==recipient.player()) recipient.receive().accept(ids);
                });
            });
        });
    }

    private List<String> fetch(UUID target) {
        try {
            var json=backend.post("api/internal/game/achievements",Map.of("serverId",serverId,"character",target));
            var values=json.getAsJsonArray("achievements");
            if (values==null || values.size()>64) return null;
            var ids=new LinkedHashSet<String>();
            for (var value:values) {
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()
                        || !value.getAsString().matches("[a-z0-9_]{1,48}")) return null;
                ids.add(value.getAsString());
            }
            return List.copyOf(ids);
        } catch (Exception unavailable) {
            // Profile and login remain usable during backend outages.
            return null;
        }
    }
}

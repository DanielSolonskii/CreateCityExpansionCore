package com.example.examplemod.auth;

import com.example.examplemod.auth.LauncherSkinNetwork.Skin;
import java.io.ByteArrayInputStream;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid="createcityexpansioncore")
public final class LauncherSkinRelay {
    private static LauncherSkinRelay active;
    private final Map<UUID,Skin> online=new HashMap<>();
    private final GameBackendClient client=new GameBackendClient(AuthenticationServerConfig.BACKEND.get(),System.getenv("CCEC_BACKEND_SECRET"));
    private final String serverId=AuthenticationServerConfig.SERVER_ID.get();
    private final ThreadPoolExecutor worker=new ThreadPoolExecutor(3,3,30,TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(128),r->{var t=new Thread(r,"Launcher skins"); t.setDaemon(true); return t;},
        new ThreadPoolExecutor.DiscardPolicy());

    @SubscribeEvent public static void start(ServerStartedEvent event) {
        if (AuthenticationServerConfig.MODE.get()!=AuthenticationServerConfig.Mode.REQUIRED) return;
        try { active=new LauncherSkinRelay(); }
        catch (RuntimeException unavailable) { active=null; }
    }

    @SubscribeEvent public static void stop(ServerStoppingEvent event) {
        if (active!=null) {
            active.worker.shutdownNow();
            active.contacts.shutdownNow();
        }
        active=null;
    }

    private static void send(ServerPlayer viewer,Skin skin) {
        if (viewer.connection.hasChannel(Skin.TYPE)) PacketDistributor.sendToPlayer(viewer,skin);
    }

    private Skin lookup(UUID id) throws Exception {
        var response=client.post("api/internal/game/launcher-skin",Map.of("serverId",serverId,"character",id));
        if (!response.has("skin")) return null;
        var skin=response.getAsJsonObject("skin");
        byte[] png=Base64.getDecoder().decode(skin.get("png").getAsString());
        var image=ImageIO.read(new ByteArrayInputStream(png));
        if (image==null || image.getWidth()!=64 || image.getHeight()!=64) return null;
        return new Skin(id,skin.get("slim").getAsBoolean(),image.getRGB(0,0,64,64,null,0,64));
    }

    // Contact lookups must not compete with logins for queue space.
    private final ThreadPoolExecutor contacts=new ThreadPoolExecutor(2,2,30,TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(128),r->{var t=new Thread(r,"Contact skins"); t.setDaemon(true); return t;});
    private final com.google.common.cache.Cache<UUID,Optional<Skin>> cached=
        com.google.common.cache.CacheBuilder.newBuilder().maximumSize(256).expireAfterWrite(5,TimeUnit.MINUTES).build();

    // Accessed only on the server thread. Replacing an entry invalidates its pending response.
    private static final class Contact {
        Skin sent;
        long refreshAt;
    }
    private final Map<UUID,LinkedHashMap<UUID,Contact>> viewers=new HashMap<>();

    public static void showContact(ServerPlayer viewer,UUID id) {
        var relay=active;
        var server=viewer.getServer();
        if (relay==null || server.getPlayerList().getPlayer(id)!=null || !viewer.connection.hasChannel(Skin.TYPE)) return;
        var recent=relay.viewers.computeIfAbsent(viewer.getUUID(),key->new LinkedHashMap<>(32,.75f,true));
        var previous=recent.get(id);
        long now=net.minecraft.Util.getMillis();
        if (previous!=null && now<previous.refreshAt) return;
        var request=new Contact();
        request.refreshAt=now+30000;
        if (previous!=null) request.sent=previous.sent;
        try {
            relay.contacts.execute(()->{
                Optional<Skin> result;
                try { result=relay.cached.get(id,()->Optional.ofNullable(relay.lookup(id))); }
                catch (Exception unavailable) { return; }
                server.execute(()->{
                    if (active!=relay || server.getPlayerList().getPlayer(viewer.getUUID())!=viewer
                            || server.getPlayerList().getPlayer(id)!=null || recent.get(id)!=request) return;
                    var skin=result.orElse(null);
                    if (request.sent!=skin) send(viewer,skin==null ? new Skin(id,false,null) : skin);
                    request.sent=skin;
                    request.refreshAt=net.minecraft.Util.getMillis()+300000;
                });
            });
        } catch (RejectedExecutionException busy) { return; }
        recent.put(id,request);
        if (recent.size()>32) {
            var oldest=recent.pollFirstEntry();
            if (oldest.getValue().sent!=null) send(viewer,new Skin(oldest.getKey(),false,null));
        }
    }

    @SubscribeEvent public static void join(PlayerEvent.PlayerLoggedInEvent event) {
        var relay=active;
        if (relay==null || !(event.getEntity() instanceof ServerPlayer player) || player instanceof FakePlayer) return;
        var server=player.getServer();
        var id=player.getUUID();
        relay.cached.invalidate(id);
        relay.viewers.forEach((viewerId,recent)->{
            var old=recent.remove(id);
            var viewer=server.getPlayerList().getPlayer(viewerId);
            if (old!=null && old.sent!=null && viewer!=null) send(viewer,new Skin(id,false,null));
        });
        relay.online.values().forEach(skin->send(player,skin));
        relay.worker.execute(()->{
            try {
                var packet=relay.lookup(id);
                if (packet==null) return;
                server.execute(()->{
                    if (active!=relay || server.getPlayerList().getPlayer(id)!=player) return;
                    relay.online.put(id,packet);
                    server.getPlayerList().getPlayers().forEach(viewer->send(viewer,packet));
                });
            } catch (Exception unavailable) {
                // Login must remain independent of the cosmetic service.
            }
        });
    }

    @SubscribeEvent public static void leave(PlayerEvent.PlayerLoggedOutEvent event) {
        if (active==null || !(event.getEntity() instanceof ServerPlayer player)) return;
        var id=player.getUUID();
        active.viewers.remove(id);
        var last=active.online.remove(id);
        if (last!=null) {
            active.cached.put(id,Optional.of(last));
            var clear=new Skin(id,false,null);
            for (var viewer:player.getServer().getPlayerList().getPlayers()) if (viewer!=player) send(viewer,clear);
        }
    }
}

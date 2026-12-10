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
        if (active!=null) active.worker.shutdownNow();
        active=null;
    }

    private static void send(ServerPlayer viewer,Skin skin) {
        if (viewer.connection.hasChannel(Skin.TYPE)) PacketDistributor.sendToPlayer(viewer,skin);
    }

    @SubscribeEvent public static void join(PlayerEvent.PlayerLoggedInEvent event) {
        var relay=active;
        if (relay==null || !(event.getEntity() instanceof ServerPlayer player) || player instanceof FakePlayer) return;
        var server=player.getServer();
        var id=player.getUUID();
        relay.online.values().forEach(skin->send(player,skin));
        relay.worker.execute(()->{
            try {
                var response=relay.client.post("api/internal/game/launcher-skin",Map.of("serverId",relay.serverId,"character",id));
                if (!response.has("skin")) return;
                var skin=response.getAsJsonObject("skin");
                byte[] png=Base64.getDecoder().decode(skin.get("png").getAsString());
                var image=ImageIO.read(new ByteArrayInputStream(png));
                if (image==null || image.getWidth()!=64 || image.getHeight()!=64) return;
                var packet=new Skin(id,skin.get("slim").getAsBoolean(),image.getRGB(0,0,64,64,null,0,64));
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
        if (active.online.remove(id)!=null) {
            var clear=new Skin(id,false,null);
            for (var viewer:player.getServer().getPlayerList().getPlayers()) if (viewer!=player) send(viewer,clear);
        }
    }
}

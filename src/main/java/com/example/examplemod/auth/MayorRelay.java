package com.example.examplemod.auth;

import com.example.examplemod.community.MayorDesk;
import com.example.examplemod.community.MayorOffice;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** One bounded refresh per exchange, only for open desks or explicit notification subscriptions. */
@EventBusSubscriber(modid="createcityexpansioncore")
public final class MayorRelay {
    private record Watch(UUID city,UUID actor) {}
    private record Snapshot(UUID city,UUID actor,long at,JsonObject desk) {}
    private record Ack(UUID id,String result) {}
    private record Batch(String serverId,Snapshot snapshot,List<Ack> results) {}
    private record Command(UUID id,UUID actor,UUID city,String kind,JsonObject args,long expires) {}
    private record Reply(List<Command> commands,Watch watch) {}

    private static volatile MayorRelay active;
    private static final Gson JSON = new Gson();
    private static final Logger LOG = LoggerFactory.getLogger(MayorRelay.class);
    private final String serverId;
    private final MinecraftServer server;
    private final GameBackendClient client;
    private final ScheduledExecutorService worker;
    private Batch outgoing;
    private long nextWarning;

    private MayorRelay(MinecraftServer server) {
        this.server=server;
        serverId=AuthenticationServerConfig.SERVER_ID.get();
        client=new GameBackendClient(AuthenticationServerConfig.BACKEND.get(),System.getenv("CCEC_BACKEND_SECRET"));
        outgoing=new Batch(serverId,null,List.of());
        worker=Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread=new Thread(r,"CCEC mayor relay");
            thread.setDaemon(true);
            return thread;
        });
    }

    @SubscribeEvent public static void start(ServerStartedEvent event) {
        if(AuthenticationServerConfig.MODE.get()!=AuthenticationServerConfig.Mode.REQUIRED) return;
        try {
            var relay=new MayorRelay(event.getServer());
            active=relay;
            relay.worker.scheduleWithFixedDelay(relay::exchange,2,2,TimeUnit.SECONDS);
        } catch(RuntimeException disabled) {
            LOG.warn("Mayor relay is unavailable. Check game bridge configuration.");
        }
    }

    @SubscribeEvent public static void stop(ServerStoppingEvent event) {
        MayorRelay relay=active;
        if(relay==null || relay.server!=event.getServer()) return;
        active=null;
        relay.worker.shutdownNow();
    }

    private void exchange() {
        try {
            var reply=JSON.fromJson(client.post("api/internal/game/mayor",outgoing),Reply.class);
            if(reply==null || reply.commands()==null || reply.commands().size()>4) throw new IllegalStateException();
            outgoing=new Batch(serverId,null,List.of());
            if(reply.watch()!=null || !reply.commands().isEmpty()) {
                // A slow tick must not allow a second overlapping batch of game mutations.
                outgoing=server.submit(()->process(reply)).get();
                if(outgoing.snapshot()!=null && JSON.toJson(outgoing.snapshot()).length()>524288) {
                    outgoing=new Batch(serverId,null,outgoing.results());
                    warn();
                }
            }
        } catch(InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch(Exception failure) {
            // Keep receipts through outages, but do not let an old snapshot obstruct a new exchange.
            if(outgoing.snapshot()!=null) outgoing=new Batch(serverId,null,outgoing.results());
            warn();
        }
    }

    private synchronized void warn() {
        long now=System.currentTimeMillis();
        if(now>=nextWarning) {
            nextWarning=now+300_000L;
            LOG.warn("Mayor relay deferred a game exchange. Check backend version and availability.");
        }
    }

    private Batch process(Reply reply) {
        var results=new ArrayList<Ack>();
        if(active!=this) return new Batch(serverId,null,List.of());
        for(var command:reply.commands()) {
            if(command==null || command.id()==null) continue;
            String result="stale";
            long now=System.currentTimeMillis();
            if(command.expires()>=now && command.expires()<=now+60_000L) {
                try {
                    result=MayorDesk.execute(server,command.actor(),command.city(),command.kind(),command.args(),command.id());
                } catch(RuntimeException failure) {
                    result="unconfirmed";
                    warn();
                }
            }
            results.add(new Ack(command.id(),result!=null && result.matches("[a-z_]{1,32}")?result:"invalid"));
        }
        Snapshot snapshot=null;
        Watch watch=reply.watch();
        if(watch!=null && watch.actor()!=null && watch.city()!=null) {
            try {
                var view=MayorDesk.view(server,watch.actor(),watch.city());
                if(view==null) view=MayorOffice.view(server,watch.actor(),watch.city());
                snapshot=new Snapshot(watch.city(),watch.actor(),System.currentTimeMillis(),view);
            } catch(RuntimeException unavailable) {
                warn();
            }
        }
        return new Batch(serverId,snapshot,results);
    }
}

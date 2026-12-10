package com.example.examplemod.auth;

import com.example.examplemod.community.CommunityInbox;
import com.example.examplemod.social.*;
import com.google.gson.Gson;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.*;

@EventBusSubscriber(modid="createcityexpansioncore")
public final class LauncherSocialRelay {
    private record Job(UUID id, UUID actor, String kind, UUID target, long revision, long expires) {}
    private record Contact(UUID id, String name, String relation, boolean online) {}
    private record Event(UUID id, String kind, String name, long time, boolean read) {}
    private record Snapshot(UUID id, long revision, List<Contact> contacts, List<Event> events, String result) {}
    private record Batch(String serverId, List<Snapshot> results) {}

    private static LauncherSocialRelay active;
    private final MinecraftServer server;
    private final GameBackendClient client;
    private final String serverId;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(r -> {
        var t = new Thread(r,"CCEC launcher social");
        t.setDaemon(true);
        return t;
    });
    private List<Snapshot> results = List.of();

    private LauncherSocialRelay(MinecraftServer server) {
        this.server = server;
        serverId = AuthenticationServerConfig.SERVER_ID.get();
        client = new GameBackendClient(AuthenticationServerConfig.BACKEND.get(),System.getenv("CCEC_BACKEND_SECRET"));
    }

    @SubscribeEvent public static void started(ServerStartedEvent event) {
        if (AuthenticationServerConfig.MODE.get()!=AuthenticationServerConfig.Mode.REQUIRED) return;
        try {
            var relay = new LauncherSocialRelay(event.getServer());
            active = relay;
            relay.worker.scheduleWithFixedDelay(relay::poll, 2, 2, TimeUnit.SECONDS);
        } catch (RuntimeException unavailable) { active=null; }
    }

    @SubscribeEvent public static void stopped(ServerStoppingEvent event) {
        var relay=active;
        active=null;
        if (relay!=null) relay.worker.shutdownNow();
    }

    private void poll() {
        try {
            var response = client.post("api/internal/game/launcher-social", new Batch(serverId,results));
            var jobs = new Gson().fromJson(response.get("jobs"),Job[].class);
            if (jobs.length>8) return;
            results=List.of();
            if (jobs.length==0) return;
            results=server.submit(() -> Arrays.stream(jobs)
                .filter(j -> active==this && j.expires()>=System.currentTimeMillis())
                .map(this::process).toList()).get(5,TimeUnit.SECONDS);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (Exception unavailable) {
            // A failed exchange retains results for redelivery. Revisions guard repeated mutations.
        }
    }

    private Snapshot process(Job job) {
        var data=SocialSavedData.get(server);
        var book=data.book;
        var inbox=CommunityInbox.get(server);
        var actor=job.actor();
        var target=job.target();
        String result="ok";
        if ("READ".equals(job.kind())) {
            inbox.read(actor,target);
        } else if (!"LIST".equals(job.kind())) {
            if (!Set.of("REQUEST","ACCEPT","DECLINE","CANCEL","REMOVE").contains(job.kind()))
                throw new IllegalArgumentException();
            long now=System.currentTimeMillis();
            result=book.apply(actor,target,SocialBook.Action.valueOf(job.kind()),job.revision(),"",0,now,job.id());
            if ("ok".equals(result)) {
                data.setDirty();
                if ("CANCEL".equals(job.kind()) || "DECLINE".equals(job.kind()))
                    inbox.resolvePeer("CANCEL".equals(job.kind()) ? target : actor,
                        "CANCEL".equals(job.kind()) ? actor : target,"friend_request","friend_request_closed");
                boolean request="REQUEST".equals(job.kind());
                if ("ACCEPT".equals(job.kind())) inbox.readPeer(actor,target,"friend_request");
                if (request || "ACCEPT".equals(job.kind())) {
                    inbox.add(target,job.id(),request?"friend_request":"friend_accepted",actor,null,null,
                            PlayerNames.name(server,actor),now);
                    var online=server.getPlayerList().getPlayer(target);
                    if (online!=null) SocialService.notify(online,actor,request?"new_request":"accepted");
                }
            }
        }
        var contacts=book.contacts(actor).stream()
            .filter(id -> Set.of("FRIEND","INCOMING","OUTGOING").contains(book.relation(actor,id).name()))
            .map(id -> new Contact(id,PlayerNames.name(server,id),book.relation(actor,id).name(),
                    server.getPlayerList().getPlayer(id)!=null))
            .sorted(Comparator.comparing(Contact::name,String.CASE_INSENSITIVE_ORDER)).toList();
        var events=inbox.history(actor).stream()
            .map(e -> new Event(e.id(),e.kind(),e.name(),e.time(),e.read()))
            .sorted(Comparator.comparingLong(Event::time).reversed()).toList();
        return new Snapshot(job.id(),book.revision(actor),contacts,events,result);
    }
}

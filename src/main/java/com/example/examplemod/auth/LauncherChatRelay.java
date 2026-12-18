package com.example.examplemod.auth;

import com.example.examplemod.alliance.*;
import com.example.examplemod.city.CityManager;
import com.example.examplemod.community.*;
import com.example.examplemod.network.GroupNetwork.Request;
import com.example.examplemod.social.*;
import com.google.gson.Gson;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.*;

@EventBusSubscriber(modid="createcityexpansioncore")
public final class LauncherChatRelay {
    record Job(UUID id, UUID actor, String op, String type, UUID target, String message,
               String text, List<UUID> members, int page, long expires) {}
    record Room(String type, UUID id, String name, String preview, long time, int unread, boolean blocked) {}
    record Line(String id, UUID author, String name, String text, long time, List<ChatReactions.Chip> reactions) {}
    record Reply(UUID id, UUID actor, String result, List<Room> rooms, List<Line> messages, boolean older, UUID selected) {}
    private record Batch(String serverId, List<Reply> results) {}
    private static volatile LauncherChatRelay active;
    private final MinecraftServer server;
    private final GameBackendClient client;
    private final String serverId;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(r -> {
        var t = new Thread(r,"CCEC launcher chat");
        t.setDaemon(true);
        return t;
    });
    private List<Reply> replies = List.of();
    private long deadline;

    private LauncherChatRelay(MinecraftServer server) {
        this.server = server;
        serverId = AuthenticationServerConfig.SERVER_ID.get();
        client = new GameBackendClient(AuthenticationServerConfig.BACKEND.get(),System.getenv("CCEC_BACKEND_SECRET"));
    }

    @SubscribeEvent public static void started(ServerStartedEvent e) {
        if (AuthenticationServerConfig.MODE.get()!=AuthenticationServerConfig.Mode.REQUIRED) return;
        try {
            var relay = new LauncherChatRelay(e.getServer());
            active = relay;
            relay.worker.scheduleWithFixedDelay(relay::poll, 800, 700, TimeUnit.MILLISECONDS);
        } catch (RuntimeException unavailable) { active = null; }
    }

    @SubscribeEvent public static void stopped(ServerStoppingEvent e) {
        var relay = active;
        active = null;
        if (relay != null) relay.worker.shutdownNow();
    }

    private void poll() {
        try {
            if (System.currentTimeMillis() > deadline) replies = List.of();
            var response = client.post("api/internal/game/launcher-chat",new Batch(serverId,replies));
            replies = List.of();
            var jobs = new Gson().fromJson(response.get("jobs"), Job[].class);
            if (jobs.length == 0 || jobs.length > 4) return;
            deadline = System.currentTimeMillis() + 10000;
            replies = server.submit(() -> Arrays.stream(jobs)
                    .filter(j -> active == this && j.expires >= System.currentTimeMillis())
                    .map(j -> process(server,j)).toList()).get(5,TimeUnit.SECONDS);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (Exception offline) {
            // Retry only completed replies. Never log message bodies or credentials.
        }
    }

    private static Reply error(Job j,String reason) {
        return new Reply(j.id,j.actor,reason,List.of(),List.of(),false,null);
    }

    static Reply process(MinecraftServer server, Job j) {
        try {
            var data = SocialSavedData.get(server);
            var book = data.book;
            var inbox = CommunityInbox.get(server);
            var groups = FriendGroups.get(server);
            var manager = CityManager.get(server.overworld());
            var town = manager.getMemberCity(j.actor);
            var alliances = AllianceSavedData.get(server);
            var union = town == null ? null : alliances.book.city(town.getId());
            if (union != null && !town.getOwner().equals(j.actor) && town.getMember(j.actor) == null) union = null;
            long now = System.currentTimeMillis();
            boolean group = j.type.equals("group"), direct = j.type.equals("direct");
            UUID selected = j.target;
            if (j.page < 0 || j.page > 4) return error(j,"invalid");
            if (!j.op.equals("LIST") && !j.op.equals("FIND")) {
                String result;
                if (direct) {
                    result = direct(server,j,data,inbox,now);
                } else if (group) {
                    var action = Request.Action.valueOf(j.op);
                    var request = new Request(j.id,action,j.target,j.message == null ? null : UUID.fromString(j.message),
                            j.text,j.members,j.page);
                    result = groups.apply(j.actor,book,request,now);
                    if (result.equals("ok")) {
                        groups.updateInbox(server,j.actor,book,request);
                        if (action == Request.Action.CREATE) selected = j.id;
                        if (action == Request.Action.LEAVE) selected = null;
                    }
                } else {
                    if (union == null || !union.id.equals(selected)) return error(j,"permission");
                    result = alliance(server,j,alliances,union,town.getId(),inbox,now);
                }
                if (!result.equals("ok")) return error(j,result);
                if (j.op.equals("BLOCK")) selected = null;
            }

            var rooms = new ArrayList<Room>();
            var lines = new ArrayList<Line>();
            boolean older = false;
            var peers = new HashSet<>(book.contacts(j.actor));
            for (var pair : book.dialogs.keySet()) if (pair.includes(j.actor)) peers.add(pair.other(j.actor));
            if (direct && selected != null) peers.add(selected);
            for (var peer : peers) {
                var relation = book.relation(j.actor,peer);
                boolean blocked = relation == SocialBook.Relation.BLOCKED;
                var history = book.dialogs.getOrDefault(SocialBook.Pair.of(j.actor,peer),List.of());
                boolean current = direct && peer.equals(selected);
                if (relation == SocialBook.Relation.UNAVAILABLE || peer.equals(j.actor)) continue;
                if (!current && history.isEmpty() && !blocked && relation != SocialBook.Relation.FRIEND) continue;
                var last = history.isEmpty() || blocked ? null : history.getLast();
                var name = PlayerNames.name(server,peer);
                rooms.add(new Room("direct",peer,name,last == null ? "" : preview(last.text()),
                        last == null ? 0 : last.time(),blocked ? 0 : book.unread(j.actor,peer),blocked));
                if (!current || blocked) continue;
                int end = Math.max(0,history.size()-40*j.page);
                older = end > 40;
                for (var m : history.subList(Math.max(0,end-40),end))
                    lines.add(new Line(Long.toString(m.id()),m.sender(),m.sender().equals(peer) ? name : "",
                            m.text(),m.time(),m.reactions().summary(j.actor)));
            }

            var view = groups.view(j.actor,group ? selected : null,j.page,id -> PlayerNames.name(server,id));
            for (var raw : view.getList("Groups",10)) {
                var row = (CompoundTag)raw;
                rooms.add(new Room("group",row.getUUID("Id"),row.getString("Name"),preview(row.getString("Preview")),
                        row.getLong("Time"),row.getInt("Unread"),false));
            }
            if (group && selected != null && view.getBoolean("Member")) {
                older = view.getInt("ChatTotal") > (j.page + 1)*40;
                for (var raw : view.getList("Chat",10)) {
                    var m = (CompoundTag)raw;
                    lines.add(new Line(m.getUUID("Id").toString(),m.getUUID("Author"),m.getString("Name"),
                            m.getString("Text"),m.getLong("Time"),ChatReactions.readSummary(m)));
                }
            }
            if (union != null) {
                var log = union.chat;
                var last = log.isEmpty() ? null : log.getLast();
                int unread = 0;
                var cursor = inbox.allianceRead(j.actor,union.id);
                for (var m : log.reversed()) {
                    if (m.id().equals(cursor)) break;
                    if (!j.actor.equals(m.author())) unread++;
                }
                rooms.add(new Room("alliance",union.id,union.name,last == null ? "" : preview(last.text()),
                        last == null ? 0 : last.time(),unread,false));
                if (j.type.equals("alliance") && union.id.equals(selected)) {
                    int end = Math.max(0,log.size()-40*j.page);
                    older = end > 40;
                    for (var m : log.subList(Math.max(0,end-40),end))
                        lines.add(new Line(m.id().toString(),m.author(),PlayerNames.historical(server,m.author(),m.name()),
                                m.text(),m.time(),m.reactions().summary(j.actor)));
                }
            }
            rooms.sort(Comparator.comparingLong(Room::time).reversed().thenComparing(Room::name));
            UUID target = selected;
            if (target != null && rooms.stream().noneMatch(r -> r.type.equals(j.type) && r.id.equals(target)))
                return error(j,"permission");
            return new Reply(j.id,j.actor,"ok",rooms,lines,older,selected);
        } catch (IllegalArgumentException invalid) { return error(j,"invalid"); }
    }

    private static String preview(String text) {
        return text.length() <= 72 ? text : text.substring(0,text.offsetByCodePoints(0,Math.min(70,text.codePointCount(0,text.length()))))+"…";
    }

    private static String direct(MinecraftServer server, Job j, SocialSavedData data, CommunityInbox inbox, long now) {
        var book = data.book;
        long cursor = j.message == null ? 0 : Long.parseLong(j.message);
        var action = SocialBook.Action.valueOf(j.op);
        if (!Set.of(SocialBook.Action.REACT,SocialBook.Action.READ,SocialBook.Action.SEND,
                SocialBook.Action.BLOCK,SocialBook.Action.UNBLOCK).contains(action)) return "invalid";
        if (action == SocialBook.Action.READ && !SocialBook.canMessage(book.relation(j.actor,j.target))) return "permission";
        var result = action == SocialBook.Action.REACT ? book.react(j.actor,j.target,cursor,j.text)
                : book.apply(j.actor,j.target,action,book.revision(j.actor),j.text,cursor,now,j.id);
        if (!result.equals("ok")) return result;
        data.setDirty();
        if (action == SocialBook.Action.SEND) {
            inbox.add(j.target,j.id,"message",j.actor,null,null,PlayerNames.name(server,j.actor),now);
            var player = server.getPlayerList().getPlayer(j.target);
            if (player != null) SocialService.notify(player,j.actor,"new_message");
            CommunityData.get(server).enqueue(j.target,j.actor,"MESSAGE",j.text,player != null);
        } else if (action == SocialBook.Action.READ) {
            for (var m : book.dialogs.getOrDefault(SocialBook.Pair.of(j.actor,j.target),List.of()))
                if (m.sender().equals(j.target) && m.id() <= cursor) inbox.read(j.actor,m.nonce());
        } else if (action == SocialBook.Action.BLOCK) {
            inbox.resolvePeer(j.actor,j.target,"friend_request","friend_request_closed");
            inbox.resolvePeer(j.target,j.actor,"friend_request","friend_request_closed");
            var notices = CommunityData.get(server);
            notices.outbox.removeIf(n -> n.kind().equals("MESSAGE") &&
                    (n.owner().equals(j.actor) && n.peer().equals(j.target) ||
                     n.owner().equals(j.target) && n.peer().equals(j.actor)));
            notices.setDirty();
        }
        return "ok";
    }

    private static String alliance(MinecraftServer server, Job j, AllianceSavedData data, AllianceBook.Alliance union,
                                   UUID city, CommunityInbox inbox, long now) {
        UUID message = j.message == null ? null : UUID.fromString(j.message);
        if (j.op.equals("READ")) {
            var ids = union.chat.stream().map(AllianceBook.Message::id).toList();
            if (!ids.contains(message)) return "stale";
            inbox.readAllianceThrough(j.actor,union.id,message,ids);
            return "ok";
        }
        if (!j.op.equals("SEND") && !j.op.equals("REACT")) return "invalid";
        var directory = AllianceService.directory(CityManager.get(server.overworld()));
        var command = new AllianceBook.Command(j.id,j.op.equals("SEND") ? AllianceBook.Action.CHAT : AllianceBook.Action.REACT,
                union.id,message,union.revision,j.text,"",0,0);
        var result = data.book.apply(command,j.actor,directory.get(city),directory,PlayerNames.name(server,j.actor),now);
        if (result.equals("sent")) {
            for (UUID id : union.cities) {
                var ref = directory.get(id);
                if (ref != null) for (var member : ref.members()) if (!member.equals(j.actor))
                    inbox.add(member,j.id,"alliance_message",j.actor,null,union.id,union.name,now);
            }
            result = "ok";
        }
        if (result.equals("ok")) data.setDirty();
        return result;
    }
}

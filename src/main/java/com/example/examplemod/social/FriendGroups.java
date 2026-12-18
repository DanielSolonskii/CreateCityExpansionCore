package com.example.examplemod.social;

import com.example.examplemod.network.GroupNetwork.Request;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.*;
import java.util.function.Function;

/** Separate storage so private dialog pairs and friendship edges never include room IDs. */
public final class FriendGroups extends SavedData {
    private static final int MAX_GROUPS = 512, PER_PLAYER = 24, HISTORY = 200;
    private final Map<UUID,Room> rooms = new LinkedHashMap<>();
    private record Room(UUID id, String title, Set<UUID> members, List<CompoundTag> messages, Map<UUID,UUID> seen) {}

    public static FriendGroups get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new Factory<>(FriendGroups::new,FriendGroups::load,null), "ccec_friend_groups");
    }

    private static boolean valid(String text, int limit) {
        return !text.isBlank() && text.length() <= limit && text.codePoints().noneMatch(c -> c == 167 || Character.isISOControl(c));
    }

    public String apply(UUID actor, SocialBook book, Request request, long now) {
        if (request.action() == Request.Action.CREATE) {
            var members = new LinkedHashSet<>(request.members());
            if (!valid(request.text(),32) || members.size()<2 || members.size()>15 || members.contains(actor)) return "invalid";
            if (rooms.size()>=MAX_GROUPS) return "full";
            for (var member : members) if (book.relation(actor,member)!=SocialBook.Relation.FRIEND) return "permission";
            members.add(actor);
            for (var id : members) {
                if (rooms.values().stream().filter(room -> room.members.contains(id)).count()>=PER_PLAYER) return "full";
                for (var other : members) if (book.blocks.contains(new SocialBook.Edge(id,other))) return "permission";
            }
            if (rooms.containsKey(request.id())) return "invalid";
            rooms.put(request.id(), new Room(request.id(), request.text().strip(), members, new ArrayList<>(), new HashMap<>()));
            setDirty();
            return "ok";
        }
        var room = rooms.get(request.room());
        if (room == null || !room.members.contains(actor)) return "permission";
        var log = room.messages;
        switch (request.action()) {
            case LEAVE -> {
                room.members.remove(actor);
                room.seen.remove(actor);
                if (room.members.isEmpty()) rooms.remove(room.id);
            }
            case SEND -> {
                if (!valid(request.text(),256)) return "invalid";
                for (var item : log) if (item.getUUID("Id").equals(request.id())) return "duplicate";
                var item = new CompoundTag();
                item.putUUID("Id",request.id());
                item.putUUID("Author",actor);
                item.putLong("Time",now);
                item.putString("Text",request.text().strip());
                log.add(item);
                if (log.size()>HISTORY) log.removeFirst();
                room.seen.put(actor,request.id());
            }
            case REACT, READ -> {
                var item = log.stream().filter(m -> m.getUUID("Id").equals(request.message())).findFirst().orElse(null);
                if (item == null) return "stale";
                if (request.action()==Request.Action.READ) room.seen.put(actor,request.message());
                else {
                    var choices = ChatReactions.load(item,room.members::contains).with(actor,request.text());
                    if (choices==null) return "invalid";
                    item.remove("Reactions");
                    choices.save(item);
                }
            }
            default -> { return "invalid"; }
        }
        setDirty();
        return "ok";
    }

    /** Called only after a successful mutation. Read acknowledgements may refer to an older page. */
    public void updateInbox(MinecraftServer server, UUID actor, SocialBook book, Request request) {
        if (request.room() == null) return;
        var room = rooms.get(request.room());
        var inbox = com.example.examplemod.community.CommunityInbox.get(server);
        if (request.action() == Request.Action.LEAVE) {
            inbox.groupRead(actor, request.room(), true);
        } else if (room != null && !room.messages.isEmpty()) {
            if (request.action() == Request.Action.READ && room.messages.getLast().getUUID("Id").equals(request.message()))
                inbox.groupRead(actor, room.id, false);
            if (request.action() != Request.Action.SEND) return;
            inbox.groupRead(actor, room.id, false);
            for (UUID member : room.members) {
                if (!member.equals(actor) && SocialBook.canMessage(book.relation(member, actor)))
                    inbox.groupMessage(member, room.id, actor, room.title, System.currentTimeMillis());
            }
        }
    }

    public CompoundTag view(UUID actor, UUID selected, int page, Function<UUID,String> name) {
        var result = new CompoundTag();
        var groups = new ListTag();
        for (var room : rooms.values()) {
            if (!room.members.contains(actor)) continue;
            var row = new CompoundTag();
            row.putUUID("Id",room.id);
            row.putString("Name",room.title);
            var log = room.messages;
            if (!log.isEmpty()) {
                var last = log.getLast();
                row.putString("Preview", last.getString("Text"));
                row.putLong("Time",last.getLong("Time"));
                int unread = 0;
                for (var m : log.reversed()) {
                    if (m.getUUID("Id").equals(room.seen.get(actor))) break;
                    if (!actor.equals(m.getUUID("Author"))) unread++;
                }
                row.putInt("Unread",unread);
            }
            groups.add(row);
            if (!room.id.equals(selected)) continue;
            result.putBoolean("Member",true);
            result.putUUID("Room",room.id);
            result.putString("Name",room.title);
            result.putString("Members",String.join(", ",room.members.stream().map(name).toList()));
            result.putInt("ChatTotal",log.size());
            int current = Math.clamp(page,0,Math.max(0,(log.size()-1)/40));
            result.putInt("ChatPage",current);
            var chat = new ListTag();
            for (int i=Math.max(0,log.size()-40*(current+1)); i<log.size()-40*current; i++) {
                var item = log.get(i).copy();
                item.putString("Name",name.apply(item.getUUID("Author")));
                ChatReactions.load(item,room.members::contains).writeSummary(item,actor);
                item.remove("Reactions");
                chat.add(item);
            }
            result.put("Chat",chat);
        }
        result.put("Groups",groups);
        return result;
    }

    @Override public CompoundTag save(CompoundTag root, HolderLookup.Provider lookup) {
        var list = new ListTag();
        for (var room : rooms.values()) {
            var row = new CompoundTag();
            row.putUUID("Id",room.id);
            row.putString("Name",room.title);
            var people = new ListTag();
            for (var id : room.members) {
                var member = new CompoundTag();
                member.putUUID("Id",id);
                if (room.seen.containsKey(id)) member.putUUID("Read",room.seen.get(id));
                people.add(member);
            }
            row.put("Members",people);
            var chat = new ListTag();
            room.messages.forEach(m -> chat.add(m.copy()));
            row.put("Chat",chat);
            list.add(row);
        }
        root.put("Rooms",list);
        return root;
    }

    public static FriendGroups load(CompoundTag root, HolderLookup.Provider lookup) {
        var data = new FriendGroups();
        for (var raw : root.getList("Rooms",10)) {
            var row = (CompoundTag)raw;
            var room = new Room(row.getUUID("Id"),row.getString("Name"),new LinkedHashSet<>(),new ArrayList<>(),new HashMap<>());
            for (var tag : row.getList("Members",10)) {
                var member = (CompoundTag)tag;
                var id = member.getUUID("Id");
                room.members.add(id);
                if (member.hasUUID("Read")) room.seen.put(id,member.getUUID("Read"));
            }
            for (var tag : row.getList("Chat",10)) room.messages.add((CompoundTag)tag.copy());
            data.rooms.put(room.id,room);
        }
        return data;
    }
}

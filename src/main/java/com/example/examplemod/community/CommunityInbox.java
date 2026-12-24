package com.example.examplemod.community;
import com.example.examplemod.social.SocialBook;
import com.example.examplemod.social.SocialSavedData;
import com.example.examplemod.social.SocialWall;
import java.util.*;
import java.util.function.Predicate;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
/** Game-only owner-scoped event history. Stores references, never message text or financial data. */
public final class CommunityInbox extends SavedData {
    public static final int HISTORY=80,OWNERS=4096;
    private MinecraftServer server;
    public record Event(UUID id, String kind, UUID peer, UUID city, UUID alliance, String name,
                        long time, boolean read, UUID project, UUID group, UUID post) {
        public Event(UUID id,String kind,UUID peer,UUID city,UUID alliance,String name,long time,boolean read,UUID project,UUID group) {
            this(id,kind,peer,city,alliance,name,time,read,project,group,null);
        }
        public Event(UUID id,String kind,UUID peer,UUID city,UUID alliance,String name,long time,boolean read,UUID project) {
            this(id,kind,peer,city,alliance,name,time,read,project,null);
        }
        public Event(UUID id,String kind,UUID peer,UUID city,UUID alliance,String name,long time,boolean read) {
            this(id,kind,peer,city,alliance,name,time,read,null,null);
        }
    }
    final LinkedHashMap<UUID,List<Event>> events=new LinkedHashMap<>();
    private final Map<UUID,Map<UUID,UUID>> allianceReads=new LinkedHashMap<>();
    private Map<UUID,UUID> readMap(UUID owner){var map=allianceReads.computeIfAbsent(owner,k->new LinkedHashMap<>());while(allianceReads.size()>OWNERS)allianceReads.remove(allianceReads.keySet().iterator().next());return map;}
    public UUID allianceRead(UUID owner,UUID alliance){return allianceReads.getOrDefault(owner,Map.of()).get(alliance);}
    public void readAllianceThrough(UUID owner,UUID alliance,UUID cursor,List<UUID> ordered){int end=ordered.indexOf(cursor);if(end<0)return;UUID previous=allianceRead(owner,alliance);if(previous!=null&&ordered.indexOf(previous)>end)return;var map=readMap(owner);map.put(alliance,cursor);while(map.size()>64)map.remove(map.keySet().iterator().next());for(var e:history(owner))if(e.kind.equals("alliance_message")&&Objects.equals(e.alliance,alliance)){int at=ordered.indexOf(e.id);if(at>=0&&at<=end)read(owner,e.id);}setDirty();}
    public void resolve(UUID owner,UUID id,String kind){var list=events.get(owner);if(list==null)return;for(int i=0;i<list.size();i++){var e=list.get(i);if(e.id.equals(id)){list.set(i,new Event(e.id,kind,e.peer,e.city,e.alliance,e.name,e.time,true,e.project,e.group,e.post));setDirty();return;}}}
    public void resolvePeer(UUID owner,UUID peer,String from,String to){for(var e:history(owner))if(e.kind.equals(from)&&Objects.equals(e.peer,peer))resolve(owner,e.id,to);}
    public static CommunityInbox get(MinecraftServer s){
        var inbox = s.overworld().getDataStorage().computeIfAbsent(new Factory<>(CommunityInbox::new,CommunityInbox::load,null),"ccec_community_inbox");
        inbox.server = s;
        return inbox;
    }
    public List<Event> history(UUID owner) {
        var rows = events.getOrDefault(owner, List.of());
        if (server == null || rows.stream().noneMatch(event -> event.post != null)) return List.copyOf(rows);
        var wall = SocialWall.get(server);
        return visibleHistory(owner, SocialSavedData.get(server).book,
                event -> wall.hasComment(owner, event.post, event.id, event.peer));
    }

    // Apply current privacy and deletion checks before projecting counts, pages or names.
    List<Event> visibleHistory(UUID owner, SocialBook social, Predicate<Event> current) {
        return events.getOrDefault(owner, List.of()).stream()
                .filter(event -> event.post == null || SocialBook.canMessage(social.relation(owner, event.peer))
                        && current.test(event))
                .toList();
    }
    public int unread(UUID owner){return (int)history(owner).stream().filter(e->!e.read).count();}
    public void add(UUID owner,UUID nonce,String kind,UUID peer,UUID city,UUID alliance,String name,long now){
        append(owner,nonce,kind,peer,city,alliance,name,now,null,null);
    }

    public void groupMessage(UUID owner, UUID group, UUID author, String name, long now) {
        append(owner,UUID.randomUUID(),"group_message",author,null,null,name,now,group,null);
    }

    /** The comment ID is the acknowledgement token. An old read cannot dismiss a newer reply. */
    public void wallComment(UUID owner, UUID post, UUID comment, UUID author, String name, long now) {
        if (owner.equals(author) || author == null || post == null) return;
        append(owner, comment, "wall_comment", author, null, null, name, now, null, post);
    }

    public void groupRead(UUID owner, UUID group, boolean left) {
        var list = events.get(owner);
        if (list == null || group == null) return;
        if (left) {
            if (list.removeIf(e -> group.equals(e.group))) setDirty();
        } else {
            for (var e : history(owner)) if (group.equals(e.group)) read(owner,e.id);
        }
    }

    private void append(UUID owner, UUID nonce, String kind, UUID peer, UUID city, UUID alliance,
                        String name, long now, UUID group, UUID post) {
        Objects.requireNonNull(owner);Objects.requireNonNull(nonce);if(kind.length()>32)throw new IllegalArgumentException("Inbox metadata");if(name.length()>128)name=name.substring(0,127)+"…";
        var list=events.computeIfAbsent(owner,id->new ArrayList<>());if(list.stream().anyMatch(e->e.id.equals(nonce)))return;
        if (post != null) {
            list.removeIf(e -> !e.read && post.equals(e.post));
        } else if (kind.equals("message") || kind.equals("alliance_message") || group != null) {
            list.removeIf(e -> !e.read && e.kind.equals(kind) && (group != null ? group.equals(e.group)
                    : alliance != null ? alliance.equals(e.alliance) : Objects.equals(e.peer,peer)));
        }
        list.addFirst(new Event(nonce,kind,peer,city,alliance,name,now,false,null,group,post));
        while (list.size()>HISTORY) list.removeLast();
        while (events.size()>OWNERS) events.remove(events.keySet().iterator().next());
        setDirty();

        // Other kinds already have specialised delivery (bank, invitations, social and project packets).
        UUID source = switch (kind) {
            case "alliance_message", "alliance_invite", "council_proposal", "council_closed" -> alliance;
            case "group_message" -> group;
            case "city_removed", "city_owner" -> city;
            case "board_invite" -> nonce;
            default -> null;
        };
        if (source == null || server == null || owner.equals(peer)) return;
        var player = server.getPlayerList().getPlayer(owner);
        if (player == null || peer != null && CommunityData.get(server).muted(owner,peer)) return;
        String label = name.length() <= 64 ? name : name.substring(0,63) + "…";
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                new com.example.examplemod.network.CommunityNoticePayload(source,label,kind));
    }
    public void addProject(UUID owner,UUID event,UUID project,UUID actor,String title) {
        addProject(owner, event, project, actor, title, "project_update", System.currentTimeMillis());
    }

    boolean addProject(UUID owner, UUID id, UUID project, UUID actor, String title, String kind, long time) {
        var list = events.computeIfAbsent(owner, ignored -> new ArrayList<>());
        if (list.stream().anyMatch(event -> event.id.equals(id))) return false;
        if (title.length() > 128) title = title.substring(0, 127) + "…";
        list.addFirst(new Event(id, kind, actor, null, null, title, time, false, project));
        while (list.size() > HISTORY) list.removeLast();
        while (events.size() > OWNERS) events.remove(events.keySet().iterator().next());
        setDirty();
        return true;
    }

    /** Authorize before counting or paging so even the totals cannot disclose a private project. */
    void projectPage(UUID owner, CompoundTag out, boolean include, int page,
                     java.util.function.Function<UUID, com.example.examplemod.projects.Project> visible,
                     com.example.examplemod.projects.ProjectJournal journal) {
        int total = 0, unread = 0;
        var rows = new ListTag();
        int start = Math.clamp(page, 0, 1) * 40;
        for (var event : history(owner)) {
            var project = event.project == null ? null : visible.apply(event.project);
            if (event.project != null && project == null) continue;
            if (!event.read) unread++;
            if (include && total >= start && rows.size() < 40) {
                var row = encode(event);
                if (project != null) {
                    row.putString("Name", project.title());
                    boolean resolved = project.status().terminal();
                    if (event.kind.equals("project_return")) {
                        UUID current = journal.activeReturn(project.id());
                        resolved = project.status() != com.example.examplemod.projects.Project.Status.REWORK
                                || current != null && !event.id.equals(current);
                    }
                    row.putBoolean("Resolved", resolved);
                }
                rows.add(row);
            }
            total++;
        }
        out.putInt("InboxUnread", unread);
        if (include) {
            out.putInt("InboxTotal", total);
            out.put("Inbox", rows);
        }
    }
    public void read(UUID owner,UUID id){var list=events.get(owner);if(list==null||id==null)return;for(int i=0;i<list.size();i++){var e=list.get(i);if(e.id.equals(id)&&!e.read){list.set(i,new Event(e.id,e.kind,e.peer,e.city,e.alliance,e.name,e.time,true,e.project,e.group,e.post));setDirty();return;}}}
    public void readPeer(UUID owner,UUID peer,String kind){for(var e:history(owner))if(e.kind.equals(kind)&&Objects.equals(e.peer,peer))read(owner,e.id);}
    public void readAlliance(UUID owner,UUID alliance){for(var e:history(owner))if(e.kind.equals("alliance_message")&&Objects.equals(e.alliance,alliance))read(owner,e.id);}
    public ListTag page(UUID owner,int page){var list=history(owner);int from=Math.min(list.size(),Math.max(0,page)*40);var result=new ListTag();for(var e:list.subList(from,Math.min(list.size(),from+40))){var t=encode(e);result.add(t);}return result;}
    private static CompoundTag encode(Event e) {
        var t = new CompoundTag();
        t.putUUID("Id", e.id);
        t.putString("Kind", e.kind);
        if (e.peer != null) t.putUUID("Peer", e.peer);
        if (e.city != null) t.putUUID("City", e.city);
        if (e.alliance != null) t.putUUID("Alliance", e.alliance);
        t.putString("Name", e.name);
        t.putLong("Time", e.time);
        t.putBoolean("Read", e.read);
        if (e.project != null) t.putUUID("Project", e.project);
        if (e.group != null) t.putUUID("Group", e.group);
        if (e.post != null) t.putUUID("Post", e.post);
        return t;
    }

    public static CommunityInbox load(CompoundTag root, HolderLookup.Provider lookup) {
        if (root.getInt("Version") > 1) throw new IllegalStateException("Unsupported community inbox version");
        var d = new CommunityInbox();
        for (Tag raw : root.getList("Owners", Tag.TAG_COMPOUND)) {
            var t = (CompoundTag) raw;
            if (!t.hasUUID("Owner") || d.events.size() >= OWNERS) continue;
            var list = new ArrayList<Event>();
            for (Tag value : t.getList("Events", Tag.TAG_COMPOUND)) {
                var e = (CompoundTag) value;
                String kind = e.getString("Kind");
                if (list.size() >= HISTORY || !e.hasUUID("Id") || kind.length() > 32 || e.getString("Name").length() > 128)
                    continue;
                UUID post = null;
                if (kind.equals("wall_comment")) {
                    if (!e.hasUUID("Post") || !e.hasUUID("Peer")) continue;
                    post = e.getUUID("Post");
                }
                list.add(new Event(e.getUUID("Id"), kind,
                        e.hasUUID("Peer") ? e.getUUID("Peer") : null,
                        e.hasUUID("City") ? e.getUUID("City") : null,
                        e.hasUUID("Alliance") ? e.getUUID("Alliance") : null,
                        e.getString("Name"), e.getLong("Time"), e.getBoolean("Read"),
                        e.hasUUID("Project") ? e.getUUID("Project") : null,
                        e.hasUUID("Group") ? e.getUUID("Group") : null, post));
            }
            d.events.put(t.getUUID("Owner"), list);
        }
        for (Tag raw : root.getList("AllianceReads", Tag.TAG_COMPOUND)) {
            var t = (CompoundTag) raw;
            if (t.hasUUID("Owner") && t.hasUUID("Alliance") && t.hasUUID("Cursor")) {
                var map = d.readMap(t.getUUID("Owner"));
                if (map.size() < 64) map.put(t.getUUID("Alliance"), t.getUUID("Cursor"));
            }
        }
        return d;
    }
    @Override public CompoundTag save(CompoundTag root,HolderLookup.Provider lookup){root.putInt("Version",1);var owners=new ListTag();events.forEach((owner,list)->{var t=new CompoundTag();t.putUUID("Owner",owner);var rows=new ListTag();list.forEach(e->rows.add(encode(e)));t.put("Events",rows);owners.add(t);});root.put("Owners",owners);var reads=new ListTag();allianceReads.forEach((owner,map)->map.forEach((alliance,cursor)->{var t=new CompoundTag();t.putUUID("Owner",owner);t.putUUID("Alliance",alliance);t.putUUID("Cursor",cursor);reads.add(t);}));root.put("AllianceReads",reads);return root;}
}

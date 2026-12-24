package com.example.examplemod.projectboard;

import java.util.ArrayList;
import java.util.TreeMap;
import java.util.UUID;
import java.util.Map;
import com.example.examplemod.profile.PlayerProfile.ProjectEntry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Per-dimension directory. Chunk unloads leave public markers available to distant players. */
public final class BoardMapIndex extends SavedData {
    public record Pin(BlockPos pos, String title, boolean accepting, BoardScope scope,
                      String city, String stage, int finished, boolean completed, int openings, BoardFacility facility,
                      UUID author,int progress,BoardPlan plan) {
        Pin withPlan(BoardPlan value){
            return new Pin(pos,title,accepting,scope,city,stage,finished,completed,openings,facility,author,progress,value);
        }
        Pin forViewer(UUID viewer){
            if(scope!=BoardScope.PRIVATE || viewer.equals(author))return this;
            return new Pin(pos,title,accepting,scope,city,stage,finished,completed,openings,facility,null,progress,plan);
        }
    }
    private record Participation(UUID id,Map<UUID,Integer> roles){}
    private final Map<Long,Participation> participants=new java.util.HashMap<>();
    private Map<UUID, Long> projectPositions;

    /** Public markers only. A link identifies the original project even if the site is reused. */
    public record PublicProject(UUID id, String title, String dimension, long pos) {}

    public static PublicProject publicProject(net.minecraft.server.MinecraftServer server, UUID id) {
        for (var level : server.getAllLevels()) {
            var project = get(level).publicProject(level.dimension().location().toString(), id);
            if (project != null) return project;
        }
        return null;
    }

    PublicProject publicProject(String dimension, UUID id) {
        if (projectPositions == null) {
            projectPositions = new java.util.HashMap<>();
            participants.forEach((pos, record) -> projectPositions.put(record.id(), pos));
        }
        Long pos = projectPositions.get(id);
        var link = pos == null ? null : projectAt(dimension, pos);
        return link != null && link.id().equals(id) ? link : null;
    }

    private PublicProject projectAt(String dimension, long pos) {
        var record = participants.get(pos);
        var pin = pins.get(pos);
        if (record == null || pin == null || pin.scope() == BoardScope.PRIVATE || pin.title().isBlank()
                || pin.plan() == null || !record.id().equals(pin.plan().project())) return null;
        return new PublicProject(record.id(), pin.title(), dimension, pos);
    }

    // Read the same public sites as the atlas, including sites in unloaded chunks.
    public static ArrayList<ProjectEntry> forProfile(net.minecraft.server.MinecraftServer server,UUID player){
        var projects=new java.util.LinkedHashMap<UUID,ProjectEntry>();
        for(var level:server.getAllLevels()){
            var index=get(level);
            index.participants.forEach((key,record)->{
                var pin=index.pins.get(key);
                if(pin==null || pin.scope()==BoardScope.PRIVATE || pin.title().isBlank())return;
                int roles=record.roles().getOrDefault(player,0);
                if(player.equals(pin.author()))roles|=ProjectEntry.AUTHOR;
                if(roles!=0)projects.put(record.id(),new ProjectEntry(record.id(),pin.title(),pin.scope()==BoardScope.SERVER,
                        roles,level.dimension().location().toString(),key,!pin.completed(),pin.facility().large()?pin.progress():-1));
            });
        }
        var result=new ArrayList<>(projects.values());
        result.sort(java.util.Comparator.comparing(ProjectEntry::active).reversed().thenComparing(ProjectEntry::title).thenComparing(ProjectEntry::id));
        return result;
    }
    private final TreeMap<Long,Pin> pins=new TreeMap<>();
    private final java.util.Map<Long,CompoundTag> listings=new java.util.HashMap<>();
    private java.util.List<CompoundTag> recent, payable;
    private long revision;

    static BoardMapIndex get(ServerLevel level){
        return level.getDataStorage().computeIfAbsent(new Factory<>(BoardMapIndex::new,BoardMapIndex::load,null),"ccec_project_board_map");
    }
    Pin marketPin(long pos){return pins.get(pos);}

    void update(BoardEntity board){
        if(board.draft()){remove(board.getBlockPos());return;}
        var oldPin=pins.get(board.getBlockPos().asLong());
        var plan=oldPin==null?null:oldPin.plan();
        if(plan==null || !plan.project().equals(board.accountId) || !java.util.Objects.equals(plan.city(),board.cityId))
            plan=BoardPlan.blank(board);
        var pin=new Pin(board.getBlockPos(),board.title,board.orders.accepting(),board.scope,
                board.cityName,board.orders.stageName(),board.orders.finishedCount(),board.completed,board.orders.openings(),board.orders.facility,
                board.owner,board.orders.progress(),plan);
        if(!pin.equals(pins.put(pin.pos().asLong(),pin)))changed();
        long key=pin.pos().asLong();
        if(board.scope!=BoardScope.PRIVATE && !board.ledgerConflict){
            var old=participants.get(key);
            if(old==null || !old.id().equals(board.accountId) || !old.roles().equals(board.orders.credits)){
                if (old == null || !old.id().equals(board.accountId)) projectPositions = null;
                participants.put(key,new Participation(board.accountId,Map.copyOf(board.orders.credits)));
                setDirty();
            }
        }else if(participants.remove(key)!=null){
            projectPositions = null;
            setDirty();
        }
        var requests=board.orders.publicRequests();
        var previous=listings.get(key);
        if(requests.isEmpty() && (pin.scope()==BoardScope.PRIVATE || pin.completed() || !pin.facility().large() && pin.openings()==0)){
            if(listings.remove(key)!=null)listingChanged();
            return;
        }
        var listing=new CompoundTag();
        listing.putLong("Pos",key);
        listing.putString("Dimension",board.getLevel().dimension().location().toString());
        listing.putString("Title",pin.title());
        listing.putString("Scope",pin.scope().name());
        listing.putString("CityName",pin.city());
        listing.putLong("Published",previous==null?System.currentTimeMillis():previous.getLong("Published"));
        listing.putBoolean("Accepting",pin.accepting());
        listing.putInt("Openings",pin.openings());
        if(pin.facility().large()){
            listing.putString("Facility",pin.facility().name());
            listing.putInt("Progress",pin.progress());
        }
        listing.put("Requests",requests);
        if(!listing.equals(previous)){listings.put(key,listing);listingChanged();}
    }
    private void listingChanged(){recent=null;payable=null;setDirty();}
    void remove(BlockPos pos){
        if (participants.remove(pos.asLong()) != null) projectPositions = null;
        if(pins.remove(pos.asLong())!=null)changed();
        if(listings.remove(pos.asLong())!=null)listingChanged();
    }
    private static final java.util.Comparator<CompoundTag> NEWEST=java.util.Comparator
            .comparingLong((CompoundTag t)->t.getLong("Published")).reversed()
            .thenComparing(t->t.getString("Dimension")).thenComparingLong(t->t.getLong("Pos"));
    private java.util.List<CompoundTag> newest(boolean funded){
        if(recent==null){
            recent=listings.values().stream().sorted(NEWEST).limit(3).toList();
            payable=listings.values().stream().filter(t->t.getBoolean("Accepting")).sorted(NEWEST).limit(3).toList();
        }
        return funded?payable:recent;
    }
    public static ListTag communityFeed(net.minecraft.server.MinecraftServer server,boolean funded){
        var candidates=new ArrayList<CompoundTag>();
        for (var level : server.getAllLevels()) {
            var index = get(level);
            String dimension = level.dimension().location().toString();
            for (var listing : index.newest(funded)) {
                var row = listing.copy();
                var project = index.projectAt(dimension, row.getLong("Pos"));
                if (project != null && dimension.equals(row.getString("Dimension"))) row.putUUID("ProjectId", project.id());
                else row.remove("ProjectId");
                candidates.add(row);
            }
        }
        var result=new ListTag();
        candidates.stream().sorted(NEWEST).limit(3).forEach(result::add);
        return result;
    }
    String edit(net.minecraft.server.level.ServerPlayer actor,BlockPos pos,BoardPlan draft){
        var pin=pins.get(pos.asLong());
        if(pin==null || pin.plan()==null || !pin.plan().project().equals(draft.project())
                || !java.util.Objects.equals(pin.plan().city(),draft.city()))return "stale";
        var cities=com.example.examplemod.city.CityManager.get(actor.serverLevel().getServer().overworld());
        if(!BoardPlan.editable(pin,actor,cities))return "permission";
        if(pin.plan().version()!=draft.version() || draft.version()==Long.MAX_VALUE)return "stale";
        String status=draft.validate(pin,actor,cities);
        if(!"ok".equals(status))return status;
        pins.put(pos.asLong(),pin.withPlan(draft.next()));
        changed();
        return "ok";
    }
    private void changed(){revision++;setDirty();}
    BoardMapNetwork.Page page(BoardMapNetwork.Query request){
        boolean first=request.after()==null || request.revision()!=revision;
        if(first && request.revision()==revision)return new BoardMapNetwork.Page(request.nonce(),revision,false,false,java.util.List.of());
        var values=first?pins:pins.tailMap(request.after(),false);
        var iterator=values.values().iterator();
        var rows=new ArrayList<Pin>();
        while(rows.size()<BoardMapNetwork.PAGE_SIZE && iterator.hasNext())rows.add(iterator.next());
        return new BoardMapNetwork.Page(request.nonce(),revision,first,iterator.hasNext(),rows);
    }
    @Override public CompoundTag save(CompoundTag root,HolderLookup.Provider lookup){
        var rows=new ListTag();
        for(var pin:pins.values()){
            var row=new CompoundTag();row.putLong("Pos",pin.pos().asLong());row.putString("Title",pin.title());row.putBoolean("Accepting",pin.accepting());
            row.putString("Scope",pin.scope().name());row.putString("CityName",pin.city());
            row.putString("Stage",pin.stage());row.putInt("Finished",pin.finished());
            row.putString("Facility",pin.facility().name());
            row.putInt("Progress",pin.progress());
            if(pin.author()!=null)row.putUUID("Author",pin.author());
            if(pin.plan()!=null)row.put("Plan",pin.plan().save());
            var record=participants.get(pin.pos().asLong());
            if(record!=null){
                row.putUUID("ProjectId",record.id());
                var roles=new CompoundTag();
                record.roles().forEach((id,flags)->roles.putInt(id.toString(),flags));
                row.put("Credits",roles);
            }
            row.putBoolean("Completed",pin.completed());row.putInt("Openings",pin.openings());rows.add(row);
        }
        root.put("Boards",rows);
        var feed=new ListTag();listings.values().forEach(t->feed.add(t.copy()));root.put("Projects",feed);
        return root;
    }
    static BoardMapIndex load(CompoundTag root,HolderLookup.Provider lookup){
        var index=new BoardMapIndex();
        for(var raw:root.getList("Boards",Tag.TAG_COMPOUND)){
            var row=(CompoundTag)raw;long key=row.getLong("Pos");
            index.pins.put(key,new Pin(BlockPos.of(key),row.getString("Title"),row.getBoolean("Accepting"),
                    BoardScope.read(row.getString("Scope")),row.getString("CityName"),row.getString("Stage"),
                    row.getInt("Finished"),row.getBoolean("Completed"),row.getInt("Openings"),
                    BoardFacility.read(row.getString("Facility")),row.hasUUID("Author")?row.getUUID("Author"):null,row.getInt("Progress"),
                    BoardPlan.load(row.getCompound("Plan"))));
            if(row.hasUUID("ProjectId")){
                var credits=new java.util.HashMap<UUID,Integer>();
                var roles=row.getCompound("Credits");
                for(String id:roles.getAllKeys())credits.put(UUID.fromString(id),roles.getInt(id));
                index.participants.put(key,new Participation(row.getUUID("ProjectId"),credits));
            }
        }
        for(var raw:root.getList("Projects",Tag.TAG_COMPOUND)){
            var listing=(CompoundTag)raw;index.listings.put(listing.getLong("Pos"),listing);
        }
        return index;
    }
}

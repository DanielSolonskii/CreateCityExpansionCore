package com.example.examplemod.projectboard;

import java.util.ArrayList;
import java.util.TreeMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Per-dimension directory. Chunk unloads leave public markers available to distant players. */
public final class BoardMapIndex extends SavedData {
    public record Pin(BlockPos pos,String title,boolean accepting) {}
    private final TreeMap<Long,Pin> pins=new TreeMap<>();
    private final java.util.Map<Long,CompoundTag> listings=new java.util.HashMap<>();
    private java.util.List<CompoundTag> recent, payable;
    private long revision;

    static BoardMapIndex get(ServerLevel level){
        return level.getDataStorage().computeIfAbsent(new Factory<>(BoardMapIndex::new,BoardMapIndex::load,null),"ccec_project_board_map");
    }
    void update(BoardEntity board){
        var pin=new Pin(board.getBlockPos(),board.title,board.orders.accepting());
        if(!pin.equals(pins.put(pin.pos().asLong(),pin)))changed();
        long key=pin.pos().asLong();
        var requests=board.orders.publicRequests();
        var previous=listings.get(key);
        if(requests.isEmpty()){
            if(listings.remove(key)!=null)listingChanged();
            return;
        }
        var listing=new CompoundTag();
        listing.putLong("Pos",key);
        listing.putString("Dimension",board.getLevel().dimension().location().toString());
        listing.putString("Title",pin.title());
        listing.putLong("Published",previous==null?System.currentTimeMillis():previous.getLong("Published"));
        listing.putBoolean("Accepting",pin.accepting());
        listing.put("Requests",requests);
        if(!listing.equals(previous)){listings.put(key,listing);listingChanged();}
    }
    private void listingChanged(){recent=null;payable=null;setDirty();}
    void remove(BlockPos pos){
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
        server.getAllLevels().forEach(level->candidates.addAll(get(level).newest(funded)));
        var result=new ListTag();
        candidates.stream().sorted(NEWEST).limit(3).forEach(t->result.add(t.copy()));
        return result;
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
            var row=new CompoundTag();row.putLong("Pos",pin.pos().asLong());row.putString("Title",pin.title());row.putBoolean("Accepting",pin.accepting());rows.add(row);
        }
        root.put("Boards",rows);
        var feed=new ListTag();listings.values().forEach(t->feed.add(t.copy()));root.put("Projects",feed);
        return root;
    }
    private static BoardMapIndex load(CompoundTag root,HolderLookup.Provider lookup){
        var index=new BoardMapIndex();
        for(var raw:root.getList("Boards",Tag.TAG_COMPOUND)){
            var row=(CompoundTag)raw;long key=row.getLong("Pos");
            index.pins.put(key,new Pin(BlockPos.of(key),row.getString("Title"),row.getBoolean("Accepting")));
        }
        for(var raw:root.getList("Projects",Tag.TAG_COMPOUND)){
            var listing=(CompoundTag)raw;index.listings.put(listing.getLong("Pos"),listing);
        }
        return index;
    }
}

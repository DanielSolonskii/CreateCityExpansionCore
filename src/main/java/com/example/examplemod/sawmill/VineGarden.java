package com.example.examplemod.sawmill;

import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.BlockEvent;
import java.util.*;

@EventBusSubscriber(modid=Sawmill.ID)
public final class VineGarden extends SavedData {
    private final Map<BlockPos,Map<Integer,VineLink>> outgoing=new HashMap<>();
    private final Map<BlockPos,Set<BlockPos>> incoming=new HashMap<>();
    static VineGarden get(ServerLevel level){
        return level.getDataStorage().computeIfAbsent(new Factory<>(VineGarden::new,VineGarden::load,null),"ccec_biotech_vines");
    }
    Collection<VineLink> links(BlockPos source){return outgoing.getOrDefault(source,Map.of()).values();}
    Set<BlockPos> sources(BlockPos target){return Set.copyOf(incoming.getOrDefault(target,Set.of()));}
    private void index(BlockPos source,VineLink link){
        outgoing.computeIfAbsent(source,k->new HashMap<>()).put(link.socket(),link);
        if (!link.airborne()) incoming.computeIfAbsent(source.offset(link.offset()),k->new HashSet<>()).add(source);
    }
    boolean attach(ServerLevel level,BlockPos source,VineLink link){
        if(outgoing.getOrDefault(source,Map.of()).containsKey(link.socket()))return false;
        index(source,link);sync(level,source);return true;
    }
    void cyclePattern(ServerLevel level,BlockPos source,VineLink vine) {
        outgoing.get(source).put(vine.socket(),vine.withPattern(vine.pattern()+1));
        sync(level,source);
    }
    void remove(ServerLevel level,BlockPos source,int socket){
        var ports=outgoing.get(source);
        if(ports==null)return;
        var link=ports.remove(socket);
        if(link==null)return;
        if(ports.isEmpty())outgoing.remove(source);
        var target=source.offset(link.offset());
        if(!link.airborne() && ports.values().stream().noneMatch(v->v.offset().equals(link.offset()))){
            var sources=incoming.get(target);sources.remove(source);if(sources.isEmpty())incoming.remove(target);
        }
        sync(level,source);
    }
    void clearSource(ServerLevel level,BlockPos source){
        for(var link:List.copyOf(links(source)))remove(level,source,link.socket());
    }
    void clearTarget(ServerLevel level,BlockPos target){
        for(var source:sources(target))for(var link:List.copyOf(links(source)))
            if(source.offset(link.offset()).equals(target))remove(level,source,link.socket());
    }
    private void sync(ServerLevel level,BlockPos source){
        setDirty();
        if(level.hasChunkAt(source)){
            var state=level.getBlockState(source);
            if(state.getBlock() instanceof BiotechBlock)level.sendBlockUpdated(source,state,state,2);
        }
    }
    @SubscribeEvent public static void changed(BlockEvent.NeighborNotifyEvent event){
        if(!(event.getLevel() instanceof ServerLevel level))return;
        var garden=get(level);var pos=event.getPos();
        if(!garden.incoming.containsKey(pos))return;
        String id=BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).toString();
        for(var source:garden.sources(pos))for(var link:List.copyOf(garden.links(source))){
            if(source.offset(link.offset()).equals(pos) && (!link.block().equals(id)||!VineLink.surface(level,pos,link.face(),link.contact())))
                garden.remove(level,source,link.socket());
        }
    }
    public CompoundTag save(CompoundTag tag,HolderLookup.Provider registry){
        var list=new ListTag();
        outgoing.forEach((source,ports)->ports.values().forEach(link->{var t=link.save();t.putLong("Source",source.asLong());list.add(t);}));
        tag.put("Links",list);return tag;
    }
    static VineGarden load(CompoundTag tag,HolderLookup.Provider registry){
        var garden=new VineGarden();
        for(var entry:tag.getList("Links",Tag.TAG_COMPOUND)){
            var t=(CompoundTag)entry;garden.index(BlockPos.of(t.getLong("Source")),VineLink.read(t));
        }
        return garden;
    }
}

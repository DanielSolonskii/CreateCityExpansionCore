package com.example.examplemod.quarry;

import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.*;

final class QuarrySamples extends SavedData {
    private final Map<UUID,Set<String>> known=new HashMap<>();
    static QuarrySamples get(ServerLevel level){
        return level.getServer().overworld().getDataStorage().computeIfAbsent(new Factory<>(QuarrySamples::new,QuarrySamples::load,null),"ccec_quarry_samples");
    }
    boolean knows(UUID city,String id){return known.getOrDefault(city,Set.of()).contains(id);}
    void unlock(UUID city,String id){if(known.computeIfAbsent(city,k->new HashSet<>()).add(id))setDirty();}
    public CompoundTag save(CompoundTag tag,HolderLookup.Provider lookup){
        known.forEach((city,rocks)->{var list=new ListTag();rocks.stream().sorted().forEach(r->list.add(StringTag.valueOf(r)));tag.put(city.toString(),list);});return tag;
    }
    private static QuarrySamples load(CompoundTag tag,HolderLookup.Provider lookup){
        var result=new QuarrySamples();
        for(String key:tag.getAllKeys()){
            var rocks=new HashSet<String>();for(var rock:tag.getList(key,Tag.TAG_STRING))rocks.add(rock.getAsString());
            result.known.put(UUID.fromString(key),rocks);
        }
        return result;
    }
}

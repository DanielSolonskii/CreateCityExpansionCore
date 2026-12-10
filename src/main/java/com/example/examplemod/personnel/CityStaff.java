package com.example.examplemod.personnel;

import com.example.examplemod.city.City;
import com.example.examplemod.city.CityManager;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.*;

final class CityStaff extends SavedData {
    private final Map<UUID,Map<String,Set<UUID>>> roster=new HashMap<>();

    static CityStaff get(ServerLevel level){
        return level.getServer().overworld().getDataStorage().computeIfAbsent(
                new Factory<>(CityStaff::new,CityStaff::load,null),"ccec_city_personnel");
    }
    static City city(ServerLevel level,Player player){
        var cities=CityManager.get(level.getServer().overworld());
        var primary=cities.getMemberCity(player.getUUID());
        return primary!=null?primary:cities.getMemberCities(player.getUUID()).stream().findFirst().orElse(null);
    }
    static boolean mayEdit(ServerLevel level,Player player,StaffNpc npc){
        var settings=npc.settings();
        if(!settings.hasUUID("city"))return player.isCreative();
        var city=CityManager.get(level.getServer().overworld()).getCity(settings.getUUID("city"));
        return city!=null?city.hasMember(player.getUUID()):player.isCreative();
    }
    static int limit(String job){return job.equals("Горожанин")?10:1;}
    CompoundTag quotas(UUID city){
        var quotas=new CompoundTag();
        var jobs=roster.getOrDefault(city,Map.of());
        for(String job:StaffCatalog.JOBS){
            var quota=new CompoundTag();
            quota.putInt("used",jobs.getOrDefault(job,Set.of()).size());
            quota.putInt("limit",limit(job));
            quotas.put(job,quota);
        }
        return quotas;
    }
    boolean reserve(UUID city,String job,UUID npc){
        var members=roster.computeIfAbsent(city,k->new HashMap<>()).computeIfAbsent(job,k->new HashSet<>());
        if(members.size()>=limit(job) || !members.add(npc))return false;
        setDirty();
        return true;
    }
    void release(UUID city,String job,UUID npc){
        var jobs=roster.get(city);
        if(jobs==null)return;
        var members=jobs.get(job);
        if(members==null || !members.remove(npc))return;
        if(members.isEmpty())jobs.remove(job);
        if(jobs.isEmpty())roster.remove(city);
        setDirty();
    }
    static CityStaff load(CompoundTag data,HolderLookup.Provider registries){
        var staff=new CityStaff();
        for(var item:data.getList("roster",Tag.TAG_COMPOUND)){
            var entry=(CompoundTag)item;
            if(entry.hasUUID("city") && entry.hasUUID("npc"))
                staff.roster.computeIfAbsent(entry.getUUID("city"),k->new HashMap<>())
                        .computeIfAbsent(entry.getString("job"),k->new HashSet<>()).add(entry.getUUID("npc"));
        }
        return staff;
    }
    @Override public CompoundTag save(CompoundTag data,HolderLookup.Provider registries){
        var list=new ListTag();
        roster.forEach((city,jobs)->jobs.forEach((job,members)->members.forEach(npc->{
            var entry=new CompoundTag();
            entry.putUUID("city",city);entry.putString("job",job);entry.putUUID("npc",npc);list.add(entry);
        })));
        data.put("roster",list);
        return data;
    }
}

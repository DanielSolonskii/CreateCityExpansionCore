package com.example.examplemod.outpost;

import com.example.examplemod.city.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.*;

final class OutpostData extends SavedData {
    final Map<CityPlot, OutpostSite> sites = new LinkedHashMap<>();
    // Restarts reset the encounter, never award a victory or replenish a stockpile.
    final Map<OutpostSite, OutpostBattle> battles = new HashMap<>();
    final Map<OutpostSite, OutpostDirector> residents = new HashMap<>();

    static OutpostData get(ServerLevel world) {
        return world.getServer().overworld().getDataStorage().computeIfAbsent(
                new Factory<>(OutpostData::new, OutpostData::read, null), "ccec_outposts");
    }
    static CityPlot plot(BlockPos pos) { return CityPlot.at(Level.OVERWORLD.location(), pos); }
    OutpostSite at(BlockPos pos) {
        if (sites.isEmpty()) return null;
        OutpostSite site = sites.get(plot(pos));
        return site != null && site.contains(pos) ? site : null;
    }
    void reserve(ServerLevel level) {
        OutpostUsers.reserve(CityManager.get(level), sites.keySet());
    }
    @Override public CompoundTag save(CompoundTag root, HolderLookup.Provider provider) {
        root.putInt("Version", 1);
        ListTag list = new ListTag();
        sites.values().forEach(site -> list.add(site.write()));
        root.put("Sites", list);
        return root;
    }
    static OutpostData read(CompoundTag root, HolderLookup.Provider provider) {
        var data = new OutpostData();
        if (root.getInt("Version") != 1) throw new IllegalArgumentException("Invalid outpost version");
        for (Tag entry : root.getList("Sites", Tag.TAG_COMPOUND)) {
            var site = OutpostSite.read((CompoundTag)entry);
            var plot = plot(site.origin);
            if (data.sites.putIfAbsent(plot, site) != null)
                throw new IllegalArgumentException("Duplicate outpost " + plot);
        }
        return data;
    }
}

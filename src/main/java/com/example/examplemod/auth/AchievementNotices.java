package com.example.examplemod.auth;

import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** Server-owned receipts survive reconnects and restarts. In-flight tickets never go to disk. */
public final class AchievementNotices extends SavedData {
    private final Map<UUID,Set<String>> seen = new HashMap<>();
    private final Map<UUID,Map<UUID,String>> pending = new HashMap<>();

    static AchievementNotices get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new Factory<>(AchievementNotices::new, AchievementNotices::load, null), "ccec_achievement_notices");
    }

    public Map<UUID,String> offer(UUID player, List<String> awards) {
        var delivered = seen.getOrDefault(player, Set.of());
        var tickets = pending.computeIfAbsent(player, ignored -> new HashMap<>());
        var fresh = new LinkedHashMap<UUID,String>();
        for (String id : awards) {
            if (delivered.contains(id) || tickets.containsValue(id)) continue;
            var ticket = UUID.randomUUID();
            tickets.put(ticket,id);
            fresh.put(ticket,id);
        }
        if (tickets.isEmpty()) pending.remove(player);
        return fresh;
    }

    public boolean acknowledge(UUID player, UUID ticket) {
        var tickets = pending.get(player);
        if (tickets == null) return false;
        String id = tickets.remove(ticket);
        if (id == null) return false;
        if (tickets.isEmpty()) pending.remove(player);
        if (!seen.computeIfAbsent(player, ignored -> new HashSet<>()).add(id)) return false;
        setDirty();
        return true;
    }

    public void disconnect(UUID player) {
        pending.remove(player);
    }

    public static AchievementNotices load(CompoundTag root, HolderLookup.Provider lookup) {
        var data = new AchievementNotices();
        for (Tag entry : root.getList("Players",Tag.TAG_COMPOUND)) {
            var row = (CompoundTag)entry;
            if (!row.hasUUID("Player")) continue;
            var player = row.getUUID("Player");
            for (Tag value : row.getList("Seen",Tag.TAG_STRING)) {
                String id = value.getAsString();
                if (id.matches("[a-z0-9_]{1,48}"))
                    data.seen.computeIfAbsent(player, ignored -> new HashSet<>()).add(id);
            }
        }
        return data;
    }

    @Override public CompoundTag save(CompoundTag root, HolderLookup.Provider lookup) {
        var rows = new ListTag();
        seen.forEach((player,ids) -> {
            var row = new CompoundTag();
            row.putUUID("Player",player);
            var medals = new ListTag();
            ids.forEach(id -> medals.add(StringTag.valueOf(id)));
            row.put("Seen",medals);
            rows.add(row);
        });
        root.put("Players",rows);
        return root;
    }
}

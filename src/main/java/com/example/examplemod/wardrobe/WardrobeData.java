package com.example.examplemod.wardrobe;

import java.util.HashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** Server-owned collection and outfit, shared across dimensions and player respawns. */
public final class WardrobeData extends SavedData {
    private final Map<UUID, Long> firstVisits = new HashMap<>();
    private final Set<UUID> wearing = new HashSet<>();
    private final Map<UUID, Integer> rewards = new HashMap<>();
    private final Map<UUID, Integer> accessories = new HashMap<>();
    private final Map<UUID, WardrobeStyle> styles = new HashMap<>();
    static final int WATCH_TICKS = 10 * 60 * 60 * 20;

    int ownedMask(UUID id) { return (owns(id) ? 1 : 0) | rewards.getOrDefault(id, 0); }
    int outfit(UUID id) { return (wearing(id) ? 1 : 0) | accessories.getOrDefault(id, 0); }
    WardrobeStyle style(UUID id) { return styles.getOrDefault(id, WardrobeStyle.EMPTY); }

    boolean applyStyle(UUID id, int mask, WardrobeStyle next) {
        if ((mask & ~ownedMask(id)) != 0) return false;
        boolean changed = applyOutfit(id, mask);
        if (style(id).equals(next)) return changed;
        if (next.equals(WardrobeStyle.EMPTY)) styles.remove(id);
        else styles.put(id, next);
        setDirty();
        return true;
    }

    boolean reward(UUID id, int ticks, int flowers) {
        int before = rewards.getOrDefault(id, 0);
        int earned = before;
        if (ticks >= WATCH_TICKS) earned |= WardrobeItem.WATCH.bit;
        if (flowers >= 3) earned |= WardrobeItem.BAG.bit;
        if (earned == before) return false;
        rewards.put(id, earned);
        setDirty();
        return true;
    }

    boolean applyOutfit(UUID id, int mask) {
        if ((mask & ~ownedMask(id)) != 0 || outfit(id) == mask) return false;
        equip(id, (mask & 1) != 0);
        accessories.put(id, mask & 6);
        setDirty();
        return true;
    }

    private long alphaEnd = Long.MAX_VALUE;
    boolean historyImported;

    public static WardrobeData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new Factory<>(WardrobeData::new, WardrobeData::load, null), "ccec_wardrobe");
    }

    public boolean owns(UUID character) { return firstVisits.getOrDefault(character, Long.MAX_VALUE) < alphaEnd; }
    public boolean wearing(UUID character) { return wearing.contains(character); }

    public void visit(UUID character, long time) {
        if (time > 0 && time < firstVisits.getOrDefault(character, Long.MAX_VALUE)) {
            firstVisits.put(character, time);
            setDirty();
        }
    }

    long alphaEnd() { return alphaEnd; }

    void setAlphaEnd(long end) {
        alphaEnd = end;
        wearing.removeIf(id -> !owns(id));
        setDirty();
    }

    /** Returns true only for an accepted change that observers need to receive. */
    public boolean equip(UUID character, boolean glasses) {
        if (glasses && !owns(character)) return false;
        boolean changed = glasses ? wearing.add(character) : wearing.remove(character);
        if (changed) setDirty();
        return changed;
    }

    static WardrobeData load(CompoundTag root, HolderLookup.Provider lookup) {
        var data = new WardrobeData();
        if (root.contains("AlphaEnd", Tag.TAG_LONG)) data.alphaEnd = root.getLong("AlphaEnd");
        data.historyImported = root.getBoolean("HistoryImported");
        for (var entry : root.getList("AlphaGlasses", Tag.TAG_COMPOUND)) {
            var tag = (CompoundTag) entry;
            if (!tag.hasUUID("Character")) continue;
            var id = tag.getUUID("Character");
            data.visit(id, tag.getLong("FirstVisit"));
            data.rewards.put(id, tag.getInt("Rewards") & 6);
            data.accessories.put(id, tag.getInt("Accessories") & data.rewards.get(id));
            var style = WardrobeStyle.load(tag.getCompound("Style"));
            if (!style.equals(WardrobeStyle.EMPTY)) data.styles.put(id, style);
            if (tag.getBoolean("Wearing") && data.owns(id)) data.wearing.add(id);
        }
        return data;
    }

    @Override public CompoundTag save(CompoundTag root, HolderLookup.Provider lookup) {
        var list = new ListTag();
        for (var visit : firstVisits.entrySet()) {
            var id = visit.getKey();
            var entry = new CompoundTag();
            entry.putUUID("Character", id);
            entry.putLong("FirstVisit", visit.getValue());
            entry.putInt("Rewards", rewards.getOrDefault(id, 0));
            entry.putInt("Accessories", accessories.getOrDefault(id, 0));
            entry.putBoolean("Wearing", wearing(id));
            if (styles.containsKey(id)) entry.put("Style", style(id).save());
            list.add(entry);
        }
        root.put("AlphaGlasses", list);
        root.putLong("AlphaEnd", alphaEnd);
        root.putBoolean("HistoryImported", historyImported);
        return root;
    }
}

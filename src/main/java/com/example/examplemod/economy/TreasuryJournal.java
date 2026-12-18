package com.example.examplemod.economy;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** City-scoped receipts only. Authoritative balances remain in Treasuries. */
final class TreasuryJournal {
    private static final int LIMIT = 50;
    record Entry(UUID receipt, long time, long delta, UUID actor) {}
    private final Map<UUID, ArrayDeque<Entry>> recent = new HashMap<>();

    void record(UUID city, UUID receipt, long time, long delta, UUID actor) {
        if (delta == 0) return;
        var entries = recent.computeIfAbsent(city, ignored -> new ArrayDeque<>());
        entries.addFirst(new Entry(receipt, time, delta, actor));
        if (entries.size() > LIMIT) entries.removeLast();
    }

    List<Entry> history(UUID city) {
        var entries = recent.get(city);
        return entries == null ? List.of() : List.copyOf(entries);
    }

    ListTag save() {
        var rows = new ListTag();
        recent.forEach((city, entries) -> {
            for (var entry : entries) {
                var row = new CompoundTag();
                row.putUUID("City", city);
                row.putUUID("Receipt", entry.receipt());
                row.putLong("Time", entry.time());
                row.putLong("Delta", entry.delta());
                if (entry.actor() != null) row.putUUID("Actor", entry.actor());
                rows.add(row);
            }
        });
        return rows;
    }

    void load(ListTag rows) {
        recent.clear();
        for (Tag raw : rows) {
            var row = (CompoundTag) raw;
            if (!row.hasUUID("City") || !row.hasUUID("Receipt") || row.getLong("Delta") == 0) continue;
            var entries = recent.computeIfAbsent(row.getUUID("City"), ignored -> new ArrayDeque<>());
            if (entries.size() < LIMIT) entries.addLast(new Entry(row.getUUID("Receipt"), row.getLong("Time"),
                    row.getLong("Delta"), row.hasUUID("Actor") ? row.getUUID("Actor") : null));
        }
    }
}

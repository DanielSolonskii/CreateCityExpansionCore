package com.example.examplemod.client.logistics;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.resources.ResourceLocation;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** One client connection owns the shopping list. Prices are display hints and never sent to the server. */
final class MasterStoreCart {
    static final int CAPACITY = 12, LIMIT = 4096;
    private static final int FAVORITE_LIMIT = 256;
    private final Map<String, Line> lines = new LinkedHashMap<>();
    private final Set<String> favorites = new LinkedHashSet<>();
    private final Path file;
    String destination = "";
    boolean pickup;

    record Line(String id, int quantity, long price) {}

    MasterStoreCart(Path file) {
        this.file = file;
        if (!Files.isRegularFile(file)) return;
        try (var ids = Files.lines(file)) {
            ids.filter(id -> id.length() <= 256 && ResourceLocation.tryParse(id) != null)
                    .limit(FAVORITE_LIMIT).forEach(favorites::add);
        } catch (IOException | java.io.UncheckedIOException ignored) {
            // A broken local preference file cannot block orders.
        }
    }

    boolean favorite(String id) { return favorites.contains(id); }

    String toggle(String id) {
        if (!favorites.remove(id)) {
            if (favorites.size() >= FAVORITE_LIMIT || id.length() > 256) return "favorites_full";
            favorites.add(id);
            if (favoriteIds().toString().length() > 14000) {
                favorites.remove(id);
                return "favorites_full";
            }
        }
        try {
            Files.createDirectories(file.getParent());
            Files.write(file, favorites);
            return "";
        } catch (IOException ex) {
            return "favorites_unsaved";
        }
    }

    ListTag favoriteIds() {
        var ids = new ListTag();
        for (String id : favorites) ids.add(StringTag.valueOf(id));
        return ids;
    }

    List<Line> lines() { return List.copyOf(lines.values()); }
    int size() { return lines.size(); }
    int count(String id) { var old = lines.get(id); return old == null ? 0 : old.quantity; }
    void clear() { lines.clear(); }
    void remove(String id) { lines.remove(id); }
    boolean set(String id, int count, long price) {
        if (count < 1 || count > LIMIT || lines.size() >= CAPACITY && !lines.containsKey(id)) return false;
        lines.put(id, new Line(id, count, price));
        return true;
    }

    boolean repeat(ListTag items) {
        if (items.isEmpty() || items.size() > CAPACITY) return false;
        var copy = new LinkedHashMap<String, Line>();
        for (var raw : items) {
            if (!(raw instanceof CompoundTag item)) return false;
            String id = item.getString("Id");
            int count = item.getInt("Quantity");
            if (ResourceLocation.tryParse(id) == null || copy.containsKey(id) || count < 1 || count > LIMIT) return false;
            copy.put(id, new Line(id, count, item.getLong("Price")));
        }
        clear();
        lines.putAll(copy);
        return true;
    }

    ListTag payload() {
        var result = new ListTag();
        for (var line : lines.values()) {
            var row = new CompoundTag();
            row.putString("Id", line.id);
            row.putInt("Quantity", line.quantity);
            result.add(row);
        }
        return result;
    }
}

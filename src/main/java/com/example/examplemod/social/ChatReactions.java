package com.example.examplemod.social;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.*;
import java.util.function.Predicate;

/** Server-owned choices live and expire with the message. Only totals and the viewer's choice travel. */
public record ChatReactions(Map<UUID, String> choices) {
    public static final List<String> QUICK = List.of("👍", "❤", "🔥", "😂", "😮", "😢", "👎", "🎉");
    public static final int LIMIT = 512;
    public static final ChatReactions EMPTY = new ChatReactions(Map.of());

    public ChatReactions {
        choices = Map.copyOf(choices);
    }

    /** Empty string clears the choice. Setting it explicitly makes repeated requests idempotent. */
    public ChatReactions with(UUID actor, String emoji) {
        if (emoji == null || !emoji.isEmpty() && !QUICK.contains(emoji)) return null;
        if (emoji.equals(choices.getOrDefault(actor, ""))) return this;
        if (choices.size() >= LIMIT && !choices.containsKey(actor)) return null;
        var updated = new HashMap<>(choices);
        if (emoji.isEmpty()) updated.remove(actor);
        else updated.put(actor, emoji);
        return updated.isEmpty() ? EMPTY : new ChatReactions(updated);
    }

    public void save(CompoundTag message) {
        if (choices.isEmpty()) return;
        var list = new ListTag();
        choices.forEach((id, emoji) -> {
            var tag = new CompoundTag();
            tag.putUUID("Player", id);
            tag.putString("Emoji", emoji);
            list.add(tag);
        });
        message.put("Reactions", list);
    }

    public static ChatReactions load(CompoundTag message, Predicate<UUID> allowed) {
        var entries = message.getList("Reactions", Tag.TAG_COMPOUND);
        if (entries.isEmpty()) return EMPTY;
        var choices = new HashMap<UUID, String>();
        for (var entry : entries) {
            var tag = (CompoundTag) entry;
            if (!tag.hasUUID("Player") || !QUICK.contains(tag.getString("Emoji"))) continue;
            var id = tag.getUUID("Player");
            if (allowed.test(id)) choices.put(id, tag.getString("Emoji"));
            if (choices.size() == LIMIT) break;
        }
        return new ChatReactions(choices);
    }

    public record Chip(String emoji, int count, boolean mine) {}

    public List<Chip> summary(UUID viewer) {
        if (choices.isEmpty()) return List.of();
        var counts = new HashMap<String, Integer>();
        choices.values().forEach(emoji -> counts.merge(emoji, 1, Integer::sum));
        return QUICK.stream().filter(counts::containsKey)
                .map(emoji -> new Chip(emoji, counts.get(emoji), emoji.equals(choices.get(viewer)))).toList();
    }

    public void writeSummary(CompoundTag message, UUID viewer) {
        if (choices.isEmpty()) return;
        var counts = new CompoundTag();
        for (var chip : summary(viewer)) {
            counts.putInt(chip.emoji(), chip.count());
            if (chip.mine()) counts.putString("Mine", chip.emoji());
        }
        message.put("ReactionCounts", counts);
    }

    public static List<Chip> readSummary(CompoundTag message) {
        if (!message.contains("ReactionCounts")) return List.of();
        var counts = message.getCompound("ReactionCounts");
        return QUICK.stream().filter(emoji -> counts.getInt(emoji) > 0 && counts.getInt(emoji) <= LIMIT)
                .map(emoji -> new Chip(emoji, counts.getInt(emoji), emoji.equals(counts.getString("Mine")))).toList();
    }
}

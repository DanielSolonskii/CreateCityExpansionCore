package com.example.examplemod.estate;

import com.example.examplemod.city.City;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Supplementary construction rights in one holding. City roles and treasury rights are independent. */
public record EstateAccess(UUID steward, Set<UUID> builders) {
    public static final EstateAccess EMPTY = new EstateAccess(null, Set.of());

    public EstateAccess {
        builders = Set.copyOf(builders);
    }

    public boolean permits(UUID player) {
        return player != null && (player.equals(steward) || builders.contains(player));
    }

    EstateAccess without(UUID player) {
        if (!permits(player)) return this;
        var next = new HashSet<>(builders);
        next.remove(player);
        return new EstateAccess(player.equals(steward) ? null : steward, next);
    }

    CompoundTag encode() {
        var data = new CompoundTag();
        if (steward != null) data.putUUID("Steward", steward);
        var list = new ListTag();
        for (UUID id : builders.stream().sorted().toList()) list.add(NbtUtils.createUUID(id));
        data.put("Builders", list);
        return data;
    }

    static EstateAccess decode(CompoundTag data, City city) {
        UUID steward = data.hasUUID("Steward") ? data.getUUID("Steward") : null;
        if (steward != null && !city.hasPrimaryMember(steward)) steward = null;
        var builders = new HashSet<UUID>();
        for (Tag id : data.getList("Builders", Tag.TAG_INT_ARRAY)) {
            UUID player = NbtUtils.loadUUID(id);
            if (!player.equals(steward) && city.hasPrimaryMember(player)) builders.add(player);
        }
        return new EstateAccess(steward, builders);
    }
}

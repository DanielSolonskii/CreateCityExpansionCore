package com.example.examplemod.community;

import com.example.examplemod.city.City;
import com.example.examplemod.city.CityInvite;
import com.example.examplemod.city.CityManager;
import com.example.examplemod.city.CityMember.Role;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** Opt-in public listings. They never represent a membership or a personal invitation. */
public final class CityRecruitment extends SavedData {
    static final long TTL = Duration.ofDays(7).toMillis();
    static final List<String> SPECIALTIES = List.of("build", "rail", "industry", "community");
    public record Listing(String specialty, long expiresAt, UUID actor) {}
    private final Map<UUID, Listing> listings = new HashMap<>();

    public static CityRecruitment get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new Factory<>(CityRecruitment::new, CityRecruitment::load, null), "ccec_city_recruitment");
    }

    public static boolean allowed(City city, UUID actor) {
        if (city == null || actor == null || !city.hasPrimaryMember(actor)) return false;
        var role = CityAuthority.role(city, actor);
        return role == Role.OWNER && city.isOwner(actor) || role == Role.ADMIN || role == Role.BUILDER;
    }

    public static boolean canRevoke(City city, UUID actor, CityInvite invite) {
        return invite != null && allowed(city, actor) && (city.isAdmin(actor) || actor.equals(invite.getInvokerId()));
    }

    static boolean valid(String specialty) {
        return specialty != null && ("closed".equals(specialty) || SPECIALTIES.contains(specialty));
    }

    String change(City city, UUID actor, String specialty, long now) {
        if (!allowed(city, actor)) return "permission";
        if (!valid(specialty)) return "invalid";
        if ("closed".equals(specialty)) {
            if (listings.remove(city.getId()) != null) setDirty();
        } else {
            listings.put(city.getId(), new Listing(specialty, Math.addExact(now, TTL), actor));
            setDirty();
        }
        return "ok";
    }

    public Listing active(City city, long now) {
        if (city == null) return null;
        Listing listing = listings.get(city.getId());
        if (listing != null && (listing.expiresAt() <= now || !allowed(city, listing.actor()))) {
            listings.remove(city.getId());
            setDirty();
            return null;
        }
        return listing;
    }

    public void prune(CityManager cities, long now) {
        if (listings.entrySet().removeIf(entry -> entry.getValue().expiresAt() <= now
                || !allowed(cities.getCity(entry.getKey()), entry.getValue().actor()))) setDirty();
    }

    static CityRecruitment load(CompoundTag root, HolderLookup.Provider lookup) {
        var data = new CityRecruitment();
        for (Tag raw : root.getList("Listings", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) raw;
            String specialty = row.getString("Specialty");
            if (row.hasUUID("City") && row.hasUUID("Actor") && SPECIALTIES.contains(specialty)
                    && row.getLong("ExpiresAt") > 0) {
                data.listings.put(row.getUUID("City"), new Listing(specialty, row.getLong("ExpiresAt"), row.getUUID("Actor")));
            }
        }
        return data;
    }

    @Override public CompoundTag save(CompoundTag root, HolderLookup.Provider lookup) {
        var rows = new ListTag();
        listings.forEach((city, listing) -> {
            var row = new CompoundTag();
            row.putUUID("City", city);
            row.putUUID("Actor", listing.actor());
            row.putString("Specialty", listing.specialty());
            row.putLong("ExpiresAt", listing.expiresAt());
            rows.add(row);
        });
        root.put("Listings", rows);
        return root;
    }
}

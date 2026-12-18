package com.example.examplemod.estate;

import com.example.examplemod.city.City;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** One mayoral mandate and the residents' building requests for a single estate.
 * The budget is a spending ceiling for this appointment. No CR are held here. */
public record EstateGovernment(Mandate mandate, Set<UUID> requests) {
    public static final int STAFF = 1, RENAME = 2, EXPAND = 4;
    public static final int MAX_REQUESTS = 128;
    public static final long MAX_BUDGET = 1_000_000_000L;
    public static final EstateGovernment EMPTY = vacant(Set.of());

    /** Keep the same object for queue-only edits. A new appointment always creates a fresh mandate. */
    public record Mandate(UUID governor, int powers, long expiresAt, long budget, long spent, UUID grantor) {
        public Mandate {
            if (governor == null || grantor == null || governor.equals(grantor) || spent < 0 || spent > budget
                    || !validMandate(powers, expiresAt, budget)) throw new IllegalArgumentException("Invalid estate mandate");
        }
    }

    public EstateGovernment {
        requests = Set.copyOf(requests);
        if (requests.size() > MAX_REQUESTS || mandate != null && requests.contains(mandate.governor()))
            throw new IllegalArgumentException("Invalid estate requests");
    }

    EstateGovernment(UUID governor, int powers, long expiresAt, long budget, long spent,
                     Set<UUID> requests, UUID grantor) {
        this(new Mandate(governor, powers, expiresAt, budget, spent, grantor), requests);
    }

    public UUID governor() { return mandate == null ? null : mandate.governor(); }
    public UUID grantor() { return mandate == null ? null : mandate.grantor(); }
    public int powers() { return mandate == null ? 0 : mandate.powers(); }
    public long expiresAt() { return mandate == null ? 0 : mandate.expiresAt(); }
    public long budget() { return mandate == null ? 0 : mandate.budget(); }
    public long spent() { return mandate == null ? 0 : mandate.spent(); }

    static boolean validMandate(int powers, long expiresAt, long budget) {
        return powers > 0 && (powers & ~(STAFF | RENAME | EXPAND)) == 0 && expiresAt >= 0
                && budget >= 0 && budget <= MAX_BUDGET && (budget == 0 || (powers & EXPAND) != 0);
    }

    public boolean governs(UUID actor) {
        return actor != null && actor.equals(governor())
                && (expiresAt() == 0 || System.currentTimeMillis() < expiresAt());
    }

    public boolean allows(UUID actor, int power) {
        return power != 0 && (powers() & power) == power && governs(actor);
    }

    public long remaining() { return governs(governor()) ? budget() - spent() : 0; }

    static EstateGovernment vacant(Set<UUID> requests) {
        return new EstateGovernment(null, requests);
    }

    EstateGovernment withRequest(UUID player, boolean add) {
        if (requests.contains(player) == add) return this;
        var next = new HashSet<>(requests);
        if (add) next.add(player);
        else next.remove(player);
        return new EstateGovernment(mandate, next);
    }

    EstateGovernment debit(long cost) {
        if (cost < 0 || cost > budget() - spent()) throw new IllegalArgumentException("Invalid estate debit");
        return new EstateGovernment(governor(), powers(), expiresAt(), budget(), spent() + cost, requests, grantor());
    }

    CompoundTag encode() {
        var tag = new CompoundTag();
        if (mandate != null) {
            tag.putUUID("Governor", governor());
            tag.putUUID("Grantor", grantor());
            tag.putInt("Powers", powers());
            tag.putLong("ExpiresAt", expiresAt());
            tag.putLong("Budget", budget());
            tag.putLong("Spent", spent());
        }
        var pending = new ListTag();
        for (var player : requests.stream().sorted().toList()) pending.add(NbtUtils.createUUID(player));
        tag.put("Requests", pending);
        return tag;
    }

    static EstateGovernment decode(CompoundTag tag, City city) {
        var requests = new HashSet<UUID>();
        var pending = tag.getList("Requests", Tag.TAG_INT_ARRAY);
        if (pending.size() > MAX_REQUESTS) throw new IllegalArgumentException("Too many estate requests");
        for (var entry : pending) {
            UUID id = NbtUtils.loadUUID(entry);
            if (city.hasPrimaryMember(id)) requests.add(id);
        }
        if (!tag.contains("Governor")) return vacant(requests);
        // A missing expiry must never turn a temporary mandate into a permanent one.
        if (!tag.hasUUID("Governor") || !tag.hasUUID("Grantor") || !tag.contains("Powers", Tag.TAG_INT)
                || !tag.contains("ExpiresAt", Tag.TAG_LONG) || !tag.contains("Budget", Tag.TAG_LONG)
                || !tag.contains("Spent", Tag.TAG_LONG)) throw new IllegalArgumentException("Incomplete estate mandate");
        return new EstateGovernment(tag.getUUID("Governor"), tag.getInt("Powers"), tag.getLong("ExpiresAt"),
                tag.getLong("Budget"), tag.getLong("Spent"), requests, tag.getUUID("Grantor"));
    }
}

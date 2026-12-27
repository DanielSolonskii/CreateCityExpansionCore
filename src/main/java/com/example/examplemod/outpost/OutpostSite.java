package com.example.examplemod.outpost;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import java.util.UUID;

/** A single registered structure. All mutations happen on the server thread. */
final class OutpostSite {
    final BlockPos origin;
    final boolean spider, alternate;
    int level = 1;
    // Bit 0 and bit 1 are the two specialisations, including damaged hardware.
    int fitted, damaged;
    UUID garrison, state;
    UUID challenger, challengerState;
    long protectedUntil, opens, closes;
    int supplies, localStock, nationalStock;
    long nextBatch;
    int captures, repelled;
    String lastVictory = "";

    OutpostSite(BlockPos origin, boolean spider, boolean alternate) {
        this.origin = origin.immutable();
        this.spider = spider;
        this.alternate = alternate;
    }

    BlockPos core() { return origin.offset(0, 0, 9); }
    BlockPos post(int i) { return origin.offset(i % 2 == 0 ? -9 : 9, 1, i < 2 ? 0 : 9); }
    int postIndex(BlockPos pos) {
        for (int i = 0; i < 4; i++) if (post(i).equals(pos)) return i;
        return -1;
    }
    boolean contains(BlockPos pos) {
        return Math.abs(origin.getX() - pos.getX()) <= 21 && Math.abs(origin.getZ() - pos.getZ()) <= 21
                && pos.getY() >= origin.getY() - 6 && pos.getY() <= origin.getY() + 21;
    }
    AABB bounds() { return new AABB(-21,-6,-21,22,22,22).move(origin); }
    String title() { return spider ? "Камнедробитель" : "Железный комендант"; }
    String variant() {
        return spider ? (alternate ? "Малахитовая развилка" : "Медный пролёт")
                : (alternate ? "Синий бастион" : "Алые шпили");
    }
    String module(int bit) {
        return spider ? (bit == 1 ? "Магнит" : "Двойное дно") : (bit == 1 ? "Миномёт" : "Таран");
    }
    boolean active(int bit) { return (fitted & ~damaged & bit) != 0; }
    boolean occupied() { return garrison != null; }
    boolean own(UUID city, UUID country) {
        return occupied() && (state != null ? state.equals(country) : garrison.equals(city));
    }
    void cancelChallenge() {
        challenger = null;
        challengerState = null;
        opens = closes = 0;
    }
    void capture(UUID city, UUID country, long now, String victors) {
        garrison = city;
        state = country;
        // The first service decision after a high-level conquest is which module to salvage.
        damaged = Integer.bitCount(fitted) == 2 ? fitted : 0;
        localStock = nationalStock = supplies = 0;
        nextBatch = 0;
        protectedUntil = now + OutpostRules.TRUCE;
        cancelChallenge();
        captures++;
        lastVictory = victors;
    }
    void produce(long now) {
        if (!occupied() || supplies <= 0 || nextBatch > now) return;
        int batches = (int)Math.min(supplies, 1 + (now - nextBatch) / OutpostRules.PRODUCTION);
        int multiplier = level >= 3 ? 2 : 1;
        localStock += batches * (state == null ? 10 : 3) * multiplier;
        if (state != null) nationalStock += batches * 7 * multiplier;
        nextBatch += batches * OutpostRules.PRODUCTION;
        supplies -= batches;
    }

    CompoundTag write() {
        CompoundTag t = new CompoundTag();
        t.putLong("Origin", origin.asLong());
        t.putBoolean("Spider", spider);
        t.putBoolean("Alternate", alternate);
        t.putInt("Level", level);
        t.putInt("Fitted", fitted);
        t.putInt("Damaged", damaged);
        if (garrison != null) t.putUUID("Garrison", garrison);
        if (state != null) t.putUUID("State", state);
        if (challenger != null) t.putUUID("Challenger", challenger);
        if (challengerState != null) t.putUUID("ChallengerState", challengerState);
        t.putLong("ProtectedUntil", protectedUntil);
        t.putLong("Opens", opens);
        t.putLong("Closes", closes);
        t.putInt("Fuel", supplies);
        t.putInt("Local", localStock);
        t.putInt("National", nationalStock);
        t.putLong("NextBatch", nextBatch);
        t.putInt("Captures", captures);
        t.putInt("Repelled", repelled);
        t.putString("Last", lastVictory);
        return t;
    }

    static OutpostSite read(CompoundTag t) {
        if (!t.contains("Origin", 4)) throw new IllegalArgumentException("Invalid outpost origin");
        var site = new OutpostSite(BlockPos.of(t.getLong("Origin")), t.getBoolean("Spider"), t.getBoolean("Alternate"));
        site.level = Mth.clamp(t.getInt("Level"), 1, 5);
        site.fitted = t.getInt("Fitted") & 3;
        site.damaged = t.getInt("Damaged") & site.fitted;
        if (t.hasUUID("Garrison")) site.garrison = t.getUUID("Garrison");
        if (t.hasUUID("State")) site.state = t.getUUID("State");
        if (t.hasUUID("Challenger")) site.challenger = t.getUUID("Challenger");
        if (t.hasUUID("ChallengerState")) site.challengerState = t.getUUID("ChallengerState");
        site.protectedUntil = t.getLong("ProtectedUntil");
        site.opens = t.getLong("Opens");
        site.closes = t.getLong("Closes");
        site.supplies = Mth.clamp(t.getInt("Fuel"), 0, 12);
        site.localStock = Mth.clamp(t.getInt("Local"), 0, 1000);
        site.nationalStock = Mth.clamp(t.getInt("National"), 0, 1000);
        site.nextBatch = t.getLong("NextBatch");
        site.captures = t.getInt("Captures");
        site.repelled = t.getInt("Repelled");
        site.lastVictory = t.getString("Last");
        return site;
    }
}

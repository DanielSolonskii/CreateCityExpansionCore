package com.example.examplemod.city;

import java.util.*;
import net.minecraft.nbt.*;

/** Persistent city policy and directed challenge history. Independent of the bounded campaign archive. */
final class WarDiplomacy {
    static final long POLICY_MS=7L*WarBook.OFFER_MS;
    static final long TRUCE_MS=7L*WarBook.OFFER_MS, RECOVERY_MS=3L*WarBook.OFFER_MS;
    record Pair(UUID issuer,UUID target) {
        static Pair mutual(UUID a,UUID b) { return a.compareTo(b)<0?new Pair(a,b):new Pair(b,a); }
    }
    private final Map<Pair,Long> truces=new HashMap<>();
    private final Map<UUID,Long> recovering=new HashMap<>();

    long truce(UUID a,UUID b) {
        return a==null || b==null || a.equals(b)?0:truces.getOrDefault(Pair.mutual(a,b),0L);
    }
    long recovery(UUID id) { return recovering.getOrDefault(id,0L); }
    String restriction(UUID a,UUID b,long now) {
        if (truce(a,b)>now) return "truce";
        return Math.max(recovery(a),recovery(b))>now?"recovering":null;
    }
    void ended(UUID a,UUID b,UUID loser,long at) {
        if (at<=0) return;
        truces.entrySet().removeIf(e->e.getValue()<=at);
        recovering.entrySet().removeIf(e->e.getValue()<=at);
        truces.merge(Pair.mutual(a,b),Math.addExact(at,TRUCE_MS),Math::max);
        if (loser!=null) recovering.merge(loser,Math.addExact(at,RECOVERY_MS),Math::max);
    }
    record Refusals(int count,long retryAt) {}
    record Status(boolean neutral,long until) {}
    private static final Refusals NONE=new Refusals(0,0);
    private static final Status DEFAULT=new Status(false,0);
    private final Map<Pair,Refusals> challenges=new HashMap<>();
    private final Map<UUID,Status> cities=new HashMap<>();

    boolean empty() { return challenges.isEmpty() && cities.isEmpty() && truces.isEmpty() && recovering.isEmpty(); }
    Status status(UUID id) { return cities.getOrDefault(id,DEFAULT); }
    void choose(UUID city,boolean neutral,long now) {
        cities.put(city,new Status(neutral,now+POLICY_MS));
    }
    Refusals refusals(UUID issuer,UUID target) {
        return challenges.getOrDefault(new Pair(issuer,target),NONE);
    }
    void refused(UUID issuer,UUID target,long now) {
        int next=Math.min(2,refusals(issuer,target).count()+1);
        challenges.put(new Pair(issuer,target),new Refusals(next,now+WarBook.OFFER_MS));
    }
    void started(UUID a,UUID b) {
        challenges.remove(new Pair(a,b));
        challenges.remove(new Pair(b,a));
    }
    void save(CompoundTag root) {
        var pauses=new ListTag();
        truces.forEach((pair,until)->{
            var row=new CompoundTag();
            row.putUUID("A",pair.issuer());
            row.putUUID("B",pair.target());
            row.putLong("Until",until);
            pauses.add(row);
        });
        root.put("Truces",pauses);
        var shields=new ListTag();
        recovering.forEach((id,until)->{
            var row=new CompoundTag();
            row.putUUID("State",id);
            row.putLong("Until",until);
            shields.add(row);
        });
        root.put("Recovery",shields);
        var offers=new ListTag();
        challenges.forEach((key,value)->{
            var row=new CompoundTag();
            row.putUUID("From",key.issuer());
            row.putUUID("To",key.target());
            row.putInt("Count",value.count());
            row.putLong("RetryAt",value.retryAt());
            offers.add(row);
        });
        root.put("Refusals",offers);
        var modes=new ListTag();
        cities.forEach((city,value)->{
            var row=new CompoundTag();
            row.putUUID("City",city);
            row.putBoolean("Neutral",value.neutral());
            row.putLong("Until",value.until());
            modes.add(row);
        });
        root.put("CityPolicies",modes);
    }
    private static ListTag rows(CompoundTag root,String key) {
        if (!root.contains(key)) return new ListTag();
        if (!(root.get(key) instanceof ListTag list) || !list.isEmpty() && list.getElementType()!=Tag.TAG_COMPOUND)
            throw new IllegalArgumentException("Invalid "+key);
        return list;
    }
    void load(CompoundTag root) {
        for (var raw:rows(root,"Truces")) {
            var t=(CompoundTag)raw;
            var pair=Pair.mutual(t.getUUID("A"),t.getUUID("B"));
            long until=t.getLong("Until");
            if (pair.issuer().equals(pair.target()) || until<=0 || truces.putIfAbsent(pair,until)!=null)
                throw new IllegalArgumentException("Invalid bilateral truce");
        }
        for (var raw:rows(root,"Recovery")) {
            var t=(CompoundTag)raw;
            long until=t.getLong("Until");
            if (until<=0 || recovering.putIfAbsent(t.getUUID("State"),until)!=null)
                throw new IllegalArgumentException("Invalid recovery window");
        }
        for (var raw:rows(root,"Refusals")) {
            var t=(CompoundTag)raw;
            var pair=new Pair(t.getUUID("From"),t.getUUID("To"));
            int count=t.getInt("Count");
            long until=t.getLong("RetryAt");
            if (pair.issuer().equals(pair.target()) || count<1 || count>2 || until<=0
                    || challenges.putIfAbsent(pair,new Refusals(count,until))!=null)
                throw new IllegalArgumentException("Invalid challenge record");
        }
        for (var raw:rows(root,"CityPolicies")) {
            var t=(CompoundTag)raw;
            var value=new Status(t.getBoolean("Neutral"),t.getLong("Until"));
            if (!t.contains("Neutral",Tag.TAG_BYTE) || value.until()<=0
                    || cities.putIfAbsent(t.getUUID("City"),value)!=null)
                throw new IllegalArgumentException("Invalid city policy");
        }
    }
}

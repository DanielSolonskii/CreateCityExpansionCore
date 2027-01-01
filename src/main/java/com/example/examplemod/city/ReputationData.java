package com.example.examplemod.city;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import static com.example.examplemod.city.ReputationRules.*;

final class ReputationData extends SavedData {
    private static final Factory<ReputationData> FACTORY=new Factory<>(ReputationData::new,ReputationData::load,null);
    private static final DateTimeFormatter TIME=DateTimeFormatter.ofPattern("dd.MM HH:mm").withZone(WarCampaign.TIME_ZONE);
    private final Map<UUID,ReputationScore> scores=new HashMap<>();
    final MilitaryStock stock=new MilitaryStock();
    // Sparse hourly playtime buckets. Players keep their activity when moving between cities.
    private final Map<UUID,Map<Long,Integer>> activity=new HashMap<>();
    record Pair(UUID attacker, UUID target) {}
    final Map<Pair,Long> kills=new HashMap<>(), attacks=new HashMap<>();

    static ReputationData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY,"ccec_city_reputation");
    }

    ReputationScore score(WarBook wars,UUID id,long now) {
        var score=scores.computeIfAbsent(id,key->new ReputationScore(now));
        score.advance(now,schedule(),wars.neutral(id)?NEUTRAL_BONUS.get():1);
        setDirty();
        return score;
    }

    void minute(MinecraftServer server,long now) {
        long hour=now/3_600_000;
        var cities=CityManager.get(server.overworld());
        var wars=WarService.book(server);
        for (var player:server.getPlayerList().getPlayers()) {
            if (!ReputationEvents.eligible(player)) continue;
            activity.computeIfAbsent(player.getUUID(),k->new HashMap<>())
                    .compute(hour,(k,v)->v==null?1:Math.min(60,v+1));
        }
        activity.values().removeIf(hours->{
            hours.keySet().removeIf(h->h<=hour-168);
            return hours.isEmpty();
        });
        kills.values().removeIf(t->now-t>=REPEAT.get()*1000L);
        attacks.values().removeIf(t->now-t>=DEFENCE.get()*1000L);
        scores.keySet().removeIf(id->cities.getCity(id)==null);
        for (var city:cities.getCities()) score(wars,city.getId(),now).paused=wars.offensiveWar(city);
        setDirty();
    }

    int active(City city,long now) {
        int count=0;
        for (var member:city.getPrimaryMembers()) {
            var hours=activity.get(member.getPlayerId());
            if (hours!=null && hours.entrySet().stream().filter(e->e.getKey()>now/3_600_000-168)
                    .mapToInt(Map.Entry::getValue).sum()>=ACTIVE.get()) count++;
        }
        return count;
    }

    void political(WarBook wars,UUID side,String kind,long now) {
        var party=wars.nation(side);
        if (party==null) return;
        var participants=party.cities.stream().filter(id->!wars.neutral(id)).toList();
        for (var id:participants) {
            var score=score(wars,id,now);
            switch (kind) {
                case "END" -> score.paused=false;
                case "PEACE" -> {
                    double bonus=score.restore(PEACE.get()/participants.size());
                    if (bonus>0) score.log(TIME.format(Instant.ofEpochMilli(now))+" Мирный договор +"+points(bonus));
                }
                default -> {
                    var cause=Cause.valueOf(kind);
                    if (cause!=Cause.CAPTURE) score.paused=true;
                    charge(score,ReputationScore.Axis.DIPLOMACY,cause,cost(cause)/participants.size(),true,"");
                }
            }
        }
    }

    static String points(double value) { return String.format(Locale.ROOT,"%.2f",value); }

    static void charge(ReputationScore score,ReputationScore.Axis axis,Cause cause,double amount,
                       boolean aggression,String detail) {
        if (amount<=0) return;
        double applied=score.charge(axis,amount,aggression);
        score.log(TIME.format(Instant.ofEpochMilli(score.updated))+" "+cause.label+detail+" −"+points(applied));
    }

    static void stockCharge(ReputationScore score,long count,double amount) {
        if (count==0 && amount<=0) return;
        double applied=score.charge(ReputationScore.Axis.PRODUCTION,amount,false);
        score.log(TIME.format(Instant.ofEpochMilli(score.updated))+" Учёт запасов ×"+count+" −"+points(applied));
    }

    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider registries) {
        tag.put("InitialStock",stock.save());
        var cities=new CompoundTag();
        scores.forEach((id,score)->cities.put(id.toString(),score.save()));
        tag.put("Cities",cities);
        var players=new CompoundTag();
        activity.forEach((id,hours)->{
            var data=new CompoundTag();
            hours.forEach((hour,minutes)->data.putInt(hour.toString(),minutes));
            players.put(id.toString(),data);
        });
        tag.put("Activity",players);
        var cooldowns=new ListTag();
        kills.forEach((pair,time)->{
            var entry=new CompoundTag();
            entry.putUUID("From",pair.attacker());
            entry.putUUID("To",pair.target());
            entry.putLong("Time",time);
            cooldowns.add(entry);
        });
        tag.put("Kills",cooldowns);
        return tag;
    }

    static ReputationData load(CompoundTag tag,HolderLookup.Provider registries) {
        var data=new ReputationData();
        data.stock.load(tag.getCompound("InitialStock"));
        var cities=tag.getCompound("Cities");
        for (String id:cities.getAllKeys()) data.scores.put(UUID.fromString(id),ReputationScore.load(cities.getCompound(id)));
        var players=tag.getCompound("Activity");
        for (String id:players.getAllKeys()) {
            var hours=players.getCompound(id);
            var map=new HashMap<Long,Integer>();
            for (String key:hours.getAllKeys()) map.put(Long.parseLong(key),hours.getInt(key));
            data.activity.put(UUID.fromString(id),map);
        }
        for (var item:tag.getList("Kills",Tag.TAG_COMPOUND)) {
            var entry=(CompoundTag)item;
            data.kills.put(new Pair(entry.getUUID("From"),entry.getUUID("To")),entry.getLong("Time"));
        }
        return data;
    }
}

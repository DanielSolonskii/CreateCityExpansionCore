package com.example.examplemod.city;

import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

/** Immutable all-world balance. Recount only when control changes, never from client map layers. */
public record WarDominance(Side first, Side second, UUID issuer, long elapsed) {
    public static final long DURATION=480_000L;
    public static final int MIN_CELLS=3, BLOCKADE_CELLS=5;

    /** Each side describes its own original titles and current losses. */
    public record Side(UUID id, int size, CityPlot capital, Set<CityPlot> centers,
                       int lost, int value, int lostCenters, boolean capitalLost) {
        public Side {
            centers=Set.copyOf(centers);
            if (size<0 || lost<0 || lost>size || value<0 || lostCenters<0 || lostCenters>centers.size()
                    || capital!=null && !centers.contains(capital) || capitalLost && capital==null)
                throw new IllegalArgumentException("Invalid military balance");
        }
        public int threshold() { return Math.clamp(2*(int)Math.ceil(2*Math.sqrt(size)),12,40); }
    }

    public WarDominance {
        if (first.id().equals(second.id()) || issuer!=null && !issuer.equals(first.id()) && !issuer.equals(second.id())
                || elapsed<0 || elapsed>DURATION || issuer==null && elapsed!=0)
            throw new IllegalArgumentException("Invalid ultimatum");
    }
    public Side own(UUID id) { return first.id().equals(id)?first:second; }
    public Side enemy(UUID id) { return first.id().equals(id)?second:first; }
    public int lead(UUID id) { return enemy(id).value()-own(id).value(); }
    public boolean blockade(UUID id) {
        var opponent=enemy(id);
        return lead(id)>0 && opponent.lost()>=BLOCKADE_CELLS && opponent.capitalLost()
                && opponent.lostCenters()>=2 && own(id).capital()!=null && !own(id).capitalLost();
    }
    public boolean qualifies(UUID id) {
        if (!first.id().equals(id) && !second.id().equals(id)) return false;
        var opponent=enemy(id);
        return opponent.lost()>=MIN_CELLS && (lead(id)>=opponent.threshold() || blockade(id));
    }
    public boolean active() { return issuer!=null; }
    public boolean canIssue(UUID side,WarView.Phase phase,UUID turn) {
        return !active() && qualifies(side) && (phase==WarView.Phase.READY
                || phase==WarView.Phase.ATTACK && enemy(side).id().equals(turn));
    }
    public long remaining() { return DURATION-elapsed; }
    WarDominance issue(UUID state) { return new WarDominance(first,second,state,0); }
    WarDominance advance(long dt) { return new WarDominance(first,second,issuer,Math.min(DURATION,elapsed+dt)); }

    public static int points(WarView.Kind kind,boolean capital) {
        return switch (kind) { case STATE -> 2; case ESTATE -> 4; case CITY -> capital?10:6; };
    }

    // Fix the seats at mobilization. Changing the political capital cannot move a war objective.
    private static Side measure(StateLand land,WarFront front,List<WarView.Cell> cells,UUID id,Side initial) {
        var centers=new HashSet<CityPlot>();
        CityPlot capital=null;
        if (initial==null) {
            var country=land.wars().nation(id);
            for (var cityId:country.cities) {
                var city=land.cities().getCity(cityId);
                if (city==null) continue;
                var plot=city.getPylonPlot();
                var title=front.title(plot);
                if (title==null || !cityId.equals(title.city()) || title.kind()!=WarView.Kind.CITY) continue;
                centers.add(plot);
                if (cityId.equals(country.capital)) capital=plot;
            }
        } else {
            centers.addAll(initial.centers());
            capital=initial.capital();
        }
        int size=0,lost=0,value=0,fallen=0;
        boolean occupied=false;
        for (var cell:cells) if (cell.owner().equals(id)) {
            size++;
            if (id.equals(cell.controller())) continue;
            lost++;
            boolean seat=cell.plot().equals(capital);
            occupied|=seat;
            if (centers.contains(cell.plot())) fallen++;
            value+=points(cell.kind(),seat);
        }
        return new Side(id,size,capital,centers,lost,value,fallen,occupied);
    }

    static WarDominance measure(StateLand land,WarFront front,UUID a,UUID b,WarDominance old) {
        var cells=front.settlementCells();
        return new WarDominance(measure(land,front,cells,a,old==null?null:old.first),
                measure(land,front,cells,b,old==null?null:old.second),
                old==null?null:old.issuer,old==null?0:old.elapsed);
    }

    private static CompoundTag write(Side side) {
        var t=new CompoundTag();
        t.putInt("Size",side.size()); t.putInt("Lost",side.lost()); t.putInt("Points",side.value());
        t.putInt("Fallen",side.lostCenters()); t.putBoolean("Occupied",side.capitalLost());
        var sites=new ListTag();
        for (var plot:side.centers().stream().sorted(Comparator.comparing(CityPlot::dimension)
                .thenComparing(Comparator.naturalOrder())).toList()) {
            var row=new CompoundTag();
            row.putString("Dim",plot.dimension().toString());
            row.putLong("Pos",plot.packedXZ());
            if (plot.equals(side.capital())) row.putBoolean("Capital",true);
            sites.add(row);
        }
        t.put("Sites",sites);
        return t;
    }
    private static Side read(CompoundTag t,UUID id) {
        var sites=new HashSet<CityPlot>();
        CityPlot capital=null;
        for (Tag item:t.getList("Sites",Tag.TAG_COMPOUND)) {
            var row=(CompoundTag)item;
            var plot=WarCodec.unpack(ResourceLocation.parse(row.getString("Dim")),row.getLong("Pos"));
            if (!sites.add(plot)) throw new IllegalArgumentException("Duplicate military objective");
            if (row.getBoolean("Capital")) {
                if (capital!=null) throw new IllegalArgumentException("Duplicate wartime capital");
                capital=plot;
            }
        }
        return new Side(id,t.getInt("Size"),capital,sites,t.getInt("Lost"),t.getInt("Points"),
                t.getInt("Fallen"),t.getBoolean("Occupied"));
    }
    CompoundTag save() {
        var t=new CompoundTag();
        t.put("First",write(first)); t.put("Second",write(second));
        if (active()) t.putUUID("Issuer",issuer);
        t.putLong("Elapsed",elapsed);
        return t;
    }
    static WarDominance load(CompoundTag battle) {
        if (!battle.contains("Dominance")) return null;
        var t=battle.getCompound("Dominance");
        return new WarDominance(read(t.getCompound("First"),battle.getUUID("A")),
                read(t.getCompound("Second"),battle.getUUID("B")),
                t.hasUUID("Issuer")?t.getUUID("Issuer"):null,t.getLong("Elapsed"));
    }
}

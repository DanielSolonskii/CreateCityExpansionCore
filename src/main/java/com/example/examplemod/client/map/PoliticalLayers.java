package com.example.examplemod.client.map;

import com.example.examplemod.network.CityRelationSnapshot;
import com.example.examplemod.network.StateLandSnapshotPayload;
import net.minecraft.network.chat.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Per-atlas display preferences. No effect on the editor's authoritative territory/war overlays. */
public final class PoliticalLayers {
    public boolean names, front, fill, borders, cities, estates, capitals, diplomacy, occupation, candidates, grid;
    public int opacity = 100;
    private List<CityRelationSnapshot> relations;
    private StateLandSnapshotPayload directory;
    private final Set<UUID> partners = new HashSet<>();

    private static final int NAMES=1, FRONT=2, FILL=4, BORDERS=8, CITIES=16, ESTATES=32,
            CAPITALS=64, DIPLOMACY=128, OCCUPATION=256, CANDIDATES=512, GRID=1024;
    private static final int BASE=NAMES | FILL | BORDERS | CITIES | CAPITALS;
    private static final int[] PRESETS={
            BASE | ESTATES | FRONT | OCCUPATION | CANDIDATES | GRID,
            BASE | DIPLOMACY | OCCUPATION,
            BASE | FRONT | OCCUPATION | CANDIDATES | GRID,
            BORDERS | NAMES | CITIES | ESTATES | GRID
    };

    public PoliticalLayers() { preset(0); }

    public int mask() {
        return (names?NAMES:0) | (front?FRONT:0) | (fill?FILL:0) | (borders?BORDERS:0)
                | (cities?CITIES:0) | (estates?ESTATES:0) | (capitals?CAPITALS:0) | (diplomacy?DIPLOMACY:0)
                | (occupation?OCCUPATION:0) | (candidates?CANDIDATES:0) | (grid?GRID:0) | (opacity << 16);
    }

    public void restore(int mask) {
        names=(mask & NAMES)!=0;
        front=(mask & FRONT)!=0;
        fill=(mask & FILL)!=0;
        borders=(mask & BORDERS)!=0;
        cities=(mask & CITIES)!=0;
        estates=(mask & ESTATES)!=0;
        capitals=(mask & CAPITALS)!=0;
        diplomacy=(mask & DIPLOMACY)!=0;
        occupation=(mask & OCCUPATION)!=0;
        candidates=(mask & CANDIDATES)!=0;
        grid=(mask & GRID)!=0;
        opacity=Math.min(100,mask >>> 16);
    }

    public void preset(int index) {
        if (index>=0 && index<PRESETS.length) restore(PRESETS[index] | (100 << 16));
    }

    public int preset() {
        int flags=mask() & 0xffff;
        for (int i=0; i<PRESETS.length; i++) if (flags==PRESETS[i]) return i;
        return PRESETS.length;
    }

    /** A city partnership is not a military alliance. Highlight countries with a confirmed partner. */
    public void relations(List<CityRelationSnapshot> values, StateLandSnapshotPayload snapshot) {
        if (directory==snapshot && relations==values) return;
        directory=snapshot;
        relations=values;
        partners.clear();
        if (snapshot==null || values.isEmpty()) return;
        Set<UUID> cities=new HashSet<>();
        for (var entry:values) if (entry.status()==CityRelationSnapshot.Status.PARTNER) cities.add(entry.cityId());
        for (var area:snapshot.cities()) if (area.stateId()!=null && cities.contains(area.cityId())) partners.add(area.stateId());
    }

    private enum Relation {
        OWN(0x578eda), ENEMY(0xe56451), PARTNER(0x5ac572), NEUTRAL(0xe2bb5b), INDEPENDENT(0x98989b);
        final int color;
        Relation(int color) { this.color=color; }
    }

    private Relation classify(UUID country, StateLandLayer land) {
        if (country==null) return Relation.INDEPENDENT;
        var snapshot=land.snapshot();
        if (snapshot!=null && country.equals(snapshot.ownState())) return Relation.OWN;
        var war=land.front().mine();
        if (war!=null && war.involves(country)) return Relation.ENEMY;
        if (directory==snapshot && partners.contains(country)) return Relation.PARTNER;
        return Relation.NEUTRAL;
    }

    public Component relation(UUID country, StateLandLayer land) {
        return Component.translatable("gui.createcityexpansioncore.atlas.relation."
                +classify(country,land).name().toLowerCase(java.util.Locale.ROOT));
    }

    public int ink(UUID country,int normal,StateLandLayer land) {
        if (diplomacy) return classify(country,land).color;
        return front ? land.front().countryInk(country,normal) : normal;
    }
}

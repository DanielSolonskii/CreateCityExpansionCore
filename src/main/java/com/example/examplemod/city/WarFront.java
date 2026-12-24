package com.example.examplemod.city;

import com.example.examplemod.alliance.AllianceBook;
import com.example.examplemod.city.WarView.Cell;
import com.example.examplemod.city.WarView.Kind;
import net.minecraft.resources.ResourceLocation;

import java.util.*;

/** Legal titles are read from the claim indexes. Only differences in military control are persisted. */
final class WarFront {
    record Title(UUID state, UUID city, UUID estate) {
        Kind kind() { return city == null ? Kind.STATE : estate == null ? Kind.CITY : Kind.ESTATE; }
    }

    static Map<CityPlot,Title> titles(StateLand land, WarParty nation) {
        Map<CityPlot,Title> tiles = new LinkedHashMap<>();
        var mark = new Title(nation.id, null, null);
        if(!nation.municipal)for (CityPlot cell : land.marks(nation.id)) tiles.put(cell, mark);
        for (UUID id : nation.cities) {
            var city = land.cities().getCity(id);
            if (city == null || land.wars().neutral(id)) continue;
            var core = new Title(nation.id,id,null);
            for (var plot : city.getClaimedPlots()) tiles.put(plot,core);
            for (var estate : land.cities().estates().list(id)) {
                var outpost = new Title(nation.id,id,estate.id());
                for (var plot : estate.plots()) tiles.put(plot,outpost);
            }
        }
        return tiles;
    }

    private final UUID a,b;
    private final Map<CityPlot,Title> tiles;
    private final Set<CityPlot> taken;
    private final Set<CityPlot> open = new HashSet<>();
    private final Map<ResourceLocation,List<Cell>> layers = new HashMap<>();
    private int first;

    WarFront(StateLand land, UUID a, UUID b, Set<CityPlot> taken) {
        this.a=a;
        this.b=b;
        this.taken=taken;
        tiles=titles(land,land.wars().nation(a));
        tiles.putAll(titles(land,land.wars().nation(b)));
        rebuild();
    }

    boolean complete() { return tiles.keySet().containsAll(taken); }
    int count(UUID side) { return a.equals(side) ? first : tiles.size()-first; }
    List<Cell> cells(ResourceLocation dim) { return layers.getOrDefault(dim,List.of()); }
    List<Cell> settlementCells() {
        return layers.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .flatMap(entry->entry.getValue().stream()).toList();
    }
    Title title(CityPlot plot) { return tiles.get(plot); }
    UUID controller(CityPlot plot) {
        var title=tiles.get(plot);
        if (title==null) return null;
        return taken.contains(plot) ? (a.equals(title.state()) ? b : a) : title.state();
    }
    boolean target(UUID attacker,CityPlot plot) {
        return open.contains(plot) && !attacker.equals(controller(plot));
    }
    void capture(CityPlot plot) {
        if (!taken.add(plot)) taken.remove(plot);
        rebuild();
    }

    // Only recalculate on a transfer. For a detached holding with no common front,
    // start at its perimeter. Its interior still has to be reached one tile at a time.
    private void rebuild() {
        first=0;
        open.clear();
        layers.clear();
        Set<CityPlot> unseen=new HashSet<>(tiles.keySet());
        var queue=new ArrayDeque<CityPlot>();
        for (var start:tiles.keySet()) {
            UUID side=controller(start);
            if (a.equals(side)) first++;
            if (!unseen.remove(start)) continue;
            queue.add(start);
            var coast=new ArrayList<CityPlot>();
            boolean border=false;
            while (!queue.isEmpty()) {
                var plot=queue.remove();
                boolean outside=false;
                for (var next:plot.neighbours()) {
                    UUID other=controller(next);
                    if (other==null) outside=true;
                    else if (!side.equals(other)) {
                        open.add(plot);
                        border=true;
                    } else if (unseen.remove(next)) queue.add(next);
                }
                if (outside) coast.add(plot);
            }
            if (!border) open.addAll(coast);
        }
        tiles.forEach((plot,title)-> layers.computeIfAbsent(plot.dimension(),key->new ArrayList<>())
                .add(new Cell(plot,title.state(),controller(plot),title.kind(),open.contains(plot))));
        layers.replaceAll((dim,rows)->rows.stream().sorted(Comparator.comparing(Cell::plot)).toList());
    }
}

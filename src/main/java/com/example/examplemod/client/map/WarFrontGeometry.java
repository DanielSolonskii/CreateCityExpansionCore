package com.example.examplemod.client.map;

import com.example.examplemod.city.CityPlot;
import com.example.examplemod.city.WarView.Cell;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Visible contact lines follow military control. Only the server knows which enclaves may be entered. */
public record WarFrontGeometry(Map<CityPlot,Cell> cells, Set<CityPlot> first, Set<CityPlot> second, List<Edge> edges) {
    public static final WarFrontGeometry EMPTY = new WarFrontGeometry(Map.of(),Set.of(),Set.of(),List.of());

    public record Edge(boolean vertical, int fixed, int start) {}

    static WarFrontGeometry between(ResourceLocation dimension,UUID first,UUID second,List<Cell> state) {
        var cells = new HashMap<CityPlot,Cell>();
        var a = new LinkedHashSet<CityPlot>();
        var b = new LinkedHashSet<CityPlot>();
        var edges = new ArrayList<Edge>();
        for (Cell entry : state) {
            if (!dimension.equals(entry.plot().dimension())) continue;
            cells.put(entry.plot(),entry);
            if (entry.eligible()) {
                if (first.equals(entry.controller())) a.add(entry.plot());
                if (second.equals(entry.controller())) b.add(entry.plot());
            }
        }
        if (cells.isEmpty()) return EMPTY;
        for (Cell entry : cells.values()) {
            if (!first.equals(entry.controller())) continue;
            CityPlot cell=entry.plot();
            for (CityPlot neighbour : cell.neighbours()) {
                Cell adjacent=cells.get(neighbour);
                if (adjacent==null || !second.equals(adjacent.controller())) continue;
                if (cell.plotX()!=neighbour.plotX())
                    edges.add(new Edge(true,Math.max(cell.minX(),neighbour.minX()),cell.minZ()));
                else
                    edges.add(new Edge(false,Math.max(cell.minZ(),neighbour.minZ()),cell.minX()));
            }
        }
        return new WarFrontGeometry(Map.copyOf(cells),Set.copyOf(a),Set.copyOf(b),List.copyOf(edges));
    }

    /** The last pixel belongs to the authoritative change of control, strictly after three minutes. */
    public static int filled(long heldMillis, int width) {
        return (int)(Math.clamp(heldMillis,0L,180_001L)*Math.max(0,width)/180_001L);
    }

    public static String held(long millis) {
        long seconds=Math.clamp(millis,0L,180_000L)/1000;
        return (seconds/60)+":"+(seconds%60<10?"0":"")+seconds%60;
    }

    public static int seconds(long deadline, long now) {
        return deadline<=now ? 0 : (int)Math.min(3600,(deadline-now+999)/1000);
    }
}

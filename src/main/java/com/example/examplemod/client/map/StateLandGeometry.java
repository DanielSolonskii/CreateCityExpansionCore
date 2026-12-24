package com.example.examplemod.client.map;

import com.example.examplemod.city.CityPlot;
import com.example.examplemod.city.StateLand;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Dimension-local, half-open world coordinates. No private claim or purchase state. */
public final class StateLandGeometry {
    private StateLandGeometry() {}

    public record Bounds(int left, int top, int right, int bottom) {}
    record Side(boolean vertical, int fixed, int from, int to, boolean positive) {}
    record Shape(Bounds bounds, List<Bounds> rows, List<Side> sides) {}

    /** Refuse an oversized drag before allocating, including drags across the entire world. */
    public static List<CityPlot> rectangle(CityPlot a, CityPlot b) {
        return rectangle(a,b,Set.of());
    }

    /** Existing national territory is transparent to a drag and never sent as a new claim. */
    public static List<CityPlot> rectangle(CityPlot a, CityPlot b, Set<CityPlot> skip) {
        if (a == null || b == null || !a.isValid() || !b.isValid() || !a.dimension().equals(b.dimension()))
            return List.of();
        int x0 = Math.min(a.plotX(), b.plotX()), x1 = Math.max(a.plotX(), b.plotX());
        int z0 = Math.min(a.plotZ(), b.plotZ()), z1 = Math.max(a.plotZ(), b.plotZ());
        long count = (x1 - x0 + 1L) * (z1 - z0 + 1L);
        if (count > StateLand.LIMIT + (long)skip.size()) return List.of();
        List<CityPlot> result = new ArrayList<>((int)Math.min(count,StateLand.LIMIT));
        for (int z = z0; z <= z1; z++)
            for (int x = x0; x <= x1; x++) {
                var cell=new CityPlot(a.dimension(),x,z);
                if (skip.contains(cell)) continue;
                if (result.size()==StateLand.LIMIT) return List.of();
                result.add(cell);
            }
        return List.copyOf(result);
    }

    /** Merge rows and borders once per snapshot. A 15 × 20 state costs 20 fills and four sides. */
    static Shape shape(List<CityPlot> plots) {
        if (plots.isEmpty()) throw new IllegalArgumentException("Empty state has no geometry");
        Set<CityPlot> cells = new HashSet<>(plots);
        var first = plots.getFirst();
        int left = first.minX(), right = first.maxX() + 1, top = first.minZ(), bottom = first.maxZ() + 1;
        List<Bounds> rows = new ArrayList<>();
        for (var p : cells) {
            left = Math.min(left,p.minX());
            right = Math.max(right,p.maxX()+1);
            top = Math.min(top,p.minZ());
            bottom = Math.max(bottom,p.maxZ()+1);
            if (cells.contains(p.offset(-1,0))) continue;
            CityPlot last = p;
            while (cells.contains(last.offset(1,0))) last = last.offset(1,0);
            rows.add(new Bounds(p.minX(),p.minZ(),last.maxX()+1,p.maxZ()+1));
        }
        List<Side> raw = new ArrayList<>();
        for (var e : TerritoryPresentation.boundary(cells)) {
            boolean positive = cells.contains(CityPlot.at(first.dimension(),e.x1(),e.z1()));
            raw.add(e.x1()==e.x2() ? new Side(true,e.x1(),e.z1(),e.z2(),positive)
                    : new Side(false,e.z1(),e.x1(),e.x2(),positive));
        }
        raw.sort(Comparator.comparing(Side::vertical).thenComparingInt(Side::fixed)
                .thenComparing(Side::positive).thenComparingInt(Side::from));
        List<Side> sides = new ArrayList<>();
        for (var side : raw) {
            if (!sides.isEmpty()) {
                var previous = sides.getLast();
                if (previous.vertical == side.vertical && previous.fixed == side.fixed
                        && previous.positive == side.positive && previous.to == side.from) {
                    sides.set(sides.size()-1,new Side(side.vertical,side.fixed,previous.from,side.to,side.positive));
                    continue;
                }
            }
            sides.add(side);
        }
        return new Shape(new Bounds(left,top,right,bottom),List.copyOf(rows),List.copyOf(sides));
    }
}

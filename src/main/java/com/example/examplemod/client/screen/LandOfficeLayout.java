package com.example.examplemod.client.screen;

import com.example.examplemod.city.CityClaims;
import com.example.examplemod.city.CityPlot;

import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Local Community coordinates for the drawing, widget bounds and land selection. */
record LandOfficeLayout(CommunityV2Layout frame, boolean tabs) {
    private static final int[] TAB_WIDTHS = {74, 78, 80, 85, 69, 87, 87};

    static LandOfficeLayout calculate(int screenWidth, int screenHeight) {
        return new LandOfficeLayout(CommunityV2Layout.calculate(screenWidth, screenHeight, null), false);
    }
    LandOfficeLayout withTabs() { return new LandOfficeLayout(frame, true); }
    int tabWidth(int index) { return TAB_WIDTHS[index]; }
    int tabX(int index) {
        int x = left();
        for (int i = 0; i < index; i++) x += tabWidth(i) + 6;
        return x;
    }
    int left() { return 12; }
    int right() { return CommunityV2Layout.WIDTH - 12; }
    int bodyTop() { return tabs ? 98 : 68; }
    int footer() { return frame.height() - 34; }
    int statusY() { return footer() - 33; }
    int bodyBottom() { return statusY() - 7; }
    int bodyHeight() { return bodyBottom() - bodyTop(); }
    int sideX() { return 300; }
    int sideWidth() { return right() - sideX(); }
    int mapWidth() { return sideX() - left() - 10; }
    int rowHeight() { return 46; }
    int visibleRows() { return (bodyHeight() - 28) / rowHeight(); }
    int deskRows() { return (bodyHeight() - 74) / 34; }
    int holdingRows() { return (bodyHeight() - 32) / 60; }
    int panelRows() { return (bodyHeight() - 38) / 36; }

    int fitCells() { return Math.min(103, (Math.min(mapWidth() - 16, bodyHeight() - 64) - 1) | 1); }
    int cellSize(int count) { return Math.max(1, Math.min(mapWidth() - 16, bodyHeight() - 64) / count); }
    int gridX(int count) { return left() + (mapWidth() - count * cellSize(count)) / 2; }
    int gridY(int count) { return bodyTop() + 24 + (bodyHeight() - 64 - count * cellSize(count)) / 2; }

    CityPlot plotAt(CityPlot center, int count, double mx, double my) {
        int size = cellSize(count);
        int column = (int) Math.floor((mx - gridX(count)) / size);
        int row = (int) Math.floor((my - gridY(count)) / size);
        if (column < 0 || column >= count || row < 0 || row >= count) return null;
        return center.offset(column - count / 2, row - count / 2);
    }

    /** One drag is one undo step. Never silently omit a blocked plot from the user's rectangle. */
    static List<CityPlot> selectRectangle(List<CityPlot> current, CityPlot start, CityPlot end) {
        if (start.equals(end) && current.contains(start)) return current.stream().filter(p -> !p.equals(start)).toList();
        Set<CityPlot> next = new LinkedHashSet<>(current);
        for (int z = Math.min(start.plotZ(), end.plotZ()); z <= Math.max(start.plotZ(), end.plotZ()); z++) {
            for (int x = Math.min(start.plotX(), end.plotX()); x <= Math.max(start.plotX(), end.plotX()); x++) {
                next.add(new CityPlot(start.dimension(), x, z));
            }
        }
        return List.copyOf(next);
    }

    static Set<CityPlot> futureArea(Set<CityPlot> area, Set<CityPlot> selected, boolean release) {
        if (selected.isEmpty()) return area;
        var after = new HashSet<>(area);
        if (release) after.removeAll(selected);
        else after.addAll(selected);
        return Set.copyOf(after);
    }

    static Set<CityPlot> frontier(Set<CityPlot> area, Set<CityPlot> blocked) {
        var result = new HashSet<CityPlot>();
        for (var plot : area) for (var next : plot.neighbours()) {
            if (next.isValid() && !area.contains(next) && !blocked.contains(next)) result.add(next);
        }
        return result;
    }

    static String selectionProblem(CityPlot office, Collection<CityPlot> area, Set<CityPlot> blocked,
                                   List<CityPlot> choice, boolean release, int freeSlots) {
        if (choice.isEmpty()) return "";
        var after = new HashSet<>(area);
        if (release) {
            if (choice.size() != 1 || !after.remove(choice.getFirst())) return "Выберите один свой участок.";
            if (choice.contains(office)) return "Нельзя освободить участок администрации.";
            if (after.containsAll(choice.getFirst().neighbours())) return "Выберите участок на границе.";
        } else {
            for (var plot : choice) {
                if (blocked.contains(plot)) return "Участок занят или выходит за границу мира.";
                if (!after.add(plot)) return "Этот участок уже входит во владение.";
            }
            if (choice.size() > freeSlots || choice.size() > 100) return "Превышен лимит участков.";
        }
        if (!CityClaims.isConnected(office, after)) return release
                ? "Без этого участка владение распадётся." : "Соедините участки по сторонам с владением.";
        return "";
    }
}

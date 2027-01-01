package com.example.examplemod.onboarding;

import com.example.examplemod.city.CityPlot;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A suggestion based on what the player has now. Reading a tip never advances this plan. */
public record FoundingPlan(int iron, int dust, int quartz, int sheets, int rose,
                           boolean carried, boolean placed, boolean member) {
    public enum Stage { START, MATERIALS, RECIPE, LAND, CITY }
    public static final List<String> PATTERN = List.of("IRI", "IQI", "IRI");
    public static final Map<Character, String> INGREDIENTS = Map.of(
            'I', "create:iron_sheet", 'R', "minecraft:redstone", 'Q', "create:rose_quartz");

    public int ironNeeded() { return Math.max(0, 6 - sheets); }
    public int dustNeeded() { return rose > 0 ? 2 : 10; }
    public int quartzNeeded() { return rose > 0 ? 0 : 1; }
    public boolean ready() { return sheets >= 6 && dust >= 2 && rose >= 1; }

    public Stage stage() {
        if (member || placed) return Stage.CITY;
        if (carried) return Stage.LAND;
        if (sheets > 0 || rose > 0) return Stage.RECIPE;
        if (iron > 0 || dust > 0 || quartz > 0) return Stage.MATERIALS;
        return Stage.START;
    }

    /** First block beyond the closest straight edge of this holding in the public snapshot.
     * The next plot can still belong to another city or state. */
    public record Exit(String direction, int blocks, int x, int z) {}

    public static Exit nearestExit(CityPlot here, int x, int z, Set<CityPlot> holding) {
        int east = here.maxX() + 1, west = here.minX() - 1;
        int south = here.maxZ() + 1, north = here.minZ() - 1;
        for (int i = 1; holding.contains(here.offset(i, 0)); i++) east += CityPlot.PLOT_SIZE;
        for (int i = 1; holding.contains(here.offset(-i, 0)); i++) west -= CityPlot.PLOT_SIZE;
        for (int i = 1; holding.contains(here.offset(0, i)); i++) south += CityPlot.PLOT_SIZE;
        for (int i = 1; holding.contains(here.offset(0, -i)); i++) north -= CityPlot.PLOT_SIZE;
        var best = new Exit("east", east - x, east, z);
        if (x - west < best.blocks) best = new Exit("west", x - west, west, z);
        if (south - z < best.blocks) best = new Exit("south", south - z, x, south);
        if (z - north < best.blocks) best = new Exit("north", z - north, x, north);
        return best;
    }
}

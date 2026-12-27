package com.example.examplemod.city;

import com.example.examplemod.alliance.AllianceBook;
import java.util.*;

/** One reservation per city plot. Never copies ownership into city claims or war control. */
public final class OutpostUsers {
    private static final Map<CityManager, Set<CityPlot>> RESERVED =
            Collections.synchronizedMap(new WeakHashMap<>());

    private OutpostUsers() {}

    public static void reserve(CityManager cities, Collection<CityPlot> plots) {
        if (plots.isEmpty()) RESERVED.remove(cities);
        else RESERVED.put(cities, Set.copyOf(plots));
    }

    static boolean reserved(CityManager cities, CityPlot plot) {
        return RESERVED.getOrDefault(cities, Set.of()).contains(plot);
    }

    public static AllianceBook politics(CityManager cities) {
        return cities.stateLand().available() ? cities.stateLand().politics() : null;
    }

    public static boolean peaceful(CityManager cities, City city) {
        return city == null || !cities.stateLand().available() || cities.stateLand().wars().neutral(city.getId());
    }
}

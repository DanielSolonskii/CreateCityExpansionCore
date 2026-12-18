package com.example.examplemod.estate;

import net.neoforged.neoforge.common.ModConfigSpec;

import java.util.List;

/** Server settings govern new allocations only. Lowering a limit never discards saved land. */
public final class EstateLimits {
    static final int MAX_PLOTS = 100;
    private static final ModConfigSpec.ConfigValue<List<Integer>> SLOTS;
    private static final ModConfigSpec.ConfigValue<List<Integer>> LEVELS;
    private static final ModConfigSpec.ConfigValue<List<Integer>> PLOTS;
    private static final ModConfigSpec.ConfigValue<List<Integer>> CITY_PLOTS;
    private static final ModConfigSpec.ConfigValue<List<Integer>> PRODUCTION;
    private static final ModConfigSpec.IntValue BASE_PRICE;
    private static final ModConfigSpec.IntValue PRICE_STEP;
    public static final ModConfigSpec SPEC;

    static {
        var builder = new ModConfigSpec.Builder();
        SLOTS = builder.comment("Maximum estates at city levels I, II, III. Zero disables new estates.")
                .define("estatesByCityLevel", List.of(1, 2, 4), v -> validSteps(v, 3, 0, 100));
        LEVELS = builder.comment("Maximum estate level at city levels I, II, III.")
                .define("maxEstateLevelByCityLevel", List.of(2, 3, 4), v -> validSteps(v, 3, 1, 4));
        PLOTS = builder.comment("Maximum plots at estate levels I, II, III, IV.")
                .define("plotsByEstateLevel", List.of(1, 5, 12, 25), v -> validSteps(v, 4, 1, MAX_PLOTS));
        CITY_PLOTS = builder.comment("City plots required to unlock estate levels II, III, IV as an alternative to mines.")
                .define("cityPlotsForGrowth", List.of(5, 25, 49), v -> validSteps(v, 3, 1, MAX_PLOTS));
        PRODUCTION = builder.comment("Registered city mines required for estate levels II, III, IV as an alternative to city plots.")
                .define("minesForGrowth", List.of(1, 2, 3), v -> validSteps(v, 3, 1, 100));
        BASE_PRICE = builder.comment("Price in CR of the city's first estate plot, including the office.")
                .defineInRange("firstEstatePlotPrice", 250, 1, Integer.MAX_VALUE);
        PRICE_STEP = builder.comment("Extra CR per plot already held across all estates of the city.")
                .defineInRange("estatePlotPriceStep", 50, 1, 1_000_000);
        SPEC = builder.build();
    }

    private EstateLimits() {}

    static boolean validSteps(Object value, int length, int min, int max) {
        if (!(value instanceof List<?> list) || list.size() != length) return false;
        int previous = min;
        for (Object item : list) {
            if (!(item instanceof Integer number) || number < previous || number > max) return false;
            previous = number;
        }
        return true;
    }

    private static int milestone(ModConfigSpec.ConfigValue<List<Integer>> values, int level) {
        return (SPEC.isLoaded() ? values.get() : values.getDefault()).get(level - 1);
    }

    static int slots(int cityLevel) {
        return cityLevel >= 1 && cityLevel <= 3 ? milestone(SLOTS, cityLevel) : 0;
    }

    static int levels(int cityLevel) {
        return cityLevel >= 1 && cityLevel <= 3 ? milestone(LEVELS, cityLevel) : 0;
    }

    static int plots(int level) { return milestone(PLOTS, level); }
    static int cityPlots(int level) { return milestone(CITY_PLOTS, level); }
    static int projects(int level) { return milestone(PRODUCTION, level); }

    static long cost(int owned, int quantity) {
        if (owned < 0 || quantity < 1 || quantity > MAX_PLOTS) throw new IllegalArgumentException("Invalid plot range");
        long base = SPEC.isLoaded() ? BASE_PRICE.get() : BASE_PRICE.getDefault();
        long step = SPEC.isLoaded() ? PRICE_STEP.get() : PRICE_STEP.getDefault();
        // Even at Integer.MAX_VALUE held plots, 100 additions and the maximum step fit in long.
        return quantity * base + step * ((long) owned * quantity + (long) quantity * (quantity - 1) / 2);
    }

    static boolean permits(int cityLevel, int existing, Estate candidate) {
        return existing < slots(cityLevel) && candidate.level() <= levels(cityLevel)
                && candidate.plots().size() <= plots(candidate.level());
    }
}

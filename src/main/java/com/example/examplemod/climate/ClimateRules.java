package com.example.examplemod.climate;

/** Climate distance and power requirements for a station operation. */
public final class ClimateRules {
    static final int DEFAULT_MAX_SECONDS = 24 * 60 * 60;
    private static final int[] CURRENT_AMPS = {20, 30, 45, 65, 90};

    private ClimateRules() {}

    public record Category(int temperature, int humidity) {
        public Category {
            if (temperature < 0 || temperature > 4 || humidity < 0 || humidity > 4) {
                throw new IllegalArgumentException("Climate categories must be between 0 and 4");
            }
        }
    }

    public static Category categorize(float temperature, float downfall) {
        int heat = temperature < 0.15f ? 0 : temperature < 0.4f ? 1
                : temperature < 0.8f ? 2 : temperature < 1.0f ? 3 : 4;
        int moisture = downfall < 0.2f ? 0 : downfall < 0.4f ? 1
                : downfall < 0.6f ? 2 : downfall < 0.8f ? 3 : 4;
        return new Category(heat, moisture);
    }

    public static int distance(Category origin, Category target) {
        return Math.max(Math.abs(origin.temperature - target.temperature),
                Math.abs(origin.humidity - target.humidity));
    }

    public static boolean allowed(Category origin, Category target, int tier) {
        int limit = switch (tier) {
            case 1 -> 1;
            case 2 -> 2;
            case 3 -> 4;
            default -> throw new IllegalArgumentException("Invalid station tier");
        };
        return distance(origin, target) <= limit;
    }

    public static int weight(Category origin, Category target) {
        return 1 + Math.abs(origin.temperature - target.temperature)
                + Math.abs(origin.humidity - target.humidity);
    }

    public static int currentAmps(int maximumDistance) {
        if (maximumDistance < 0 || maximumDistance >= CURRENT_AMPS.length) {
            throw new IllegalArgumentException("Invalid climate distance");
        }
        return CURRENT_AMPS[maximumDistance];
    }

    public static long durationTicks(long totalWeight) {
        return durationTicks(totalWeight, DEFAULT_MAX_SECONDS);
    }

    static long durationTicks(long totalWeight, int maxSeconds) {
        if (totalWeight < 1) throw new IllegalArgumentException("An operation needs at least one plot");
        double minutes = 30 + 15 * Math.log(totalWeight) / Math.log(2);
        return Math.min(Math.round(minutes * 1200), 20L * maxSeconds);
    }
}

package com.example.examplemod.auth;

import java.util.*;
import java.util.regex.Pattern;

/** Per-session counters, owned by the server thread. No position history or player-entered text. */
final class TelemetryWindow {
    // Enum order is the wire format of INTEREST_TIME and PLAYER_ACTIONS.
    enum Interest { BUILDING, ENGINEERING, PRODUCTION, RAIL, ENERGY, TRADE, CITY, LOGISTICS,
        EXPLORATION, MINING, FARMING, SOCIAL, LEARNING, DECOR, OTHER }
    enum Action { BREAK, PLACE, CRAFT, USE, KILL, DEATH, MACHINE, RESOURCE }
    interface Sink { void send(String type, UUID subject, String detail); }
    private static final Pattern ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_.-]+");
    private static final int WINDOW = 300;
    private final UUID session;
    private final Sink sink;
    private final int[] time = new int[4], interests = new int[Interest.values().length], actions = new int[Action.values().length];
    private final Map<String,Integer> mods = new HashMap<>(), content = new HashMap<>();
    private final Map<String,Region> regions = new HashMap<>();
    private final Map<UUID,Integer> cities = new HashMap<>();
    private final EnumSet<Action> reached = EnumSet.noneOf(Action.class);
    private long elapsed, lastInput = -1, lastTopic = -1;
    private Interest topic = Interest.OTHER;
    private int filled;

    TelemetryWindow(UUID session, Sink sink) {
        this.session = session;
        this.sink = sink;
    }

    void signal(Interest interest, long second) {
        lastTopic = lastInput = second;
        topic = interest;
    }

    void action(Action action, Interest interest, String id, long second) {
        if (action != Action.DEATH) signal(interest, second);
        increment(action);
        if (action == Action.PLACE && (interest == Interest.ENGINEERING || interest == Interest.PRODUCTION
                || interest == Interest.ENERGY || interest == Interest.LOGISTICS)) increment(Action.MACHINE);
        if (action == Action.BREAK && interest == Interest.MINING) increment(Action.RESOURCE);
        if (id == null || id.length() > 256 || !ID.matcher(id).matches()) return;
        String namespace = id.substring(0, id.indexOf(':'));
        if (namespace.length() <= 48) add(mods, namespace, 1, 32);
        if (id.length() <= 58) add(content, id, 1, 64);
    }

    private void increment(Action action) {
        int i = action.ordinal();
        if (actions[i] < 99999) actions[i]++;
        if (action != Action.BREAK && action != Action.USE && reached.add(action))
            sink.send("MILESTONE", session, action.name());
    }

    private static <K> void add(Map<K,Integer> counts, K key, int amount, int limit) {
        if (counts.size() < limit || counts.containsKey(key))
            counts.merge(key, amount, (a, b) -> Math.min(99999, a + b));
    }

    private static final class Region {
        final int[] seconds = new int[Interest.values().length];
        int active, placed, deaths;

        String detail() {
            Interest dominant = Interest.OTHER;
            int peak = 0;
            for (Interest interest : Interest.values()) {
                int n = seconds[interest.ordinal()];
                if (n > peak) {
                    dominant = interest;
                    peak = n;
                } else if (n == peak) dominant = Interest.OTHER;
            }
            return active + ":" + dominant.name().toLowerCase(Locale.ROOT) + ":" + placed + ":" + deaths;
        }
    }

    private Region area(String key) {
        if (key == null) return null;
        if (regions.size() >= 64) return regions.get(key);
        return regions.computeIfAbsent(key, ignored -> new Region());
    }

    void regionAction(String key, Action action) {
        Region area = area(key);
        if (area == null) return;
        if (action == Action.PLACE && area.placed < 99999) area.placed++;
        if (action == Action.DEATH && area.deaths < 99999) area.deaths++;
    }

    /** Samples describe the preceding interval. A missed sample never creates active time. */
    void sample(long second, boolean known, boolean input, boolean walking, boolean riding, String region, UUID city) {
        if (second <= elapsed) return;
        long gap = second - elapsed;
        if (known && gap <= 10 && (input || walking)) lastInput = second;
        // Classify at the midpoint so a sample ending at 30s still counts the interval before 30s.
        long midpoint = elapsed + gap / 2;
        int kind = !known || gap > 10 ? 3
            : lastInput >= 0 && midpoint - lastInput < 30 ? 0
            : riding || midpoint - Math.max(0, lastInput) < 120 ? 2 : 1;
        Interest interest = lastTopic >= 0 && midpoint - lastTopic < 30 ? topic
            : walking ? Interest.EXPLORATION : Interest.OTHER;
        // Bound catch-up after a suspended JVM. Session duration is authoritative for uncovered time.
        int remaining = (int)Math.min(gap, WINDOW * 2);
        while (remaining > 0) {
            int amount = Math.min(remaining, WINDOW - filled);
            time[kind] += amount;
            if (kind == 0) {
                interests[interest.ordinal()] += amount;
                Region area = area(region);
                if (area != null) {
                    area.active += amount;
                    area.seconds[interest.ordinal()] += amount;
                }
                if (city != null) add(cities, city, amount, 60);
            }
            filled += amount;
            remaining -= amount;
            if (filled == WINDOW) flush();
        }
        elapsed = second;
    }

    void flush() {
        if (filled > 0) {
            sink.send("ACTIVITY_WINDOW", session, fields(time));
            sink.send("INTEREST_TIME", session, fields(interests));
        }
        if (filled > 0 || Arrays.stream(actions).anyMatch(n -> n != 0))
            sink.send("PLAYER_ACTIONS", session, fields(actions));
        top(mods, 4, (key,count) -> sink.send("MOD_USAGE", session, key + ":" + count));
        top(content, 3, (key,count) -> sink.send("CONTENT_USAGE", session, key + ":" + count));
        regions.entrySet().stream().sorted(Comparator
            .<Map.Entry<String,Region>>comparingInt(e -> e.getValue().active)
            .thenComparingInt(e -> e.getValue().placed + e.getValue().deaths).reversed()
            .thenComparing(Map.Entry.comparingByKey())).limit(3)
            .forEach(e -> sink.send("REGION_TIME", session, e.getKey() + ":" + e.getValue().detail()));
        regions.clear();
        top(cities, 3, (key,count) -> sink.send("CITY_TIME", key, count.toString()));
        Arrays.fill(time, 0);
        Arrays.fill(interests, 0);
        Arrays.fill(actions, 0);
        filled = 0;
    }

    private static <K extends Comparable<? super K>> void top(Map<K,Integer> counts, int limit,
                                                               java.util.function.BiConsumer<K,Integer> sink) {
        counts.entrySet().stream().sorted(Map.Entry.<K,Integer>comparingByValue().reversed()
            .thenComparing(Map.Entry.comparingByKey())).limit(limit).forEach(e -> sink.accept(e.getKey(), e.getValue()));
        counts.clear();
    }

    static String fields(int... values) {
        StringJoiner joined = new StringJoiner(":");
        for (int n : values) joined.add(Integer.toString(n));
        return joined.toString();
    }

    static String trade(int quantity, long total, String registryId) {
        String values = quantity + ":" + total + ":";
        String id = registryId != null && values.length() + registryId.length() <= 59 && ID.matcher(registryId).matches()
            ? registryId : "other:unknown";
        return values + id;
    }

    static String region(String dimension, int x, int z) {
        int cellX = Math.floorDiv(x, 128), cellZ = Math.floorDiv(z, 128);
        if (Math.abs(cellX) > 999999 || Math.abs(cellZ) > 999999) return null;
        return dimension + ":" + cellX + ":" + cellZ;
    }
}

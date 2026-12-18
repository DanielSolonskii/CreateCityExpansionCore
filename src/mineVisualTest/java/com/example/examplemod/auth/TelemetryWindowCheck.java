package com.example.examplemod.auth;

import com.example.examplemod.cargo.center.OwnerRef;
import com.example.examplemod.economy.EconomyManager;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static com.example.examplemod.auth.TelemetryWindow.Action;
import static com.example.examplemod.auth.TelemetryWindow.Interest;

final class TelemetryWindowCheck {
    private record Row(String type, UUID subject, String detail) {}
    private static void require(boolean valid, String reason) {
        if (!valid) throw new AssertionError(reason);
    }
    private static List<String> details(List<Row> rows, String type) {
        return rows.stream().filter(r -> r.type.equals(type)).map(Row::detail).toList();
    }
    private static int sum(String values) {
        return Arrays.stream(values.split(":")).mapToInt(Integer::parseInt).sum();
    }

    static void run() {
        burst();
        economy();
        entityCount();
        var session = UUID.randomUUID();
        var city = UUID.randomUUID();
        List<Row> rows = new ArrayList<>();
        var window = new TelemetryWindow(session, (type, subject, detail) -> {
            require(detail.matches("[A-Za-z0-9_.:-]{1,64}"), "invalid batch detail: " + type);
            require((type.equals("CITY_TIME") ? city : session).equals(subject), "wrong owner");
            rows.add(new Row(type, subject, detail));
        });
        String region = TelemetryWindow.region("overworld", -1, -129);
        require("overworld:-1:-2".equals(region), "negative chunks must floor");
        window.action(Action.PLACE, Interest.ENGINEERING, "create:shaft", 0);
        window.action(Action.PLACE, Interest.ENGINEERING, "create:shaft", 0);
        window.regionAction(region, Action.PLACE);
        window.regionAction(region, Action.PLACE);
        window.regionAction("nether:-2:0", Action.DEATH);
        for (int i = 5; i <= 300; i += 5) window.sample(i, true, false, false, false, region, city);
        require(details(rows, "ACTIVITY_WINDOW").equals(List.of("30:180:90:0")), "active, AFK and passive must partition time");
        require(details(rows, "INTEREST_TIME").equals(List.of("0:30:0:0:0:0:0:0:0:0:0:0:0:0:0")), "engineering attribution");
        require(details(rows, "PLAYER_ACTIONS").equals(List.of("0:2:0:0:0:0:2:0")), "placed machine counters");
        require(details(rows, "MILESTONE").equals(List.of("PLACE","MACHINE")), "only first occurrence per session");
        require(details(rows, "MOD_USAGE").equals(List.of("create:2")), "namespace count");
        require(details(rows, "CONTENT_USAGE").equals(List.of("create:shaft:2")), "content count");
        require(details(rows, "REGION_TIME").equals(List.of(region + ":30:engineering:2:0", "nether:-2:0:0:other:0:1")),
            "action locations and dominant interest without movement history");
        require(details(rows, "CITY_TIME").equals(List.of("30")), "active city seconds");
        rows.clear();
        window.sample(305, true, false, false, true, region, city);
        window.sample(320, true, true, false, false, region, city);
        window.sample(323, false, false, false, false, region, city);
        window.sample(326, true, false, true, false, region, city);
        window.flush();
        window.flush();
        require(details(rows, "ACTIVITY_WINDOW").equals(List.of("3:0:5:18")), "partial, riding, missing, repeated flush");
        require(sum(details(rows, "INTEREST_TIME").getFirst()) == 3, "active seconds exactly once");
        require(details(rows, "REGION_TIME").equals(List.of(region + ":3:exploration:0:0")), "region counters reset");
        rows.clear();
        for (int i = 0; i < 100005; i++) window.action(Action.USE, Interest.LEARNING, "minecraft:lectern", 327);
        window.action(Action.CRAFT, Interest.OTHER, "untrusted:sub/path", 327);
        for (int i = 0; i < 400; i++) window.action(Action.PLACE, Interest.BUILDING, "mod" + i + ":block", 328);
        window.sample(331, true, false, false, false, region, null);
        window.flush();
        require(details(rows, "PLAYER_ACTIONS").equals(List.of("0:400:1:99999:0:0:0:0")), "bounded action counters");
        require(details(rows, "MILESTONE").equals(List.of("CRAFT")), "no duplicate after rotation");
        require(details(rows, "MOD_USAGE").size() == 4 && details(rows, "CONTENT_USAGE").size() == 3, "bounded cardinality");
        require(details(rows, "CONTENT_USAGE").getFirst().equals("minecraft:lectern:99999"), "most used first");
        rows.clear();
        window.sample(1000000, true, false, false, false, region, null);
        require(details(rows, "ACTIVITY_WINDOW").equals(List.of("0:0:0:300","0:0:0:300")), "bounded JVM resume");
        String trade = TelemetryWindow.trade(Integer.MAX_VALUE, Long.MAX_VALUE, "mod:" + "a".repeat(90));
        require(trade.endsWith("other:unknown") && ("SELL:" + trade).length() <= 64, "trade limits");
        require(TelemetryWindow.trade(5, 37, "mod:path/a").equals("5:37:other:unknown"), "trade rejects slashes");
        require(TelemetryWindow.trade(5, 37, "create:shaft").equals("5:37:create:shaft"), "trade total and registry");
        require(GameplayTelemetry.category("create", "mechanical_press", Action.PLACE) == Interest.PRODUCTION, "production");
        require(GameplayTelemetry.category("minecraft", "iron_ore", Action.BREAK) == Interest.MINING, "mining");
        int[] sorted = java.util.stream.IntStream.rangeClosed(1,100).toArray();
        for (int percentile : new int[]{50,95,99}) require(ServerHealth.percentile(sorted, 100, percentile) == percentile, "percentile");
        require(TelemetryWindow.fields(9999,99999,99999,99999,99999999,100,9999999,9999999,100000).length() <= 64, "perf limit");
        var health = new ServerHealth();
        health.chunkGenerated();
        health.chunkGenerated();
        require(health.loadDetail(7, 4, 1.5, 3.49).equals("7:4:-1:-1:2:2:3:-1:-1"), "load order and packet rates");
        require(health.loadDetail(-1, -1, -1, Double.NaN).equals("-1:-1:-1:-1:0:-1:-1:-1:-1"),
            "generation reset and unavailable counters");
        for (int i = 0; i < 1000001; i++) health.chunkGenerated();
        String load = health.loadDetail(Integer.MAX_VALUE, Integer.MAX_VALUE, Double.MAX_VALUE, 1000000);
        require(load.equals("999999:999999:-1:-1:999999:999999:999999:-1:-1") && load.length() <= 64,
            "load bounded at six digits");
        require(ServerTelemetryBridge.reserve("SERVER_LOAD") == 512, "load preserves session slots");
        System.out.println("PASS server activity, interests, bounded windows, milestones, market and health encoding");
    }

    private static void economy() {
        var economy = new EconomyManager();
        for (int n = 1; n <= 19; n++) economy.accounts().credit(OwnerRef.player(UUID.randomUUID()), n);
        require(economy.telemetryTotals().orElseThrow().distribution().get().isEmpty(), "small wallet cohort");
        economy.accounts().credit(OwnerRef.player(UUID.randomUUID()), 20);
        economy.accounts().credit(new OwnerRef(OwnerRef.Kind.CITY, UUID.randomUUID()), 500);
        economy.accounts().credit(new OwnerRef(OwnerRef.Kind.COMPANY, UUID.randomUUID()), 150);
        var captured = economy.telemetryTotals().orElseThrow();
        economy.accounts().credit(OwnerRef.player(UUID.randomUUID()), 21);
        require(captured.walletTotal() == 210 && captured.treasuryTotal() == 500 && captured.companyTotal() == 150,
            "separate account totals");
        require(captured.distribution().get().orElseThrow().equals(new EconomyManager.Wealth(20, 10, 10, 1857)),
            "even wallet median, detached from subsequent account activity");
        require(economy.telemetryTotals().orElseThrow().distribution().get().orElseThrow()
            .equals(new EconomyManager.Wealth(21, 11, 11, 2597)), "odd wallet median and top decile rounding");
        var large = new EconomyManager();
        for (int n = 0; n < 20; n++) large.accounts().credit(OwnerRef.player(UUID.randomUUID()), Long.MAX_VALUE / 20);
        require(large.telemetryTotals().orElseThrow().distribution().get().orElseThrow().topDecileBps() == 1000,
            "top share must not overflow at large balances");
    }

    private static void entityCount() {
        var sized = new java.util.AbstractList<Integer>() {
            public int size() { return 40000; }
            public Integer get(int i) { throw new AssertionError("sized collection should never be walked"); }
        };
        require(ServerHealth.loadedCount(sized, 100000) == 40000, "exact loaded entity count");
        require(ServerHealth.loadedCount(sized, 100) == 100, "entity count capped");
        Iterable<Integer> unsized = () -> List.of(1, 2, 3, 4).iterator();
        require(ServerHealth.loadedCount(unsized, 3) == 3, "bounded fallback for custom entity lookup");
    }

    private static void burst() {
        var buffer = new TelemetryBuffer<String>(2048);
        for (int i = 0; i < 100; i++) {
            var window = new TelemetryWindow(UUID.randomUUID(), (type, subject, detail) -> {
                boolean accepted = buffer.offer(type, ServerTelemetryBridge.reserve(type));
                if (type.equals("ACTIVITY_WINDOW") || type.equals("INTEREST_TIME") || type.equals("PLAYER_ACTIONS"))
                    require(accepted, "secondary counters displaced session metrics");
            });
            for (int n = 1; n <= 60; n++) {
                window.action(Action.USE, Interest.RAIL, "mod" + n + ":track", n * 5);
                window.sample(n * 5, true, true, false, false, "overworld:" + n + ":0", UUID.randomUUID());
            }
        }
        require(buffer.dropped() > 0, "extreme bursts must be accounted for");
        while (buffer.offer("TRADE", ServerTelemetryBridge.reserve("TRADE"))) { /* Fill optional slots. */ }
        for (int n = 0; n < 512; n++) require(buffer.offer("SESSION_END"), "session reserve lost");
        int batches = 0, sent = 0;
        while (!buffer.batch(50).isEmpty()) {
            var batch = buffer.batch(50);
            require(batch.size() <= 50, "batch limit");
            sent += batch.size();
            batches++;
            buffer.acknowledge();
        }
        require(sent == 2048 && batches == 41, "worker must persist a full burst in one 42-batch pass");
    }
}

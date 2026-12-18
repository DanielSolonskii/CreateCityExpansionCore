package dev.createserver.backend.bridge;

import java.util.Arrays;
import java.util.Set;
import java.util.UUID;

/** New codes share the v2 authenticated batches and their existing size limits. */
final class AnalyticsContract {
    static final Set<String> TYPES = Set.of("CITY_PLOT_RELEASED", "ACTIVITY_WINDOW", "INTEREST_TIME",
        "PLAYER_ACTIONS", "MOD_USAGE", "REGION_TIME", "CITY_TIME", "SERVER_PERF", "SERVER_LOAD", "TRADE",
        "CLIENT_PERF", "ECONOMY_TOTALS", "MARKET_STATE", "MILESTONE", "CONTENT_USAGE","CITY_STATE","WEALTH_DISTRIBUTION");
    private static final UUID SYSTEM = new UUID(0, 0);
    private static final Set<String> STAGES = Set.of("OPEN","AUTH_START","CHECK_START","DOWNLOAD_START",
        "DOWNLOAD_END","JAVA_START","NEOFORGE","MODS_READY","RESOURCES","MAIN_MENU","CONNECT","WORLD_READY","CRASH_REPORT");
    private static final Set<String> CONFIG = Set.of("RAM_GB","CPU_THREADS","HEAP_GB","HEIGHT",
        "DISABLED_MODS","AUTO_START","FAST_START","RENDER_DISTANCE","SHADERS",
        "GPU_NVIDIA","GPU_AMD","GPU_INTEL","GPU_OTHER");

    static boolean launcher(TelemetryV2Service.Event e) {
        if (e.type() == null || e.code() == null) return false;
        String code = e.code();
        return switch (e.type()) {
            case "LAUNCH_STAGE" -> STAGES.contains(code) && e.value() >= 0 && e.value() <= 604800000;
            case "LAUNCH_CONFIG" -> switch (code) {
                case "WINDOWS_MAJOR" -> e.value()==10 || e.value()==11;
                case "CPU_AMD","CPU_INTEL" -> e.value()==1;
                case "GPU_FAMILY" -> e.value()>=1 && e.value()<=6;
                case "VRAM_GB" -> Set.of(2L,4L,6L,8L,12L,16L,24L,32L).contains(e.value());
                default -> CONFIG.contains(code) && e.value() >= 0 && e.value() <= 4096;
            };
            case "GAME_BUILD" -> code.equals("OK") && e.value() == 0;
            case "LAUNCH_FAILED" -> Set.of("AUTH","UPDATE","JAVA","SETTINGS","PROCESS","FAILED").contains(code);
            case "SURVEY_ACTIVITY" -> Set.of("BUILD","CITY","INDUSTRY","TRADE","RAIL","SOCIAL","EXPLORE","OTHER").contains(code);
            case "SURVEY_INTEREST" -> Set.of("EXPLORE","EVENTS","QUESTS","OTHER").contains(code);
            case "SURVEY_REASON" -> Set.of("CRASH","NETWORK","PERFORMANCE","CONTROLS","CONTENT").contains(code);
            default -> false;
        };
    }

    private static boolean numbers(String[] fields, int count, long max) {
        return fields.length == count && Arrays.stream(fields).allMatch(s ->
            s.matches("[0-9]{1,19}") && Long.parseLong(s) <= max);
    }

    static boolean server(BridgeService.Event e) {
        String d = e.detail();
        if (d == null || d.length() > 64 || !d.matches("[a-zA-Z0-9_.:-]+")) return false;
        String[] f = d.split(":", -1);
        boolean global = Set.of("SERVER_PERF","SERVER_LOAD","ECONOMY_TOTALS","MARKET_STATE","WEALTH_DISTRIBUTION").contains(e.type());
        if (global && (!SYSTEM.equals(e.minecraftUuid()) || e.subjectId() != null)) return false;
        if (!global && e.subjectId() == null) return false;
        try {
            return switch (e.type()) {
                case "CITY_PLOT_RELEASED" -> d.matches("-?[0-9]+:-?[0-9]+");
                case "ACTIVITY_WINDOW","INTEREST_TIME" -> numbers(f, e.type().equals("ACTIVITY_WINDOW") ? 4 : 15, 300)
                    && Arrays.stream(f).mapToInt(Integer::parseInt).sum() <= 300;
                case "PLAYER_ACTIONS" -> numbers(f, 8, 99999);
                case "MOD_USAGE" -> d.matches("[a-z0-9_.-]{1,48}:[0-9]{1,5}");
                case "CONTENT_USAGE" -> d.matches("[a-z0-9_.-]+:[a-z0-9_.-]+:[0-9]{1,5}");
                case "REGION_TIME" -> d.matches("(overworld|nether|end|other):-?[0-9]{1,6}:-?[0-9]{1,6}:[0-9]{1,3}"
                    + "(:(building|engineering|production|rail|energy|trade|city|logistics|exploration|mining|farming|social|learning|decor|other):[0-9]{1,5}:[0-9]{1,5})?")
                    && Integer.parseInt(f[3]) <= 300;
                case "CITY_TIME" -> numbers(f, 1, 300);
                case "CITY_STATE" -> SYSTEM.equals(e.minecraftUuid()) && (f.length==3 || f.length==4)
                    && numbers(f, f.length, Integer.MAX_VALUE);
                case "SERVER_PERF" -> f.length == 9 && Arrays.stream(f).allMatch(s -> s.matches("[0-9]{1,8}") || s.equals("-1"))
                    && Integer.parseInt(f[5]) <= 100
                    && java.util.stream.IntStream.range(0,9).allMatch(i -> i==5 || !f[i].equals("-1"));
                case "SERVER_LOAD" -> f.length == 9 && Arrays.stream(f).allMatch(s -> s.equals("-1") || s.matches("[0-9]{1,6}"));
                case "CLIENT_PERF" -> d.matches("l\\.\\d{1,6}:p\\.\\d{1,6}:s\\.\\d{1,6}:t\\.\\d{1,6}:h\\.\\d{1,6}:m\\.\\d{1,6}:f\\.\\d{1,6}");
                case "ECONOMY_TOTALS" -> numbers(f, 3, Long.MAX_VALUE);
                case "WEALTH_DISTRIBUTION" -> numbers(f,4,Long.MAX_VALUE) && Long.parseLong(f[0])>=20
                    && Long.parseLong(f[0])<=100000 && Long.parseLong(f[3])<=10000;
                case "MARKET_STATE" -> numbers(f, 7, 99999999);
                case "MILESTONE" -> Set.of("RESOURCE","CRAFT","PLACE","MACHINE","DEATH","KILL").contains(d);
                case "TRADE" -> d.matches("(BUY|SELL):[0-9]{1,10}:[0-9]{1,19}:[a-z0-9_.-]+:[a-z0-9_.-]+")
                    && Integer.parseInt(f[1]) > 0 && Long.parseLong(f[2]) > 0;
                default -> false;
            };
        } catch (NumberFormatException malformed) {
            return false;
        }
    }
}

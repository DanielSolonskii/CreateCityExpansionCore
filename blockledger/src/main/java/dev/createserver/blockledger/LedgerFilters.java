package dev.createserver.blockledger;

import java.time.Duration;
import java.util.HashMap;
import java.util.Locale;
import java.util.regex.Pattern;

final class LedgerFilters {
    private static final Pattern DURATION = Pattern.compile("([1-9][0-9]{0,4})([smhdw])");
    private static final Pattern BLOCK = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    static long duration(String value) {
        var match = DURATION.matcher(value);
        long seconds = 0;
        int offset = 0;
        while (match.find()) {
            if (match.start() != offset) throw invalidTime();
            seconds += Long.parseLong(match.group(1)) * switch (match.group(2)) {
                case "w" -> 604800;
                case "d" -> 86400;
                case "h" -> 3600;
                case "m" -> 60;
                default -> 1;
            };
            offset = match.end();
        }
        if (offset != value.length() || seconds == 0 || seconds > 3650L * 86400) throw invalidTime();
        return Duration.ofSeconds(seconds).toMillis();
    }

    private static IllegalArgumentException invalidTime() {
        return new IllegalArgumentException("Укажите срок от 1s до 3650d, например 1h30m.");
    }

    static Query parse(String args, String dimension, int x, int y, int z, long now, boolean rollback) {
        var fields = new HashMap<String, String>();
        if (!args.isBlank()) {
            for (String token : args.strip().split("\\s+")) {
                int colon = token.indexOf(':');
                if (colon < 1 || colon == token.length() - 1) {
                    throw new IllegalArgumentException("Неверный фильтр «" + token + "». Пример — u:Alex t:1h r:10");
                }
                String key = token.substring(0, colon).toLowerCase(Locale.ROOT);
                if (key.equals("i")) key = "b";
                if (fields.put(key, token.substring(colon + 1)) != null) {
                    throw new IllegalArgumentException("Фильтр " + key + " задан дважды.");
                }
            }
        }
        if (rollback && (!fields.containsKey("t") || !fields.containsKey("r"))) {
            throw new IllegalArgumentException("Для отката нужны время и радиус. Пример — /co rollback u:Alex t:1h r:10");
        }
        int radius = number(fields.getOrDefault("r", "10"), 0, 100, "Радиус");
        int page = number(fields.getOrDefault("p", "1"), 1, 10000, "Страница");
        long since = now - duration(fields.getOrDefault("t", "1d"));
        String user = fields.getOrDefault("u", "");
        String block = fields.getOrDefault("b", "").toLowerCase(Locale.ROOT);
        Action action = null;
        for (String key : fields.keySet()) {
            switch (key) {
                case "u", "b", "r", "t" -> {}
                case "p" -> {
                    if (rollback) throw new IllegalArgumentException("Страницы доступны только для поиска.");
                }
                case "a" -> {
                    String value = fields.get(key).toUpperCase(Locale.ROOT);
                    try {
                        action = switch (value) {
                            case "-BLOCK" -> Action.BREAK;
                            case "+BLOCK" -> Action.PLACE;
                            default -> Action.valueOf(value);
                        };
                    } catch (IllegalArgumentException ex) {
                        throw new IllegalArgumentException("Действия — break, place, explosion, container, rollback, restore.");
                    }
                    if (rollback && !action.reversible()) {
                        throw new IllegalArgumentException("Откат доступен для break, place и explosion.");
                    }
                }
                default -> throw new IllegalArgumentException("Неизвестный фильтр «" + key + "».");
            }
        }
        if (!block.isEmpty()) {
            if (!block.contains(":")) block = "minecraft:" + block;
            if (!BLOCK.matcher(block).matches()) throw new IllegalArgumentException("Неверный идентификатор блока.");
        }
        return new Query(dimension, x, y, z, radius, since, user, action, block, page);
    }

    private static int number(String value, int min, int max, String label) {
        try {
            int parsed = Integer.parseInt(value);
            if (parsed >= min && parsed <= max) return parsed;
        } catch (NumberFormatException ignored) {
            // Report the valid range below for both invalid and out-of-range values.
        }
        throw new IllegalArgumentException(label + " — от " + min + " до " + max + ".");
    }
}

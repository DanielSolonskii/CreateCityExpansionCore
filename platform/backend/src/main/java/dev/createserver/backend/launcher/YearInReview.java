package dev.createserver.backend.launcher;

import dev.createserver.backend.game.GameSettings;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Personal calendar totals. A checkpoint is the last confirmed duration even if the server crashed. */
@Service
public class YearInReview {
    public record Actions(long broken, long placed, long crafts, long machines) {}
    public record Summary(int year, long seconds, int sessions, int activeDays, long longestSeconds,
                          List<Long> monthlySeconds, Actions actions) {}
    private static final ZoneId ZONE = ZoneId.of("Europe/Minsk");
    private final JdbcTemplate db;
    private final Clock clock;
    private final String serverId;
    private record Owner(UUID account, UUID character) {}
    private record Cached(Instant until, List<Summary> years) {}
    private final LinkedHashMap<Owner, Cached> cache = new LinkedHashMap<>();

    public YearInReview(JdbcTemplate db, Clock clock, GameSettings game) {
        this.db = db;
        this.clock = clock;
        serverId = game.serverId();
    }

    List<Summary> forOwner(UUID account, UUID character) {
        if (character == null) return List.of();
        var key = new Owner(account, character);
        Instant now = clock.instant();
        synchronized (cache) {
            var hit = cache.get(key);
            if (hit != null && hit.until().isAfter(now)) return hit.years();
        }
        int year = now.atZone(ZONE).getYear();
        Instant start = LocalDate.of(year - 1, 1, 1).atStartOfDay(ZONE).toInstant();
        var current = new Totals(year);
        var previous = new Totals(year - 1);
        db.query("""
                SELECT s.started_at, s.duration_seconds
                FROM telemetry_session s JOIN server_bridge_boot b ON b.boot_id=s.boot_id
                WHERE s.platform_user_id=? AND s.minecraft_uuid=? AND b.server_id=?
                  AND s.started_at >= ? AND s.started_at < ? AND s.duration_seconds > 0
                """, row -> {
            Instant from = row.getTimestamp(1).toInstant();
            Instant to = from.plusSeconds(row.getLong(2));
            if (to.isAfter(now)) to = now;
            if (from.isBefore(start)) from = start;
            if (from.isBefore(to)) {
                previous.session(from, to);
                current.session(from, to);
            }
        }, account, character, serverId, Timestamp.from(start.minus(Duration.ofDays(365))), Timestamp.from(now));
        db.query("""
                SELECT e.occurred_at, e.detail
                FROM telemetry_event e JOIN server_bridge_boot b ON b.boot_id=e.boot_id
                WHERE e.platform_user_id=? AND e.minecraft_uuid=? AND b.server_id=?
                  AND e.type='PLAYER_ACTIONS' AND e.occurred_at >= ? AND e.occurred_at < ?
                """, row -> {
            var date = row.getTimestamp(1).toInstant().atZone(ZONE).toLocalDate();
            (date.getYear() == year ? current : previous).actions(row.getString(2));
        }, account, character, serverId, Timestamp.from(start), Timestamp.from(now));

        var years = new ArrayList<Summary>();
        years.add(current.summary());
        if (previous.sessions > 0 || previous.hasActions) years.add(previous.summary());
        if (years.size() == 2 && now.atZone(ZONE).getMonth() == Month.JANUARY) Collections.reverse(years);
        var result = List.copyOf(years);
        synchronized (cache) {
            if (cache.size() >= 512) cache.pollFirstEntry();
            cache.put(key, new Cached(now.plusSeconds(120), result));
        }
        return result;
    }

    private static final class Totals {
        final int year;
        final Instant start, end;
        final Set<LocalDate> days = new HashSet<>();
        final long[] months = new long[12];
        long seconds, longest, broken, placed, crafts, machines;
        int sessions;
        boolean hasActions;

        Totals(int year) {
            this.year = year;
            start = LocalDate.of(year, 1, 1).atStartOfDay(ZONE).toInstant();
            end = LocalDate.of(year + 1, 1, 1).atStartOfDay(ZONE).toInstant();
        }

        void session(Instant from, Instant to) {
            long first = Math.max(start.getEpochSecond(), from.getEpochSecond());
            long last = Math.min(end.getEpochSecond(), to.getEpochSecond());
            if (first >= last) return;
            sessions++;
            seconds += last - first;
            longest = Math.max(longest, last - first);
            while (first < last) {
                var day = Instant.ofEpochSecond(first).atZone(ZONE).toLocalDate();
                days.add(day);
                long next = Math.min(last, day.plusDays(1).atStartOfDay(ZONE).toEpochSecond());
                months[day.getMonthValue() - 1] += next - first;
                first = next;
            }
        }

        void actions(String detail) {
            // TelemetryWindow.Action wire order: break, place, craft, use, kill, death, machine, resource.
            var fields = detail.split(":", -1);
            if (fields.length != 8 || Arrays.stream(fields).anyMatch(f -> !f.matches("[0-9]{1,5}"))) return;
            hasActions = true;
            broken += Integer.parseInt(fields[0]);
            placed += Integer.parseInt(fields[1]);
            crafts += Integer.parseInt(fields[2]);
            machines += Integer.parseInt(fields[6]);
        }

        Summary summary() {
            return new Summary(year, seconds, sessions, days.size(), longest, Arrays.stream(months).boxed().toList(),
                    hasActions ? new Actions(broken, placed, crafts, machines) : null);
        }
    }
}

package dev.createserver.backend.miniapp;

import dev.createserver.backend.bridge.BridgeService;
import dev.createserver.backend.report.ReportSettings;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminTelemetry {
   private final JdbcTemplate db;
   private final Clock clock;
   private final ReportSettings admins;
   private final BridgeService bridge;

   public AdminTelemetry(JdbcTemplate db, Clock clock, ReportSettings admins, BridgeService bridge) {
      this.db = db;
      this.clock = clock;
      this.admins = admins;
      this.bridge = bridge;
   }

   @Transactional(readOnly = true)
   public AdminTelemetry.Result read(long actor, int days) {
      this.admins.require(actor);
      if (!Set.of(1, 7, 30).contains(days)) {
         throw AdminPublishing.invalid();
      } else {
         Instant now = this.clock.instant();
         LocalDate first = now.atZone(ZoneOffset.UTC).toLocalDate().minusDays(days - 1);
         Instant from = first.atStartOfDay(ZoneOffset.UTC).toInstant();
         List<AdminTelemetry.Session> sessions = this.db
            .query(
               "SELECT s.minecraft_uuid,s.platform_user_id,s.started_at,s.ended_at,s.duration_seconds,c.username FROM telemetry_session s LEFT JOIN account_credentials c ON c.platform_user_id=s.platform_user_id WHERE s.started_at<=? AND (s.ended_at>=? OR s.ended_at IS NULL) ORDER BY s.started_at DESC LIMIT 20001",
               (r, n) -> new AdminTelemetry.Session(
                  r.getObject(1, UUID.class),
                  r.getObject(2, UUID.class),
                  r.getTimestamp(3).toInstant(),
                  r.getTimestamp(4) == null ? null : r.getTimestamp(4).toInstant(),
                  r.getLong(5),
                  Objects.toString(r.getString(6), "Legacy игрок")
               ),
               new Object[]{Timestamp.from(now), Timestamp.from(from)}
            );
         boolean truncated = sessions.size() > 20000;
         if (truncated) {
            sessions = sessions.subList(0, 20000);
         }

         LinkedHashMap<LocalDate, Set<UUID>> active = new LinkedHashMap<>();
         HashMap<LocalDate, Long> time = new HashMap<>();
         HashMap<LocalDate, Integer> starts = new HashMap<>();

         for (int i = 0; i < days; i++) {
            active.put(first.plusDays(i), new HashSet<>());
         }

         HashSet<UUID> unique = new HashSet<>();
         HashMap<UUID, long[]> playerStats = new HashMap<>();
         HashMap<UUID, String> names = new HashMap<>();
         ArrayList<Long> lengths = new ArrayList<>();
         long count = 0L;
         long total = 0L;
         long unfinished = 0L;

         for (AdminTelemetry.Session s : sessions) {
            Instant end = s.start().plusSeconds(Math.min(s.duration(), 31536000L));
            if (end.isAfter(now)) {
               end = now;
            }

            if (!end.isBefore(from)) {
               Instant begin = s.start().isBefore(from) ? from : s.start();
               long seconds = Math.max(0L, Duration.between(begin, end).getSeconds());
               unique.add(s.mc());
               total += seconds;
               lengths.add(seconds);
               if (s.end() == null) {
                  unfinished++;
               }

               UUID key = s.user() == null ? s.mc() : s.user();
               names.put(key, s.username());
               long[] stat = playerStats.computeIfAbsent(key, k -> new long[2]);
               stat[0] += seconds;
               stat[1]++;
               LocalDate date = s.start().atZone(ZoneOffset.UTC).toLocalDate();
               if (!date.isBefore(first)) {
                  count++;
                  starts.merge(date, 1, Integer::sum);
               }

               for (LocalDate day : active.keySet()) {
                  Instant a2 = day.atStartOfDay(ZoneOffset.UTC).toInstant();
                  Instant b2 = day.plusDays(1L).atStartOfDay(ZoneOffset.UTC).toInstant();
                  if (s.start().isBefore(b2) && !end.isBefore(a2) && (!end.equals(a2) || !s.start().isBefore(a2))) {
                     active.get(day).add(s.mc());
                     Instant x = begin.isAfter(a2) ? begin : a2;
                     Instant y = end.isBefore(b2) ? end : b2;
                     time.merge(day, Math.max(0L, Duration.between(x, y).getSeconds()), Long::sum);
                  }
               }
            }
         }

         List<AdminTelemetry.Daily> daily = active.entrySet()
            .stream()
            .map(
               e -> new AdminTelemetry.Daily(e.getKey().toString(), e.getValue().size(), starts.getOrDefault(e.getKey(), 0), time.getOrDefault(e.getKey(), 0L))
            )
            .toList();
         List<AdminTelemetry.Count> actions = this.db
            .query(
               "SELECT type,COUNT(*) FROM telemetry_event WHERE occurred_at>=? AND occurred_at<=? AND type IN ('CITY_CREATED','CITY_JOIN','CITY_LEAVE','CITY_LEVEL_CHANGED','CITY_PLOT_CLAIMED','TERRITORY_CHANGED','PROJECT_ADDED','PROJECT_REMOVED','ECONOMY_ACTION','RAILWAY_ACTION','FRIEND_ACCEPTED') GROUP BY type ORDER BY COUNT(*) DESC",
               (r, n) -> new AdminTelemetry.Count(r.getString(1), r.getLong(2)),
               new Object[]{Timestamp.from(from), Timestamp.from(now)}
            );
         List<AdminTelemetry.Count> funnel = this.db
            .query(
               "SELECT type,COUNT(DISTINCT attempt_id) FROM launcher_telemetry_event WHERE occurred_at>=? AND occurred_at<=? AND type IN ('LAUNCH_CLICK','UPDATE_READY','AUTH_READY','PROCESS_START','LAUNCH_FAILED') GROUP BY type",
               (r, n) -> new AdminTelemetry.Count(r.getString(1), r.getLong(2)),
               new Object[]{Timestamp.from(from), Timestamp.from(now)}
            );
         List<AdminTelemetry.Count> feedback = this.db
            .query(
               "SELECT code,COUNT(*) FROM launcher_telemetry_event WHERE occurred_at>=? AND occurred_at<=? AND type='SURVEY_REASON' GROUP BY code ORDER BY COUNT(*) DESC",
               (r, n) -> new AdminTelemetry.Count(r.getString(1), r.getLong(2)),
               new Object[]{Timestamp.from(from), Timestamp.from(now)}
            );
         long accounts = (Long)this.db
            .queryForObject(
               "SELECT COUNT(*) FROM platform_user WHERE created_at>=? AND created_at<=?", Long.class, new Object[]{Timestamp.from(from), Timestamp.from(now)}
            );
         long reports = (Long)this.db.queryForObject("SELECT COUNT(*) FROM player_report WHERE status IN ('OPEN','IN_PROGRESS')", Long.class);
         List<Instant> observed = this.db
            .query("SELECT MAX(received_at) FROM telemetry_event", (r, n) -> r.getTimestamp(1) == null ? null : r.getTimestamp(1).toInstant());
         Instant through = observed.isEmpty() ? null : observed.getFirst();
         lengths.sort(Long::compare);
         long median = lengths.isEmpty() ? 0L : lengths.get(lengths.size() / 2);
         List<AdminTelemetry.Player> top = playerStats.entrySet()
            .stream()
            .sorted((a, b) -> Long.compare(b.getValue()[0], a.getValue()[0]))
            .limit(12L)
            .map(e -> new AdminTelemetry.Player(names.get(e.getKey()), e.getValue()[0], (int)e.getValue()[1]))
            .toList();
         ArrayList<String> insights = new ArrayList<>();
         if (unique.isEmpty()) {
            insights.add("За этот период нет записанных игровых сессий. Это не доказательство отсутствия игроков: проверьте свежесть bridge.");
         } else {
            insights.add(
               "За период в мире замечено игроков: " + unique.size() + ". Записанное игровое время: " + total / 3600L + " ч " + total % 3600L / 60L + " мин."
            );
         }

         daily.stream()
            .max(Comparator.comparingInt(AdminTelemetry.Daily::players))
            .filter(d -> d.players() > 0)
            .ifPresent(
               d -> insights.add("Самый активный день: " + d.date() + " — " + d.players() + " уникальных игроков. Это не пиковый одновременный онлайн.")
            );
         if (unfinished > 0L) {
            insights.add("Сессий без финального события: " + unfinished + ". Их время ограничено последним checkpoint; это не подтверждённые краши.");
         }

         long clicks = funnel.stream().filter(c -> c.name().equals("LAUNCH_CLICK")).mapToLong(AdminTelemetry.Count::value).sum();
         long failures = funnel.stream().filter(c -> c.name().equals("LAUNCH_FAILED")).mapToLong(AdminTelemetry.Count::value).sum();
         if (clicks > 0L) {
            insights.add(
               "Launcher: попыток запуска "
                  + clicks
                  + ", зарегистрированных отказов "
                  + failures
                  + ". Этапы считаются по событиям, а не как доказанная причинная воронка."
            );
         }

         if (through == null || through.isBefore(now.minusSeconds(300L))) {
            insights.add("Нет свежих игровых событий за последние 5 минут. На пустом сервере это нормально; состояние сервера смотрите отдельно.");
         }

         return new AdminTelemetry.Result(
            days,
            now,
            through,
            this.bridge.status(),
            unique.size(),
            count,
            total,
            median,
            unfinished,
            accounts,
            reports,
            daily,
            actions,
            funnel,
            feedback,
            top,
            insights,
            truncated
         );
      }
   }

   public record Count(String name, long value) {
   }

   public record Daily(String date, int players, int sessions, long playSeconds) {
   }

   public record Player(String username, long playSeconds, int sessions) {
   }

   public record Result(
      int days,
      Instant generatedAt,
      Instant dataThrough,
      BridgeService.Status server,
      long activePlayers,
      long sessions,
      long playSeconds,
      long medianSessionSeconds,
      long unfinishedSessions,
      long newAccounts,
      long openReports,
      List<AdminTelemetry.Daily> daily,
      List<AdminTelemetry.Count> actions,
      List<AdminTelemetry.Count> funnel,
      List<AdminTelemetry.Count> feedback,
      List<AdminTelemetry.Player> players,
      List<String> insights,
      boolean truncated
   ) {
   }

   private record Session(UUID mc, UUID user, Instant start, Instant end, long duration, String username) {
   }
}

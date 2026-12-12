package dev.createserver.backend.launcher;

import dev.createserver.backend.account.*;
import dev.createserver.backend.game.GameSettings;
import java.time.Clock;
import java.util.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Short-lived mailbox. Only the game owns relationships and inbox state. */
@RestController
public class LauncherSocialController {
    public record Action(UUID owner, String kind, UUID target, long revision) {}
    public record Job(UUID id, UUID actor, String kind, UUID target, long revision, long expires) {}
    public record Contact(UUID id, String name, String relation, boolean online) {}
    public record Event(UUID id, String kind, String name, long time, boolean read) {}
    public record Snapshot(UUID id, long revision, List<Contact> contacts, List<Event> events, String result) {}
    public record Batch(String serverId, List<Snapshot> results) {}
    public record Report(String status, long time) {}
    public record View(UUID owner, Snapshot snapshot, boolean pending, String result, List<Report> reports) {}

    private static final class Slot {
        Job job;
        Snapshot snapshot;
        long refreshed, lastAction, delivered;
        String result;
    }
    private final Map<UUID, Slot> slots = new LinkedHashMap<>();
    private final DeviceService devices;
    private final GameSettings game;
    private final Clock clock;
    private final JdbcTemplate db;

    public LauncherSocialController(DeviceService devices, GameSettings game, Clock clock, JdbcTemplate db) {
        this.devices = devices;
        this.game = game;
        this.clock = clock;
        this.db = db;
    }

    @ExceptionHandler(AccountFailure.class)
    public ResponseEntity<Void> denied(AccountFailure failure) {
        return ResponseEntity.status(failure.status()).cacheControl(CacheControl.noStore()).build();
    }

    private UUID owner(UUID device, String auth) {
        return devices.authenticate(device, auth.startsWith("Bearer ") ? auth.substring(7) : "").platformUserId();
    }

    private UUID actor(UUID owner) {
        return db.query("SELECT minecraft_uuid FROM minecraft_identity WHERE platform_user_id=?",
                (r,i) -> r.getObject(1, UUID.class), owner).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private void expire(long now) {
        for (var slot : slots.values()) {
            if (slot.job != null && slot.job.expires() < now) {
                slot.result = "timeout";
                slot.job = null;
            }
        }
        slots.values().removeIf(s -> s.job == null && now - Math.max(s.refreshed,s.lastAction) > 120000);
    }

    @GetMapping("/api/auth/devices/{id}/social/profile")
    public ResponseEntity<View> view(@PathVariable UUID id, @RequestHeader(value="Authorization", defaultValue="") String auth) {
        var owner = owner(id, auth);
        var actor = actor(owner);
        var reports = db.query("""
                SELECT status,updated_at FROM player_report WHERE platform_user_id=? AND server_id=?
                AND status <> 'OPEN' ORDER BY updated_at DESC LIMIT 10
                """, (r,i) -> new Report(r.getString(1),r.getTimestamp(2).getTime()), owner, game.serverId());
        synchronized (slots) {
            long now = clock.millis();
            expire(now);
            var s = slots.computeIfAbsent(actor, ignored -> new Slot());
            if (s.job == null && now - s.refreshed > 8000) {
                s.job = new Job(UUID.randomUUID(),actor,"LIST",null,0,now+15000);
                s.delivered = 0;
            }
            boolean pending = s.job != null && !s.job.kind().equals("LIST");
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new View(owner,
                    now-s.refreshed < 30000 ? s.snapshot : null, pending, s.result, reports));
        }
    }

    @PostMapping("/api/auth/devices/{id}/social")
    public ResponseEntity<Void> change(@PathVariable UUID id, @RequestHeader(value="Authorization",defaultValue="") String auth,
                                       @RequestBody Action action) {
        var owner = owner(id,auth);
        if (!owner.equals(action.owner())) return ResponseEntity.status(403).build();
        var actor = actor(owner);
        if (action.target()==null || actor.equals(action.target()) || action.kind()==null ||
            !Set.of("REQUEST","CANCEL","ACCEPT","DECLINE","REMOVE","READ").contains(action.kind()))
            return ResponseEntity.badRequest().build();
        if ("REQUEST".equals(action.kind()) && !Boolean.TRUE.equals(db.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM minecraft_identity WHERE minecraft_uuid=?)",Boolean.class,action.target())))
            return ResponseEntity.badRequest().build();
        synchronized (slots) {
            long now = clock.millis();
            expire(now);
            var s = slots.get(actor);
            if (s==null || s.snapshot==null || now-s.refreshed>=30000 || s.snapshot.revision()!=action.revision()
                    || (s.job!=null && !s.job.kind().equals("LIST"))) return ResponseEntity.status(409).build();
            if (now-s.lastAction<2000) return ResponseEntity.status(429).build();
            s.lastAction=now;
            s.result=null;
            s.delivered=0;
            s.job=new Job(UUID.randomUUID(),actor,action.kind(),action.target(),action.revision(),now+15000);
            return ResponseEntity.noContent().build();
        }
    }

    @PostMapping("/api/internal/game/launcher-social")
    public Map<String,List<Job>> exchange(@RequestBody Batch batch) {
        if (!game.serverId().equals(batch.serverId()) || batch.results()==null || batch.results().size()>8)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        synchronized (slots) {
            long now=clock.millis();
            expire(now);
            var jobs=new ArrayList<Job>();
            for (var s:slots.values()) {
                if (s.job==null) continue;
                for (var result:batch.results()) {
                    if (!s.job.id().equals(result.id())) continue;
                    if (!s.job.kind().equals("LIST")) s.result=result.result();
                    else if ("timeout".equals(s.result)) s.result=null;
                    s.snapshot=result;
                    s.refreshed=now;
                    s.job=null;
                    break;
                }
                if (s.job!=null && jobs.size()<8 && now-s.delivered>5000) {
                    jobs.add(s.job);
                    s.delivered=now;
                }
            }
            return Map.of("jobs",jobs);
        }
    }
}

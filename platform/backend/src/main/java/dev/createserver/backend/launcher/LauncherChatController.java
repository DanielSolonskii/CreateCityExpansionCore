package dev.createserver.backend.launcher;

import dev.createserver.backend.account.*;
import dev.createserver.backend.game.GameSettings;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Short-lived requests only. No chat archive or client-supplied actor identity. */
@RestController
public class LauncherChatController {
    public record Action(UUID owner, String op, String type, UUID target, String message,
                         String text, List<UUID> members, int page) {}
    public record Job(UUID id, UUID actor, String op, String type, UUID target, String message,
                      String text, List<UUID> members, int page, long expires) {}
    public record Reply(UUID id, UUID actor, String result, List<Map<String,Object>> rooms,
                        List<Map<String,Object>> messages, boolean older, UUID selected) {}
    public record Batch(String serverId, List<Reply> results) {}
    private record Pending(Job job, CompletableFuture<Reply> response) {}
    private final Map<UUID,Pending> waiting = new LinkedHashMap<>();
    private final Set<UUID> dispatched = new HashSet<>();
    private final Map<UUID,Long> cooldown = new HashMap<>();
    private final DeviceService devices;
    private final GameSettings game;
    private final Clock clock;
    private final JdbcTemplate db;

    public LauncherChatController(DeviceService devices, GameSettings game, Clock clock, JdbcTemplate db) {
        this.devices = devices;
        this.game = game;
        this.clock = clock;
        this.db = db;
    }

    @ExceptionHandler(AccountFailure.class)
    public ResponseEntity<Void> denied(AccountFailure failure) {
        return ResponseEntity.status(failure.status()).cacheControl(CacheControl.noStore()).build();
    }

    private static void require(boolean valid) {
        if (!valid) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }

    @PostMapping("/api/auth/devices/{id}/chat")
    public CompletableFuture<ResponseEntity<Reply>> chat(@PathVariable UUID id,
            @RequestHeader(value="Authorization", defaultValue="") String auth, @RequestBody Action command) {
        var owner = devices.authenticate(id, auth.startsWith("Bearer ") ? auth.substring(7) : "").platformUserId();
        if (!owner.equals(command.owner())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var actor = db.query("SELECT minecraft_uuid FROM minecraft_identity WHERE platform_user_id=?",
                (r,i) -> r.getObject(1,UUID.class), owner).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var op = command.op();
        var type = command.type();
        var target = command.target();
        var text = Objects.requireNonNullElse(command.text(),"");
        var members = command.members() == null ? List.<UUID>of() : command.members();
        require(op != null && Set.of("LIST","SEND","REACT","CREATE","LEAVE","READ","FIND","BLOCK","UNBLOCK").contains(op));
        require(type != null && Set.of("direct","group","alliance").contains(type));
        require(command.page() >= 0 && command.page() <= 4 && text.length() <= 500);
        require(command.message() == null || command.message().length() <= 36);
        if (op.equals("REACT") || op.equals("READ")) require(command.message() != null);
        if (op.equals("REACT")) require(text.length() <= 8);
        if (op.equals("CREATE")) require(type.equals("group") && members.size() >= 2 && members.size() <= 15
                && members.stream().noneMatch(Objects::isNull) && !members.contains(actor) && text.length() <= 32);
        else require(members.isEmpty());
        if (op.equals("LEAVE")) require(type.equals("group"));
        if (op.equals("BLOCK") || op.equals("UNBLOCK")) require(type.equals("direct"));
        if (op.equals("FIND")) {
            require(type.equals("direct") && !text.isBlank() && text.length() <= 32);
            target = db.query("SELECT minecraft_uuid FROM minecraft_identity WHERE lower(current_name)=lower(?)",
                    (r,i) -> r.getObject(1,UUID.class),text.strip()).stream().findFirst()
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        }
        if (!op.equals("LIST") && !op.equals("CREATE")) require(target != null);
        if (type.equals("direct") && target != null) {
            require(!actor.equals(target) && Boolean.TRUE.equals(db.queryForObject(
                    "SELECT EXISTS(SELECT 1 FROM minecraft_identity WHERE minecraft_uuid=?)",Boolean.class,target)));
        }
        var future = new CompletableFuture<Reply>();
        long now = clock.millis();
        var job = new Job(UUID.randomUUID(),actor,op,type,target,command.message(),text,members,command.page(),now+9000);
        synchronized (waiting) {
            cooldown.values().removeIf(until -> until <= now);
            if (waiting.size() >= 128 || waiting.containsKey(actor) || cooldown.containsKey(actor))
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
            if (!op.equals("LIST") && !op.equals("READ")) cooldown.put(actor, now+700);
            waiting.put(actor,new Pending(job,future));
        }
        return future.orTimeout(10,TimeUnit.SECONDS).handle((reply,error) -> {
            synchronized (waiting) {
                waiting.remove(actor);
                dispatched.remove(job.id());
            }
            return ResponseEntity.status(error == null ? 200 : 504).cacheControl(CacheControl.noStore()).body(reply);
        });
    }

    @PostMapping("/api/internal/game/launcher-chat")
    public Map<String,List<Job>> exchange(@RequestBody Batch batch) {
        require(game.serverId().equals(batch.serverId()) && batch.results()!=null && batch.results().size()<=4);
        synchronized (waiting) {
            for (var reply : batch.results()) {
                var pending = waiting.get(reply.actor());
                if (pending != null && pending.job.id().equals(reply.id()) && dispatched.contains(reply.id()))
                    pending.response.complete(reply);
            }
            var jobs = waiting.values().stream().map(Pending::job)
                    .filter(j -> j.expires() > clock.millis() && dispatched.add(j.id())).limit(4).toList();
            return Map.of("jobs",jobs);
        }
    }
}

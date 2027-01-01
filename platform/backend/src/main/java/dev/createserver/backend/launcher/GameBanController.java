package dev.createserver.backend.launcher;

import dev.createserver.backend.game.GameSettings;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** AccountGuard authenticates the game server. Minecraft owns enforcement and persistence. */
@RestController
public class GameBanController {
    public record Snapshot(String serverId, long observedAt, Map<UUID, Long> expiresAt) {}
    private final GameSettings game;
    private final Clock clock;
    private volatile Snapshot latest;

    public GameBanController(GameSettings game, Clock clock) {
        this.game = game;
        this.clock = clock;
    }

    @PostMapping("/api/internal/game/bans")
    public synchronized Map<String, Long> update(@RequestBody Snapshot snapshot) {
        if (!game.serverId().equals(snapshot.serverId())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        long now = clock.millis();
        var bans = snapshot.expiresAt();
        if (snapshot.observedAt() < now - 90_000 || snapshot.observedAt() > now + 60_000
                || bans == null || bans.size() > 4096 || bans.entrySet().stream().anyMatch(e ->
                    e.getKey() == null || e.getValue() == null || e.getValue() < 0 || e.getValue() > 253402300799999L))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if (latest == null || snapshot.observedAt() > latest.observedAt())
            latest = new Snapshot(snapshot.serverId(), snapshot.observedAt(), Map.copyOf(bans));
        return Map.of("observedAt", latest.observedAt());
    }

    Instant activeUntil(UUID character) {
        Snapshot state = latest;
        if (character == null || state == null) return null;
        Long expiry = state.expiresAt().get(character);
        return expiry != null && expiry > clock.millis() ? Instant.ofEpochMilli(expiry) : null;
    }
}

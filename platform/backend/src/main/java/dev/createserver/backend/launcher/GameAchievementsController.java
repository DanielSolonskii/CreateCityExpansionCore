package dev.createserver.backend.launcher;

import dev.createserver.backend.game.GameSettings;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** AccountGuard authenticates all internal game requests before this controller. */
@RestController
public class GameAchievementsController {
    public record Lookup(String serverId, UUID character) {}
    public record Awards(List<String> achievements) {}
    private final JdbcTemplate db;
    private final GameSettings game;

    public GameAchievementsController(JdbcTemplate db, GameSettings game) {
        this.db = db;
        this.game = game;
    }

    @PostMapping("/api/internal/game/achievements")
    public Awards lookup(@RequestBody Lookup request) {
        if (!game.serverId().equals(request.serverId())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if (request.character() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return new Awards(ProfileAchievements.forCharacter(db, request.character()));
    }
}

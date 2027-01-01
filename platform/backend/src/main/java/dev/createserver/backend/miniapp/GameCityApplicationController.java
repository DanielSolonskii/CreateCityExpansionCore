package dev.createserver.backend.miniapp;

import dev.createserver.backend.account.AccountFailure;
import dev.createserver.backend.game.GameSettings;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** AccountGuard authenticates the game service on /api/internal/game/* before dispatch. */
@RestController
public class GameCityApplicationController {
    public record Request(String serverId, UUID actor, UUID city) {}
    public record Reply(String result) {}

    private final GameSettings game;
    private final MayorService mayor;

    public GameCityApplicationController(GameSettings game, MayorService mayor) {
        this.game = game;
        this.mayor = mayor;
    }

    @PostMapping("/api/internal/game/city-application")
    public Reply apply(@RequestBody Request request) {
        if (!game.serverId().equals(request.serverId())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if (request.actor() == null || request.city() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        try {
            return new Reply(mayor.applyToOpening(request.actor(), request.city()) ? "ok" : "pending");
        } catch (AccountFailure failure) {
            return new Reply(switch (failure.getMessage()) {
                case "CITY_UNAVAILABLE" -> "closed";
                case "ALREADY_MEMBER" -> "membership";
                case "RATE_LIMITED" -> "busy";
                default -> "unavailable";
            });
        }
    }
}

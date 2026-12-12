package dev.createserver.backend.api;

import dev.createserver.backend.account.PasswordResetService;
import org.springframework.web.bind.annotation.*;

@RestController
public class PasswordResetController {
    private final PasswordResetService resets;

    public PasswordResetController(PasswordResetService resets) {
        this.resets = resets;
    }

    @PostMapping("/api/auth/password-reset")
    public PasswordResetService.Started start(@RequestBody Start request) {
        return resets.start(request.username());
    }

    @PostMapping("/api/internal/telegram/password-reset/code")
    public PasswordResetService.Code code(@RequestBody TelegramProof request) {
        return resets.code(request.token(), request.telegramUserId());
    }

    @PostMapping("/api/auth/password-reset/complete")
    public Completed complete(@RequestBody Completion request) {
        resets.complete(request.launcherToken(), request.code(), request.password());
        return new Completed("PASSWORD_RESET");
    }

    public record Start(String username) {}
    public record Completed(String status) {}
    public record TelegramProof(String token, long telegramUserId) {
        @Override public String toString() { return "TelegramProof[redacted]"; }
    }
    public record Completion(String launcherToken, String code, String password) {
        @Override public String toString() { return "Completion[redacted]"; }
    }
}

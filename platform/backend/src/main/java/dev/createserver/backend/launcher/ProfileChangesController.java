package dev.createserver.backend.launcher;

import dev.createserver.backend.account.*;
import dev.createserver.backend.game.PlayerNames;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth/devices/{id}/profile")
public class ProfileChangesController {
    private final DeviceService devices;
    private final JdbcTemplate db;
    private final Clock clock;
    private final PasswordEncoder encoder;
    private final RateLimits limits;

    public ProfileChangesController(DeviceService devices, JdbcTemplate db, Clock clock,
                                    PasswordEncoder encoder, RateLimits limits) {
        this.devices = devices;
        this.db = db;
        this.clock = clock;
        this.encoder = encoder;
        this.limits = limits;
    }

    public record Rename(UUID owner, String nickname) {}
    public record Password(UUID owner, String currentPassword, String newPassword) {
        @Override public String toString() { return "Password[redacted]"; }
    }
    public record Changed(String nickname, Instant nextRenameAt) {}

    @ExceptionHandler(AccountFailure.class)
    public ResponseEntity<Map<String,String>> failure(AccountFailure error) {
        return ResponseEntity.status(error.status()).cacheControl(CacheControl.noStore())
            .body(Map.of("code", error.getMessage()));
    }

    private UUID owner(UUID id, String auth, UUID expected) {
        var account = devices.authenticate(id, auth.startsWith("Bearer ") ? auth.substring(7) : "");
        if (!account.platformUserId().equals(expected)) throw new AccountFailure(403, "INVALID_DEVICE");
        return account.platformUserId();
    }

    @PostMapping("/nickname")
    @Transactional
    public ResponseEntity<Changed> nickname(@PathVariable UUID id,
            @RequestHeader(value="Authorization", defaultValue="") String auth, @RequestBody Rename body) {
        UUID user = owner(id, auth, body.owner());
        String nickname = body.nickname();
        if (nickname == null || !nickname.matches("[A-Za-z0-9_]{3,16}") ||
                nickname.matches("(?i)cs[a-z0-9]{14}")) throw new AccountFailure(400,"INVALID_NICKNAME");
        if (!limits.allow("rename:" + user, 10, Duration.ofMinutes(5))) throw new AccountFailure(429,"RATE_LIMITED");
        var rows = db.query("""
            SELECT current_name, next_rename_at FROM minecraft_identity WHERE platform_user_id=? FOR UPDATE
            """, (rs,i) -> new Changed(rs.getString(1), rs.getTimestamp(2) == null ? null : rs.getTimestamp(2).toInstant()), user);
        if (rows.isEmpty()) throw new AccountFailure(409,"NO_CHARACTER");
        var current = rows.getFirst();
        if (current.nickname().equals(nickname)) return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(current);
        Instant now = clock.instant();
        if (current.nextRenameAt() != null && now.isBefore(current.nextRenameAt())) {
            throw new AccountFailure(409,"RENAME_COOLDOWN");
        }
        PlayerNames.reserve(db, user, nickname);
        Instant next = now.atZone(ZoneOffset.UTC).plusMonths(1).toInstant().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
        db.update("UPDATE minecraft_identity SET current_name=?, next_rename_at=? WHERE platform_user_id=?",
                nickname, Timestamp.from(next), user);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Changed(nickname, next));
    }

    @PostMapping("/password")
    @Transactional
    public ResponseEntity<Void> password(@PathVariable UUID id,
            @RequestHeader(value="Authorization", defaultValue="") String auth, @RequestBody Password body) {
        UUID user = owner(id, auth, body.owner());
        if (!limits.allow("profile-password:" + user, 5, Duration.ofMinutes(5))) throw new AccountFailure(429,"RATE_LIMITED");
        AccountService.validatePassword(body.newPassword());
        String hash = db.queryForObject("SELECT password_hash FROM account_credentials WHERE platform_user_id=? FOR UPDATE",
                String.class, user);
        String current = body.currentPassword();
        if (current == null || current.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72 ||
                !encoder.matches(current, hash)) throw new AccountFailure(400,"INCORRECT_PASSWORD");
        if (current.equals(body.newPassword())) throw new AccountFailure(400,"PASSWORD_UNCHANGED");
        db.update("UPDATE account_credentials SET password_hash=? WHERE platform_user_id=?",
                encoder.encode(body.newPassword()), user);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}

package dev.createserver.backend.account;

import java.sql.Timestamp;
import java.time.*;
import java.util.Locale;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PasswordResetService {
    private static final Duration LIFETIME = Duration.ofMinutes(10);
    private final JdbcTemplate db;
    private final PasswordEncoder passwords;
    private final AccountSettings settings;
    private final RateLimits limits;
    private final Clock clock;

    public PasswordResetService(JdbcTemplate db, PasswordEncoder passwords, AccountSettings settings,
                                RateLimits limits, Clock clock) {
        this.db = db;
        this.passwords = passwords;
        this.settings = settings;
        this.limits = limits;
        this.clock = clock;
    }

    @Transactional
    public Started start(String username) {
        if (username == null || !username.matches("[A-Za-z][A-Za-z0-9_]{2,31}")) {
            throw new AccountFailure(400, "INVALID_USERNAME");
        }
        String bot = settings.telegramBotUsername();
        if (bot == null || !bot.matches("[A-Za-z0-9_]{5,32}") ||
                settings.botBackendSecret() == null || settings.botBackendSecret().length() < 32) {
            throw new AccountFailure(503, "VERIFICATION_NOT_CONFIGURED");
        }
        String login = username.toLowerCase(Locale.ROOT);
        Instant now = clock.instant();
        Instant expiresAt = now.plus(LIFETIME);
        String telegramToken = Secrets.token();
        String launcherToken = Secrets.token();
        Owner owner = owner(login);
        db.update("DELETE FROM password_reset WHERE expires_at <= ?", Timestamp.from(now));
        db.update("""
                INSERT INTO password_reset(telegram_hash, launcher_hash, username, telegram_user_id, password_fingerprint, expires_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """, Secrets.hash(telegramToken), Secrets.hash(launcherToken), login,
                owner == null ? null : owner.telegramId(), owner == null ? null : Secrets.hash(owner.passwordHash()),
                Timestamp.from(expiresAt));
        return new Started(launcherToken, "https://t.me/" + bot + "?start=pw_" + telegramToken, expiresAt);
    }

    @Transactional(readOnly = true)
    public Code code(String token, long telegramUserId) {
        if (!Secrets.isToken(token) || telegramUserId <= 0) throw invalid();
        Reset reset = find("telegram_hash", Secrets.hash(token));
        if (reset.telegramId() == null || reset.telegramId() != telegramUserId) throw invalid();
        requireCurrentOwner(reset);
        String code = codeFor(reset);
        return new Code(reset.username(), code.substring(0, 5) + "-" + code.substring(5));
    }

    @Transactional
    public void complete(String token, String code, String password) {
        if (!Secrets.isToken(token)) throw invalid();
        String launcherHash = Secrets.hash(token);
        Reset reset = find("launcher_hash", launcherHash);
        if (!limits.allow("password-reset:" + launcherHash, 6, LIFETIME)) {
            throw new AccountFailure(429, "RATE_LIMITED");
        }
        if (code == null || code.length() > 32 ||
                !Secrets.equal(codeFor(reset), code.strip().replace("-", "").toUpperCase(Locale.ROOT))) {
            throw invalid();
        }
        AccountService.validatePassword(password);
        Owner owner = requireCurrentOwner(reset);
        String newHash = passwords.encode(password);
        Timestamp now = Timestamp.from(clock.instant());
        if (db.update("DELETE FROM password_reset WHERE launcher_hash = ? AND expires_at > ?", launcherHash, now) != 1 ||
                db.update("""
                    UPDATE account_credentials SET password_hash = ?
                    WHERE platform_user_id = ? AND password_hash = ?
                    AND EXISTS (SELECT 1 FROM platform_user WHERE id = ? AND status = 'ACTIVE')
                    AND EXISTS (SELECT 1 FROM telegram_identity WHERE platform_user_id = ? AND telegram_user_id = ?)
                    """, newHash, owner.userId(), owner.passwordHash(), owner.userId(), owner.userId(), owner.telegramId()) != 1) {
            throw invalid();
        }
        db.update("UPDATE trusted_device SET state = 'REVOKED', revoked_at = ? WHERE platform_user_id = ? AND state <> 'REVOKED'",
                now, owner.userId());
    }

    private Reset find(String column, String hash) {
        return db.query("""
                SELECT telegram_hash, username, telegram_user_id, password_fingerprint
                FROM password_reset WHERE %s = ? AND expires_at > ?
                """.formatted(column), (row, index) -> new Reset(row.getString(1), row.getString(2),
                row.getObject(3, Long.class), row.getString(4)), hash, Timestamp.from(clock.instant()))
                .stream().findFirst().orElseThrow(PasswordResetService::invalid);
    }

    private Owner requireCurrentOwner(Reset reset) {
        Owner owner = owner(reset.username());
        if (owner == null || reset.telegramId() == null || owner.telegramId() != reset.telegramId() ||
                !Secrets.equal(Secrets.hash(owner.passwordHash()), reset.passwordFingerprint())) throw invalid();
        return owner;
    }

    private Owner owner(String username) {
        return db.query("""
                SELECT c.platform_user_id, c.password_hash, t.telegram_user_id
                FROM account_credentials c JOIN platform_user u ON u.id = c.platform_user_id
                JOIN telegram_identity t ON t.platform_user_id = c.platform_user_id
                WHERE c.username = ? AND u.status = 'ACTIVE'
                """, (row, index) -> new Owner(row.getObject(1, UUID.class), row.getString(2), row.getLong(3)), username)
                .stream().findFirst().orElse(null);
    }

    private String codeFor(Reset reset) {
        return Secrets.keyedHash("password-reset-code-v1", reset.telegramHash(), settings.botBackendSecret())
                .substring(0, 10).toUpperCase(Locale.ROOT);
    }

    private static AccountFailure invalid() {
        return new AccountFailure(400, "INVALID_PASSWORD_RESET");
    }

    private record Owner(UUID userId, String passwordHash, long telegramId) {}
    private record Reset(String telegramHash, String username, Long telegramId, String passwordFingerprint) {}
    public record Started(String launcherToken, String telegramDeepLink, Instant expiresAt) {
        @Override public String toString() { return "PasswordReset.Started[redacted]"; }
    }
    public record Code(String username, String code) {
        @Override public String toString() { return "PasswordReset.Code[redacted]"; }
    }
}

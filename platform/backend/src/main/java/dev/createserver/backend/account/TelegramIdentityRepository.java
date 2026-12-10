package dev.createserver.backend.account;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TelegramIdentityRepository extends JpaRepository<TelegramIdentity, Long> {
    // A user-assigned Telegram ID must only ever be inserted during confirmation.
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query(value = """
        INSERT INTO telegram_identity(telegram_user_id, platform_user_id, current_username, verified_at)
        VALUES (:id, :owner, :username, :at)
        """, nativeQuery = true)
    void insertBinding(@org.springframework.data.repository.query.Param("id") long id,
        @org.springframework.data.repository.query.Param("owner") UUID owner,
        @org.springframework.data.repository.query.Param("username") String username,
        @org.springframework.data.repository.query.Param("at") java.time.Instant at);

    boolean existsByPlatformUserId(UUID platformUserId);
}

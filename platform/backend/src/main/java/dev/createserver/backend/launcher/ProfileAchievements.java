package dev.createserver.backend.launcher;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** Public award IDs only. Registration belongs to the account, not to a nickname or device. */
final class ProfileAchievements {
    private static final Instant ALPHA_END = LocalDate.of(2026, 12, 12)
            .atStartOfDay(ZoneId.of("Europe/Minsk")).toInstant();

    private ProfileAchievements() {}

    static List<String> forRegistration(Instant registeredAt) {
        return registeredAt != null && registeredAt.isBefore(ALPHA_END)
                ? List.of("alpha_player") : List.of();
    }

    static List<String> forCharacter(JdbcTemplate db, UUID character) {
        return db.query("""
                SELECT u.created_at FROM minecraft_identity m
                JOIN platform_user u ON u.id = m.platform_user_id
                WHERE m.minecraft_uuid = ?
                """, (row, index) -> forRegistration(row.getTimestamp(1).toInstant()), character)
                .stream().findFirst().orElseGet(List::of);
    }
}

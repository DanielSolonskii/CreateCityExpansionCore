package dev.createserver.backend.report;

import com.zaxxer.hikari.HikariDataSource;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

class ReportTopicMigrationTest {
    @Test void upgradesExistingClosedAndOpenReportsOnlyOnce() {
        try (var connection = new HikariDataSource()) {
            connection.setJdbcUrl("jdbc:h2:mem:topic-" + UUID.randomUUID() + ";MODE=PostgreSQL");
            connection.setUsername("sa");
            verifyUpgrade(connection);
        }
    }

    private void verifyUpgrade(HikariDataSource connection) {
        Flyway.configure().locations("classpath:h2-migrations").dataSource(connection).target("14").load().migrate();
        var db = new JdbcTemplate(connection);
        var user = UUID.randomUUID();
        var minecraft = UUID.randomUUID();
        var closed = UUID.randomUUID();
        var open = UUID.randomUUID();
        var old = Timestamp.from(Instant.parse("2025-01-01T00:00:00Z"));
        var newer = Timestamp.from(old.toInstant().plusSeconds(120));
        db.update("INSERT INTO platform_user(id,status,created_at,updated_at) VALUES(?,'ACTIVE',?,?)", user, old, old);
        db.update("INSERT INTO minecraft_identity(minecraft_uuid,platform_user_id,current_name) VALUES(?,?,'MinecraftName')",
            minecraft, user);
        for (var id : java.util.List.of(closed, open)) {
            var created = id.equals(closed) ? old : newer;
            db.update("""
                INSERT INTO player_report (id, platform_user_id, minecraft_uuid, username, server_id, text,
                    dimension,x,y,z,occurred_at,created_at,updated_at,request_hash,status)
                VALUES (?,?,?,'account_name','test','Original report','minecraft:overworld',0,0,0,?,?,?,?,?)
                """, id, user, minecraft, created, created, created, "hash", id.equals(closed) ? "CLOSED" : "OPEN");
        }

        Flyway latest = Flyway.configure().locations("classpath:h2-migrations").dataSource(connection).load();
        latest.migrate();
        latest.migrate();
        assertThat(db.queryForList("SELECT report_id FROM report_topic_delivery ORDER BY created_at, report_id", UUID.class))
            .containsExactly(closed, open);
        assertThat(db.queryForList("SELECT DISTINCT player FROM report_topic_delivery", String.class))
            .containsExactly("MinecraftName");
    }
}

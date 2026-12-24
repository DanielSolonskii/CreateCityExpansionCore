package dev.createserver.backend.report;

import dev.createserver.backend.account.AccountFailure;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/internal/report-topic")
public class ReportTopicController {
    private final JdbcTemplate db;
    private final Clock clock;
    private final ReportSettings settings;
    private final ReportThreads threads;

    public ReportTopicController(JdbcTemplate db, Clock clock, ReportSettings settings, ReportThreads threads) {
        this.threads = threads;
        this.db = db;
        this.clock = clock;
        this.settings = settings;
    }

    public record Head(long thread, UUID reportId, String state, boolean ready) {}
    public record Claim(long thread, UUID reportId) {}
    public record Delivery(UUID id, String player, String text, UUID attempt) {}
    public record Outcome(UUID attempt, Long messageId, Integer retrySeconds) {}
    public record Destination(long admin, long thread) {}
    public record Submission(long userId, long messageId, String player, String text) {}
    public record Receipt(UUID id, boolean cooldown) {}

    @ExceptionHandler(AccountFailure.class)
    public org.springframework.http.ResponseEntity<Void> rejected(AccountFailure failure) {
        return org.springframework.http.ResponseEntity.status(failure.status()).build();
    }

    @GetMapping("/head")
    public Head head() {
        return db.queryForObject("""
            SELECT d.thread_id, q.report_id, q.state, d.next_send_at, game.text
            FROM report_topic_destination d LEFT JOIN report_topic_delivery q ON q.report_id = (
                SELECT report_id FROM report_topic_delivery WHERE state <> 'DELIVERED'
                ORDER BY created_at, report_id LIMIT 1
            ) LEFT JOIN player_report game ON game.id=q.report_id WHERE d.id=1
            """, (r, n) -> new Head(threads.resolve(r.getLong(1), r.getString(5)), r.getObject(2, UUID.class), r.getString(3),
                !r.getTimestamp(4).toInstant().isAfter(clock.instant())));
    }

    @PostMapping("/claim")
    @Transactional
    public List<Delivery> claim(@RequestBody Claim request) {
        lockDestination();
        Head head = head();
        if (!head.ready() || head.thread() != request.thread() || !"PENDING".equals(head.state())
            || !head.reportId().equals(request.reportId())) return List.of();

        // A crash before receiving the acknowledgement must leave the row for reconciliation.
        UUID attempt = UUID.randomUUID();
        db.update("""
            UPDATE report_topic_delivery SET state='RECONCILE', attempt=?, attempted_at=?
            WHERE report_id=?
            """, attempt, Timestamp.from(clock.instant()), head.reportId());
        return db.query("SELECT report_id, player, body FROM report_topic_delivery WHERE report_id=?",
            (r, n) -> new Delivery(r.getObject(1, UUID.class), r.getString(2), r.getString(3), attempt), head.reportId());
    }

    @PostMapping("/{id}/outcome")
    @Transactional
    public void outcome(@PathVariable UUID id, @RequestBody Outcome result) {
        lockDestination();
        int updated;
        if (result.attempt() == null) throw new AccountFailure(400, "INVALID_REPORT_TOPIC_OUTCOME");
        if (result.messageId() != null && result.messageId() > 0 && result.retrySeconds() == null) {
            updated = db.update("""
                UPDATE report_topic_delivery SET state='DELIVERED', message_id=?
                WHERE report_id=? AND attempt=? AND (state='RECONCILE' OR message_id=?)
                """, result.messageId(), id, result.attempt(), result.messageId());
        } else if (result.messageId() == null && result.retrySeconds() != null
            && result.retrySeconds() >= 4 && result.retrySeconds() <= 86400) {
            updated = db.update("""
                UPDATE report_topic_delivery SET state='PENDING', attempt=NULL, attempted_at=NULL
                WHERE report_id=? AND attempt=? AND state='RECONCILE'
                """, id, result.attempt());
        } else throw new AccountFailure(400, "INVALID_REPORT_TOPIC_OUTCOME");

        if (updated != 1) throw new AccountFailure(409, "REPORT_TOPIC_ATTEMPT_CHANGED");
        int delay = result.retrySeconds() == null ? 4 : result.retrySeconds();
        db.update("UPDATE report_topic_destination SET next_send_at=? WHERE id=1",
            Timestamp.from(clock.instant().plusSeconds(delay)));
    }

    @PostMapping("/destination")
    @Transactional
    public void destination(@RequestBody Destination request) {
        settings.require(request.admin());
        if (request.thread() <= 0) throw new AccountFailure(400, "INVALID_REPORT_TOPIC");
        long old = lockDestination();
        if (old == request.thread()) return;
        if (Boolean.TRUE.equals(db.queryForObject(
            "SELECT EXISTS(SELECT 1 FROM report_topic_delivery WHERE state <> 'PENDING')", Boolean.class)))
            throw new AccountFailure(409, "REPORT_TOPIC_ALREADY_USED");
        db.update("UPDATE report_topic_destination SET thread_id=? WHERE id=1", request.thread());
    }

    @PostMapping("/submit")
    @Transactional
    public Receipt submit(@RequestBody Submission report) {
        if (report.userId() <= 0 || report.messageId() <= 0 || report.player() == null
            || report.player().isBlank() || report.player().length() > 150
            || report.player().chars().anyMatch(Character::isISOControl)
            || report.text() == null || report.text().strip().length() < 5 || report.text().length() > 1000
            || report.text().chars().anyMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\t'))
            throw new AccountFailure(400, "INVALID_TELEGRAM_REPORT");

        lockDestination();
        var previous = db.query("""
            SELECT report_id FROM report_topic_delivery WHERE telegram_user_id=? AND source_message_id=?
            """, (r, n) -> r.getObject(1, UUID.class), report.userId(), report.messageId());
        if (!previous.isEmpty()) return new Receipt(previous.getFirst(), false);

        var now = clock.instant();
        int recent = db.queryForObject("""
            SELECT COUNT(*) FROM report_topic_delivery WHERE telegram_user_id=? AND created_at>?
            """, Integer.class, report.userId(), Timestamp.from(now.minusSeconds(60)));
        if (recent > 0) return new Receipt(null, true);

        var names = db.query("""
            SELECT m.current_name FROM telegram_identity t JOIN minecraft_identity m USING (platform_user_id)
            WHERE t.telegram_user_id=?
            """, (r, n) -> r.getString(1), report.userId());
        UUID id = UUID.randomUUID();
        db.update("""
            INSERT INTO report_topic_delivery (report_id, player, body, created_at, telegram_user_id, source_message_id)
            VALUES (?, ?, ?, ?, ?, ?)
            """, id, names.isEmpty() ? report.player() : names.getFirst(), report.text(),
            Timestamp.from(now), report.userId(), report.messageId());
        return new Receipt(id, false);
    }

    private long lockDestination() {
        return db.queryForObject("SELECT thread_id FROM report_topic_destination WHERE id=1 FOR UPDATE", Long.class);
    }
}

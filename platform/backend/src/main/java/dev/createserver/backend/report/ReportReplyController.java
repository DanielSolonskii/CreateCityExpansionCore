package dev.createserver.backend.report;

import dev.createserver.backend.account.AccountFailure;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/internal/report-topic/replies")
public class ReportReplyController {
    private final JdbcTemplate db;
    private final Clock clock;
    private final ReportSettings admins;

    public ReportReplyController(JdbcTemplate db, Clock clock, ReportSettings admins) {
        this.db = db;
        this.clock = clock;
        this.admins = admins;
    }

    public record Draft(long admin, long thread, long card, long source, String text) {}
    public record Preview(UUID id, String player, String state) {}
    public record Decision(long admin, long thread, boolean send) {}
    public record Delivery(String state, Long recipient, String text) {}
    public record Result(long admin, String state) {}
    private record Target(UUID report, String player, long user) {}
    private record Reply(UUID report, long recipient, String body, Instant created, String state) {}

    @ExceptionHandler(AccountFailure.class)
    ResponseEntity<Void> rejected(AccountFailure failure) {
        return ResponseEntity.status(failure.status()).build();
    }

    // Telegram message IDs are unique in the fixed forum, including across its topics.
    private Target target(String column, Object key) {
        var rows = db.query("""
            SELECT d.report_id,d.player,COALESCE(d.telegram_user_id,s.telegram_owner,t.telegram_user_id)
            FROM report_topic_delivery d
            LEFT JOIN support_ticket s ON s.id=d.report_id
            LEFT JOIN player_report r ON r.id=d.report_id
            LEFT JOIN platform_user u ON u.id=r.platform_user_id AND u.status='ACTIVE'
            LEFT JOIN telegram_identity t ON t.platform_user_id=u.id
            WHERE d.state='DELIVERED' AND d.""" + column + "=?",
            (rs,n) -> new Target(rs.getObject(1,UUID.class),rs.getString(2),rs.getLong(3)),key);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    @PostMapping("/draft")
    @Transactional
    public Preview draft(@RequestBody Draft d) {
        admins.require(d.admin());
        if (d.thread() <= 0 || d.source() <= 0 || d.card() <= 0 || d.text() == null || d.text().isBlank()
                || d.text().length() > 3000 || d.text().chars().anyMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\t'))
            throw new AccountFailure(400,"INVALID_REPLY");
        var target = target("message_id", d.card());
        if (target == null) return new Preview(null,null,"UNKNOWN");
        if (target.user() <= 0) return new Preview(null,null,"UNBOUND");
        db.queryForObject("SELECT report_id FROM report_topic_delivery WHERE report_id=? FOR UPDATE",UUID.class,target.report());
        if (db.queryForObject("SELECT COUNT(*) FROM report_reply WHERE source_message_id=?",Integer.class,d.source()) > 0)
            return new Preview(null,null,"DUPLICATE");
        UUID id = UUID.randomUUID();
        db.update("""
            INSERT INTO report_reply(id,report_id,admin_id,thread_id,source_message_id,recipient,body,created_at,state)
            VALUES(?,?,?,?,?,?,?,?,'DRAFT')
            """,id,target.report(),d.admin(),d.thread(),d.source(),target.user(),d.text(),Timestamp.from(clock.instant()));
        return new Preview(id,target.player(),"DRAFT");
    }

    @PostMapping("/{id}/decide")
    @Transactional
    public Delivery decide(@PathVariable UUID id, @RequestBody Decision action) {
        admins.require(action.admin());
        var rows = db.query("""
            SELECT report_id,recipient,body,created_at,state FROM report_reply
            WHERE id=? AND admin_id=? AND thread_id=? FOR UPDATE
            """,(rs,n) -> new Reply(rs.getObject(1,UUID.class),rs.getLong(2),rs.getString(3),
                rs.getTimestamp(4).toInstant(),rs.getString(5)),id,action.admin(),action.thread());
        if (rows.isEmpty()) return new Delivery("DENIED",null,null);
        var reply = rows.getFirst();
        if (!reply.state().equals("DRAFT")) return new Delivery(reply.state(),null,null);
        var current = target("report_id",reply.report());
        String state = !action.send() ? "CANCELLED"
                : !clock.instant().isBefore(reply.created().plusSeconds(600)) || current == null
                || current.user() != reply.recipient() ? "EXPIRED" : "SENDING";
        db.update("UPDATE report_reply SET state=? WHERE id=?",state,id);
        if (!state.equals("SENDING")) return new Delivery(state,null,null);
        return new Delivery("SEND",reply.recipient(),"RE:CREATED · Ответ на обращение #" + reply.report() + "\n\n" + reply.body());
    }

    @PostMapping("/{id}/result")
    @Transactional
    public void result(@PathVariable UUID id, @RequestBody Result result) {
        admins.require(result.admin());
        if (result.state() == null || !Set.of("SENT","FAILED","UNCERTAIN").contains(result.state())
                || db.update("UPDATE report_reply SET state=? WHERE id=? AND admin_id=? AND state='SENDING'",
                    result.state(),id,result.admin()) != 1)
            throw new AccountFailure(409,"INVALID_REPLY_RESULT");
    }
}

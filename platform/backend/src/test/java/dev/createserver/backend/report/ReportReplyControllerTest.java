package dev.createserver.backend.report;

import com.zaxxer.hikari.HikariDataSource;
import dev.createserver.backend.account.AccountFailure;
import java.time.*;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;
import static dev.createserver.backend.report.ReportReplyController.*;

class ReportReplyControllerTest {
    private final HikariDataSource pool = new HikariDataSource();
    private final Clock clock = Clock.systemUTC();
    private final ReportSettings admins = new ReportSettings("11,12");
    private final UUID report = UUID.randomUUID();
    private final Draft draft = new Draft(11,829,42,45,"Ответ <тест>");
    private JdbcTemplate db;
    private ReportReplyController api;

    @BeforeEach void setup() {
        pool.setJdbcUrl("jdbc:h2:mem:reply-" + UUID.randomUUID() + ";MODE=PostgreSQL");
        pool.setUsername("sa");
        Flyway.configure().locations("classpath:h2-migrations").dataSource(pool).load().migrate();
        db = new JdbcTemplate(pool);
        api = new ReportReplyController(db,clock,admins);
        db.update("""
            INSERT INTO report_topic_delivery(report_id,player,body,created_at,telegram_user_id,source_message_id,
                state,attempt,attempted_at,message_id)
            VALUES (?,'Alice','help!',CURRENT_TIMESTAMP,123,2,'DELIVERED',?,CURRENT_TIMESTAMP,42)
            """,report,UUID.randomUUID());
    }
    @AfterEach void close() { pool.close(); }

    @Test void onlyAuthorCanSendOnceInOriginalTopic() {
        var preview = api.draft(draft);
        assertThat(preview.player()).isEqualTo("Alice");
        assertThat(api.draft(draft).state()).isEqualTo("DUPLICATE");
        var id = preview.id();
        assertThatThrownBy(() -> api.decide(id,new Decision(7,829,true))).isInstanceOf(AccountFailure.class);
        assertThat(api.decide(id,new Decision(12,829,true)).state()).isEqualTo("DENIED");
        assertThat(api.decide(id,new Decision(11,99,true)).state()).isEqualTo("DENIED");
        var confirm = new Decision(11,829,true);
        var delivery = api.decide(id,confirm);
        assertThat(delivery.recipient()).isEqualTo(123L);
        assertThat(delivery.text()).contains(report.toString(),draft.text());
        assertThat(api.decide(id,confirm).recipient()).isNull();
        api.result(id,new Result(11,"SENT"));
        assertThat(api.decide(id,confirm)).isEqualTo(new Delivery("SENT",null,null));
    }

    @Test void expiryCancellationAndUnknownCards() {
        assertThat(api.draft(new Draft(11,829,111,46,"test")).state()).isEqualTo("UNKNOWN");
        var first = api.draft(draft).id();
        api.decide(first,new Decision(11,829,false));
        assertThat(api.decide(first,new Decision(11,829,true)).state()).isEqualTo("CANCELLED");
        var second = api.draft(new Draft(11,829,42,47,"test")).id();
        var later = new ReportReplyController(db,Clock.offset(clock,Duration.ofMinutes(11)),admins);
        assertThat(later.decide(second,new Decision(11,829,true)).state()).isEqualTo("EXPIRED");
    }

    @Test void gameReportRequiresActiveUnchangedBinding() {
        db.update("UPDATE report_topic_delivery SET telegram_user_id=NULL,source_message_id=NULL");
        assertThat(api.draft(draft).state()).isEqualTo("UNBOUND");
        UUID user = UUID.randomUUID(), minecraft = UUID.randomUUID();
        db.update("INSERT INTO platform_user(id,status,created_at,updated_at) VALUES(?,'ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",user);
        db.update("INSERT INTO minecraft_identity(minecraft_uuid,platform_user_id,current_name) VALUES(?,?,'Alice')",minecraft,user);
        db.update("""
            INSERT INTO player_report (id,platform_user_id,minecraft_uuid,username,server_id,text,dimension,x,y,z,
                occurred_at,created_at,updated_at,request_hash,status)
            VALUES (?,?,?,'Alice','test','report','world',0,0,0,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,'hash','OPEN')
            """,report,user,minecraft);
        db.update("INSERT INTO telegram_identity(telegram_user_id,platform_user_id,verified_at) VALUES(321,?,CURRENT_TIMESTAMP)",user);
        var id = api.draft(draft).id();
        db.update("DELETE FROM telegram_identity WHERE telegram_user_id=321");
        assertThat(api.decide(id,new Decision(11,829,true)).state()).isEqualTo("EXPIRED");
    }
}

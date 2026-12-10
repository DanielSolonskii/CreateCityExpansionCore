package dev.createserver.backend.launcher;
import dev.createserver.backend.miniapp.CompanionService;
import dev.createserver.backend.account.*;import java.util.*;import java.time.*;import java.sql.Timestamp;
import org.junit.jupiter.api.*;import org.springframework.beans.factory.annotation.Autowired;import org.springframework.boot.test.context.SpringBootTest;import org.springframework.jdbc.core.JdbcTemplate;import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.*;
@SpringBootTest(properties={"GAME_SERVER_ID=launcher-test","spring.datasource.url=jdbc:h2:mem:launcher-social;MODE=PostgreSQL;DB_CLOSE_DELAY=-1","spring.datasource.username=sa","spring.datasource.password=","spring.datasource.driver-class-name=org.h2.Driver"})
@Transactional class LauncherSocialTest {
 @Autowired LauncherSocialController controller;@Autowired JdbcTemplate db;
 UUID owner=UUID.randomUUID(),mc=UUID.randomUUID(),device=UUID.randomUUID();String secret="a".repeat(43);
 @BeforeEach void fixture(){var now=Timestamp.from(Instant.now());db.update("INSERT INTO platform_user(id,status,created_at,updated_at) VALUES(?,'ACTIVE',?,?)",owner,now,now);
 db.update("INSERT INTO account_credentials(platform_user_id,username,password_hash) VALUES(?,'launcherplayer',?)",owner,"t".repeat(60));
 db.update("INSERT INTO minecraft_identity(minecraft_uuid,platform_user_id,current_name) VALUES(?,?,'LauncherPlayer')",mc,owner);
 db.update("INSERT INTO telegram_identity(telegram_user_id,platform_user_id,verified_at) VALUES(12345678,?,?)",owner,now);
 db.update("INSERT INTO trusted_device(id,platform_user_id,label,state,credential_hash,polling_hash,verification_hash,created_at,confirmation_expires_at,trusted_expires_at,approved_at) VALUES(?,?,?,'TRUSTED',?,?,?,?,?,?,?)",device,owner,"Test",Secrets.hash("trusted-device-v1:credential:"+secret),"b".repeat(64),"c".repeat(64),now,Timestamp.from(Instant.now().plusSeconds(60)),Timestamp.from(Instant.now().plusSeconds(900)),now);}

 @Test void ownerAndRevisionAreChecked() {
    var auth="Bearer "+secret;
    var peer=UUID.randomUUID();
    var empty=new LauncherSocialController.Batch("launcher-test",List.of());
    assertThat(controller.view(device,auth).getBody().snapshot()).isNull();
    var job=controller.exchange(empty).get("jobs").getFirst();
    assertThat(job.actor()).isEqualTo(mc);
    var contact=new LauncherSocialController.Contact(peer,"Player","INCOMING",true);
    var snapshot=new LauncherSocialController.Snapshot(job.id(),4,List.of(contact),List.of(),"ok");
    controller.exchange(new LauncherSocialController.Batch("launcher-test",List.of(snapshot)));
    assertThat(controller.view(device,auth).getBody().snapshot().contacts()).containsExactly(contact);
    assertThat(controller.change(device,auth,new LauncherSocialController.Action(peer,"ACCEPT",peer,4)).getStatusCode().value()).isEqualTo(403);
    assertThat(controller.change(device,auth,new LauncherSocialController.Action(owner,"ACCEPT",peer,3)).getStatusCode().value()).isEqualTo(409);
    var action=new LauncherSocialController.Action(owner,"ACCEPT",peer,4);
    assertThat(controller.change(device,auth,action).getStatusCode().value()).isEqualTo(204);
    assertThat(controller.change(device,auth,action).getStatusCode().value()).isEqualTo(409);
    var accept=controller.exchange(empty).get("jobs").getFirst();
    assertThat(accept.actor()).isEqualTo(mc);
    assertThat(accept.target()).isEqualTo(peer);
    assertThat(accept.kind()).isEqualTo("ACCEPT");
    assertThat(controller.view(device,auth).getBody().pending()).isTrue();
 }
 @Test void rejectsWrongDeviceAndServer() {
    assertThatThrownBy(() -> controller.view(device,"")).isInstanceOf(AccountFailure.class);
    assertThatThrownBy(() -> controller.exchange(new LauncherSocialController.Batch("other",List.of())))
       .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
 }
}

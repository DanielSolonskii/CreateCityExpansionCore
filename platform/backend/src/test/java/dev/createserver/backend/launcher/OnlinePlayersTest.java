package dev.createserver.backend.launcher;
import dev.createserver.backend.miniapp.CompanionService;
import dev.createserver.backend.account.*;import java.util.*;import java.time.*;import java.sql.Timestamp;
import org.junit.jupiter.api.*;import org.springframework.beans.factory.annotation.Autowired;import org.springframework.boot.test.context.SpringBootTest;import org.springframework.jdbc.core.JdbcTemplate;import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.*;
@SpringBootTest(properties={"GAME_SERVER_ID=launcher-test","spring.datasource.url=jdbc:h2:mem:online-players;MODE=PostgreSQL;DB_CLOSE_DELAY=-1","spring.datasource.username=sa","spring.datasource.password=","spring.datasource.driver-class-name=org.h2.Driver"})
@Transactional class OnlinePlayersTest {
 @Autowired OnlinePlayersController controller;@Autowired JdbcTemplate db;
 UUID owner=UUID.randomUUID(),mc=UUID.randomUUID(),device=UUID.randomUUID();String secret="a".repeat(43);
 @BeforeEach void fixture(){var now=Timestamp.from(Instant.now());db.update("INSERT INTO platform_user(id,status,created_at,updated_at) VALUES(?,'ACTIVE',?,?)",owner,now,now);
 db.update("INSERT INTO account_credentials(platform_user_id,username,password_hash) VALUES(?,'launcherplayer',?)",owner,"t".repeat(60));
 db.update("INSERT INTO minecraft_identity(minecraft_uuid,platform_user_id,current_name) VALUES(?,?,'LauncherPlayer')",mc,owner);
 db.update("INSERT INTO telegram_identity(telegram_user_id,platform_user_id,verified_at) VALUES(12345678,?,?)",owner,now);
 db.update("INSERT INTO trusted_device(id,platform_user_id,label,state,credential_hash,polling_hash,verification_hash,created_at,confirmation_expires_at,trusted_expires_at,approved_at) VALUES(?,?,?,'TRUSTED',?,?,?,?,?,?,?)",device,owner,"Test",Secrets.hash("trusted-device-v1:credential:"+secret),"b".repeat(64),"c".repeat(64),now,Timestamp.from(Instant.now().plusSeconds(60)),Timestamp.from(Instant.now().plusSeconds(900)),now);}
 @Test void httpAuthFailureIs401RatherThan500()throws Exception{
 var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(controller).build();
 mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/auth/devices/"+device+"/players/profile").header("Authorization","Bearer "+"z".repeat(43)))
 .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized());
 }
 @Test void onlyLiveIdentitiesAreVisible(){
 var now=Instant.now();var t=Timestamp.from(now);
 db.update("INSERT INTO server_bridge_boot(boot_id,server_id,started_at,revision,observed_at,received_at,online,uptime_seconds,players,max_players,minecraft_version,ccec_version,server_version,dropped_events) VALUES(?,'launcher-test',?,1,?,?,TRUE,60,?,15,'1.21.1','1.0.1','test',0)",UUID.randomUUID(),Timestamp.from(now.minusSeconds(60)),t,t,mc.toString());

    var auth="Bearer "+secret;
    var registration=Timestamp.from(Instant.parse("2026-12-10T12:00:00Z"));
    db.update("UPDATE platform_user SET created_at=?,updated_at=? WHERE id=?",registration,registration,owner);
    var response=controller.players(device,null,auth);
    assertThat(response.getBody().achievements()).isEmpty();
    assertThat(controller.players(device,mc,auth).getBody().achievements()).containsExactly("alpha_player");
    assertThat(controller.players(device,UUID.randomUUID(),auth).getBody().achievements()).isEmpty();
    assertThat(response.getHeaders().getCacheControl()).contains("no-store");
    var json=tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(response.getBody());
    assertThat(json).contains("LauncherPlayer").doesNotContain(owner.toString(),"about","playTicks","telegram");
    assertThat(controller.players(device,UUID.randomUUID(),auth).getBody().players()).isEmpty();
    db.update("UPDATE server_bridge_boot SET observed_at=?",Timestamp.from(now.minusSeconds(120)));
    var stale=controller.players(device,null,auth).getBody();
    assertThat(stale.state()).isEqualTo("UNKNOWN");
    assertThat(stale.players()).isEmpty();
 }
}

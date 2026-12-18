package dev.createserver.backend.launcher;
import dev.createserver.backend.launcher.LauncherChatController.*;
import dev.createserver.backend.account.*;import java.util.*;import java.time.*;import java.sql.Timestamp;
import org.junit.jupiter.api.*;import org.springframework.beans.factory.annotation.Autowired;import org.springframework.boot.test.context.SpringBootTest;import org.springframework.jdbc.core.JdbcTemplate;import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
@SpringBootTest(properties={"GAME_SERVER_ID=launcher-test","spring.datasource.url=jdbc:h2:mem:launcher-chat;MODE=PostgreSQL;DB_CLOSE_DELAY=-1","spring.datasource.username=sa","spring.datasource.password=","spring.datasource.driver-class-name=org.h2.Driver"})
@Transactional class LauncherChatTest {
 @Autowired LauncherChatController controller;@Autowired JdbcTemplate db;
 UUID owner=UUID.randomUUID(),mc=UUID.randomUUID(),device=UUID.randomUUID();String secret="a".repeat(43);
 @BeforeEach void fixture(){var now=Timestamp.from(Instant.now());db.update("INSERT INTO platform_user(id,status,created_at,updated_at) VALUES(?,'ACTIVE',?,?)",owner,now,now);
 db.update("INSERT INTO account_credentials(platform_user_id,username,password_hash) VALUES(?,'launcherplayer',?)",owner,"t".repeat(60));
 db.update("INSERT INTO minecraft_identity(minecraft_uuid,platform_user_id,current_name) VALUES(?,?,'LauncherPlayer')",mc,owner);
 db.update("INSERT INTO telegram_identity(telegram_user_id,platform_user_id,verified_at) VALUES(12345678,?,?)",owner,now);
 db.update("INSERT INTO trusted_device(id,platform_user_id,label,state,credential_hash,polling_hash,verification_hash,created_at,confirmation_expires_at,trusted_expires_at,approved_at) VALUES(?,?,?,'TRUSTED',?,?,?,?,?,?,?)",device,owner,"Test",Secrets.hash("trusted-device-v1:credential:"+secret),"b".repeat(64),"c".repeat(64),now,Timestamp.from(Instant.now().plusSeconds(60)),Timestamp.from(Instant.now().plusSeconds(900)),now);}

 @Test void httpRoundTripPreservesEmojiAndReactionIds() throws Exception {
    var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(controller).build();
    var pending = mvc.perform(post("/api/auth/devices/"+device+"/chat")
        .header("Authorization","Bearer "+secret).contentType("application/json")
        .content("""
        {"owner":"%s","op":"LIST","type":"direct","target":null,"page":0}
        """.formatted(owner))).andExpect(request().asyncStarted()).andReturn();
    var job = controller.exchange(new Batch("launcher-test",List.of())).get("jobs").getFirst();
    mvc.perform(post("/api/internal/game/launcher-chat").contentType("application/json")
        .content("""
        {"serverId":"launcher-test","results":[{"id":"%s","actor":"%s","result":"ok","rooms":[],
        "messages":[{"id":"987654321012345678","text":"Привет 🚂","reactions":[{"emoji":"🔥","count":1,"mine":true}]}],"older":false}]}
        """.formatted(job.id(),mc))).andExpect(status().isOk());
    var response = mvc.perform(asyncDispatch(pending)).andExpect(status().isOk()).andReturn().getResponse();
    assertThat(response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8))
        .contains("Привет 🚂","🔥","987654321012345678",mc.toString());
 }

 @Test void deviceOwnsActorAndOnlyMatchingJobCanComplete() {
    var auth = "Bearer "+secret;
    var request = new Action(owner,"LIST","direct",null,null,"",List.of(),0);
    var empty = new Batch("launcher-test",List.of());
    var result = controller.chat(device,auth,request);
    var job = controller.exchange(empty).get("jobs").getFirst();
    assertThat(job.actor()).isEqualTo(mc);
    assertThat(controller.exchange(empty).get("jobs")).isEmpty();
    assertThatThrownBy(()->controller.chat(device,auth,request)).hasMessageContaining("429");
    var other = UUID.randomUUID();
    controller.exchange(new Batch("launcher-test",List.of(
        new Reply(job.id(),other,"ok",List.of(),List.of(),false,null),
        new Reply(other,mc,"ok",List.of(),List.of(),false,null))));
    assertThat(result).isNotDone();
    var reply = new Reply(job.id(),mc,"ok",List.of(),List.of(Map.of("text","тест 🚂")),false,null);
    controller.exchange(new Batch("launcher-test",List.of(reply)));
    assertThat(result.join().getBody()).isEqualTo(reply);
    assertThat(result.join().getHeaders().getCacheControl()).contains("no-store");
 }

 @Test void rejectsForeignOwnersAndBadCommands() {
    var auth = "Bearer "+secret;
    assertThatThrownBy(()->controller.chat(device,auth,
        new Action(UUID.randomUUID(),"LIST","direct",null,null,"",List.of(),0))).hasMessageContaining("403");
    assertThatThrownBy(()->controller.chat(device,auth,
        new Action(owner,"CREATE","group",null,null,"team",List.of(mc),0))).hasMessageContaining("400");
    assertThatThrownBy(()->controller.chat(device,auth,
        new Action(owner,"SEND","direct",mc,null,"hello",List.of(),0))).hasMessageContaining("400");
    assertThatThrownBy(()->controller.exchange(new Batch("other-server",List.of()))).hasMessageContaining("400");
 }
}

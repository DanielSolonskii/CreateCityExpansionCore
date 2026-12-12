package dev.createserver.backend.launcher;
import dev.createserver.backend.miniapp.CompanionService;
import dev.createserver.backend.account.*;import java.util.*;import java.time.*;import java.sql.Timestamp;
import org.junit.jupiter.api.*;import org.springframework.beans.factory.annotation.Autowired;import org.springframework.boot.test.context.SpringBootTest;import org.springframework.jdbc.core.JdbcTemplate;import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.*;
@SpringBootTest(properties={"GAME_SERVER_ID=launcher-test","spring.datasource.url=jdbc:h2:mem:launcher-skin;MODE=PostgreSQL;DB_CLOSE_DELAY=-1","spring.datasource.username=sa","spring.datasource.password=","spring.datasource.driver-class-name=org.h2.Driver"})
@Transactional class LauncherSkinTest {
 @Autowired LauncherSkinController controller;@Autowired JdbcTemplate db;
 UUID owner=UUID.randomUUID(),mc=UUID.randomUUID(),device=UUID.randomUUID();String secret="a".repeat(43);
 @BeforeEach void fixture(){var now=Timestamp.from(Instant.now());db.update("INSERT INTO platform_user(id,status,created_at,updated_at) VALUES(?,'ACTIVE',?,?)",owner,now,now);
 db.update("INSERT INTO account_credentials(platform_user_id,username,password_hash) VALUES(?,'launcherplayer',?)",owner,"t".repeat(60));
 db.update("INSERT INTO minecraft_identity(minecraft_uuid,platform_user_id,current_name) VALUES(?,?,'LauncherPlayer')",mc,owner);
 db.update("INSERT INTO telegram_identity(telegram_user_id,platform_user_id,verified_at) VALUES(12345678,?,?)",owner,now);
 db.update("INSERT INTO trusted_device(id,platform_user_id,label,state,credential_hash,polling_hash,verification_hash,created_at,confirmation_expires_at,trusted_expires_at,approved_at) VALUES(?,?,?,'TRUSTED',?,?,?,?,?,?,?)",device,owner,"Test",Secrets.hash("trusted-device-v1:credential:"+secret),"b".repeat(64),"c".repeat(64),now,Timestamp.from(Instant.now().plusSeconds(60)),Timestamp.from(Instant.now().plusSeconds(900)),now);}

 @Autowired LauncherProfileController profiles;
 @Test void roundTripAndReset() throws Exception {
    var auth="Bearer "+secret;
    byte[] pixels=new byte[16384];
    new Random(12).nextBytes(pixels);
    var raw=Base64.getEncoder().encodeToString(pixels);
    controller.change(device,auth,new LauncherSkinController.Change(owner,mc,raw,true,false));
    var skin=profiles.profile(device,auth).getBody().customSkin();
    assertThat(skin.slim()).isTrue();
    var lookup=new LauncherSkinController.Lookup("launcher-test",mc);
    assertThat(controller.lookup(lookup).get("skin")).isEqualTo(skin);
    var png=Base64.getDecoder().decode(skin.png());
    var image=javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(png));
    assertThat(image.getWidth()).isEqualTo(64);
    assertThat(image.getRGB(8,8)>>>24).isEqualTo(255);
    assertThat(image.getRGB(40,8)>>>24).isEqualTo(pixels[(8*64+40)*4+3]&255);
    controller.change(device,auth,new LauncherSkinController.Change(owner,mc,null,false,true));
    assertThat(controller.lookup(lookup)).isEmpty();
    assertThat(profiles.profile(device,auth).getBody().customSkin()).isNull();
 }
 @Test void rejectsForeignTargetsAndBadData() {
    var auth="Bearer "+secret;
    for (var body:List.of(new LauncherSkinController.Change(owner,UUID.randomUUID(),null,false,true),
        new LauncherSkinController.Change(UUID.randomUUID(),mc,null,false,true),
        new LauncherSkinController.Change(owner,mc,"bad",false,false),
        new LauncherSkinController.Change(owner,mc,Base64.getEncoder().encodeToString(new byte[16384]),false,false)))
      assertThatThrownBy(()->controller.change(device,auth,body)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    assertThatThrownBy(()->controller.change(device,"",new LauncherSkinController.Change(owner,mc,null,false,true)))
       .isInstanceOf(AccountFailure.class);
 }
}

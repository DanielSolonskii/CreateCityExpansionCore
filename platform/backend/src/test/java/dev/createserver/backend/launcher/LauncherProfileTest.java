package dev.createserver.backend.launcher;
import dev.createserver.backend.miniapp.CompanionService;
import dev.createserver.backend.account.*;import java.util.*;import java.time.*;import java.sql.Timestamp;
import org.junit.jupiter.api.*;import org.springframework.beans.factory.annotation.Autowired;import org.springframework.boot.test.context.SpringBootTest;import org.springframework.jdbc.core.JdbcTemplate;import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.*;
@SpringBootTest(properties={"GAME_SERVER_ID=launcher-test","spring.datasource.url=jdbc:h2:mem:launcher-profile;MODE=PostgreSQL;DB_CLOSE_DELAY=-1","spring.datasource.username=sa","spring.datasource.password=","spring.datasource.driver-class-name=org.h2.Driver"})
@Transactional class LauncherProfileTest {
 @Autowired GameAchievementsController awards;
 @Autowired GameBanController bans;

 @Test void ownerBanTracksExpiryAndPardonWithoutExposingOtherPlayers() {
    long now = System.currentTimeMillis();
    var unrelated = UUID.randomUUID();
    var snapshot = new GameBanController.Snapshot("launcher-test", now,
            Map.of(mc, now + 60_000, unrelated, now + 120_000));
    bans.update(snapshot);
    assertThat(controller.profile(device,"Bearer "+secret).getBody().banExpiresAt()).isEqualTo(Instant.ofEpochMilli(now + 60_000));
    bans.update(new GameBanController.Snapshot("launcher-test", now + 1, Map.of(unrelated, now + 120_000)));
    bans.update(snapshot);
    assertThat(controller.profile(device,"Bearer "+secret).getBody().banExpiresAt()).isNull();
    bans.update(new GameBanController.Snapshot("launcher-test", now + 2, Map.of(mc, now - 1)));
    assertThat(bans.activeUntil(mc)).isNull();
    assertThatThrownBy(() -> bans.update(new GameBanController.Snapshot("foreign", now + 3, Map.of())))
            .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
 }

 @Test void annualTotalsUseRecordedTimeAndOnlyThisOwnersCharacter() {
    UUID boot = UUID.randomUUID();
    var boundary = Instant.parse("2026-12-31T21:00:00Z");
    var start = Timestamp.from(boundary.minusSeconds(600));
    db.update("""
            INSERT INTO server_bridge_boot(boot_id,server_id,started_at,revision,observed_at,received_at,
              online,uptime_seconds,players,max_players,minecraft_version,ccec_version,server_version,dropped_events)
            VALUES(?,'launcher-test',?,1,?,?,TRUE,1,'',10,'mc','core','forge',0)
            """, boot, start, start, start);
    for (UUID character : List.of(mc, UUID.randomUUID())) {
        db.update("""
                INSERT INTO telemetry_session(id,boot_id,platform_user_id,minecraft_uuid,started_at,duration_seconds)
                VALUES(?,?,?,?,?,900)
                """, UUID.randomUUID(), boot, owner, character, start);
        db.update("""
                INSERT INTO telemetry_event(id,boot_id,platform_user_id,minecraft_uuid,type,detail,occurred_at,
                  received_at,duration_seconds,request_hash)
                VALUES(?,?,?,?,'PLAYER_ACTIONS','11:5:3:0:1:0:2:1',?,?,0,'example')
                """, UUID.randomUUID(), boot, owner, character, start, start);
    }
    var review = new YearInReview(db, Clock.fixed(boundary.plusSeconds(86400), ZoneOffset.UTC),
            new dev.createserver.backend.game.GameSettings("launcher-test",""));
    var years = review.forOwner(owner, mc);
    assertThat(years).extracting(YearInReview.Summary::year).containsExactly(2026, 2027);
    assertThat(years.getFirst().seconds()).isEqualTo(600);
    assertThat(years.getFirst().monthlySeconds().get(11)).isEqualTo(600);
    assertThat(years.getFirst().actions()).isEqualTo(new YearInReview.Actions(11, 5, 3, 2));
    assertThat(years.getLast().seconds()).isEqualTo(300);
    assertThat(years.getLast().activeDays()).isOne();
    assertThat(years.getLast().longestSeconds()).isEqualTo(300);
    assertThat(years.getLast().actions()).isNull();
    assertThat(review.forOwner(UUID.randomUUID(), mc).getFirst().sessions()).isZero();
    assertThat(review.forOwner(owner, null)).isEmpty();
 }

 @Test void achievementsUseMinskRegistrationAndMatchAcrossProfiles() {
    var cutoff = Instant.parse("2026-12-11T21:00:00Z");
    var lookup = new GameAchievementsController.Lookup("launcher-test",mc);
    for (long offset : new long[]{-1, 0, 1}) {
        var instant = Timestamp.from(cutoff.plusMillis(offset));
        db.update("UPDATE platform_user SET created_at=?,updated_at=? WHERE id=?",instant,instant,owner);
        var expected = offset < 0 ? List.of("alpha_player") : List.<String>of();
        assertThat(controller.profile(device,"Bearer "+secret).getBody().achievements()).isEqualTo(expected);
        assertThat(awards.lookup(lookup).achievements()).isEqualTo(expected);
    }
    assertThat(awards.lookup(new GameAchievementsController.Lookup("launcher-test",UUID.randomUUID())).achievements()).isEmpty();
    assertThatThrownBy(()->awards.lookup(new GameAchievementsController.Lookup("another-server",mc)))
        .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
 }

 @Autowired LauncherProfileController controller;@Autowired JdbcTemplate db;
 UUID owner=UUID.randomUUID(),mc=UUID.randomUUID(),device=UUID.randomUUID();String secret="a".repeat(43);
 @BeforeEach void fixture(){var now=Timestamp.from(Instant.now());db.update("INSERT INTO platform_user(id,status,created_at,updated_at) VALUES(?,'ACTIVE',?,?)",owner,now,now);
 db.update("INSERT INTO account_credentials(platform_user_id,username,password_hash) VALUES(?,'launcherplayer',?)",owner,"t".repeat(60));
 db.update("INSERT INTO minecraft_identity(minecraft_uuid,platform_user_id,current_name) VALUES(?,?,'LauncherPlayer')",mc,owner);
 db.update("INSERT INTO telegram_identity(telegram_user_id,platform_user_id,verified_at) VALUES(12345678,?,?)",owner,now);
 db.update("INSERT INTO trusted_device(id,platform_user_id,label,state,credential_hash,polling_hash,verification_hash,created_at,confirmation_expires_at,trusted_expires_at,approved_at) VALUES(?,?,?,'TRUSTED',?,?,?,?,?,?,?)",device,owner,"Test",Secrets.hash("trusted-device-v1:credential:"+secret),"b".repeat(64),"c".repeat(64),now,Timestamp.from(Instant.now().plusSeconds(60)),Timestamp.from(Instant.now().plusSeconds(900)),now);}
 @Test void ownProfileUsesMinecraftIdentityAndExplicitUnavailableState(){var response=controller.profile(device,"Bearer "+secret);assertThat(response.getHeaders().getCacheControl()).contains("no-store");var p=response.getBody();assertThat(p.minecraftUuid()).isEqualTo(mc);assertThat(p.minecraftUuid()).isNotEqualTo(owner);assertThat(p.username()).isEqualTo("LauncherPlayer");assertThat(p.cityState()).isEqualTo("UNKNOWN");assertThat(p.playTicks()).isNull();}
 @Test void invalidExpiredRevokedAndForeignDeviceCannotRead(){assertThatThrownBy(()->controller.profile(device,"Bearer "+"z".repeat(43))).isInstanceOf(AccountFailure.class);assertThatThrownBy(()->controller.profile(UUID.randomUUID(),"Bearer "+secret)).isInstanceOf(AccountFailure.class);
 db.update("UPDATE trusted_device SET state='REVOKED',revoked_at=? WHERE id=?",Timestamp.from(Instant.now()),device);assertThatThrownBy(()->controller.profile(device,"Bearer "+secret)).isInstanceOf(AccountFailure.class);}
 @Test void expiredAndDisabledDevicesCannotRead(){db.update("UPDATE trusted_device SET created_at=?,confirmation_expires_at=?,approved_at=?,trusted_expires_at=? WHERE id=?",Timestamp.from(Instant.now().minusSeconds(3600)),Timestamp.from(Instant.now().minusSeconds(3500)),Timestamp.from(Instant.now().minusSeconds(3400)),Timestamp.from(Instant.now().minusSeconds(1)),device);assertThatThrownBy(()->controller.profile(device,"Bearer "+secret)).isInstanceOf(AccountFailure.class);}
 @Test void storedStatsAndSkinAreOwnerScoped(){db.update("INSERT INTO companion_profile(minecraft_uuid,about,observed_at,play_ticks,skin_url,stats_observed_at) VALUES(?,?,?,24000,?,?)",mc,"",Timestamp.from(Instant.now()),"https://textures.minecraft.net/texture/"+"a".repeat(64),Timestamp.from(Instant.now()));var p=controller.profile(device,"Bearer "+secret).getBody();assertThat(p.playTicks()).isEqualTo(24000);assertThat(p.skinUrl()).startsWith("https://textures.minecraft.net/texture/");}
 @Test void httpAuthFailureIs401RatherThan500()throws Exception{
 var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(controller).build();
 mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/auth/devices/"+device+"/profile").header("Authorization","Bearer "+"z".repeat(43)))
 .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized())
 .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code").value("INVALID_DEVICE"));
 }
 @Test void showsTheLinkedCommunityBiographyAndDistinguishesEmptyFromMissing() {
   assertThat(controller.profile(device,"Bearer "+secret).getBody().about()).isNull();
   var now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
   db.update("INSERT INTO companion_profile(minecraft_uuid,about,observed_at) VALUES(?,?,?)", UUID.randomUUID(), "Чужой профиль", Timestamp.from(now));
   db.update("INSERT INTO companion_profile(minecraft_uuid,about,observed_at) VALUES(?,?,?)", mc, "Строю станции", Timestamp.from(now));
   var profile = controller.profile(device,"Bearer "+secret).getBody();
   assertThat(profile.about()).isEqualTo("Строю станции");
   assertThat(profile.profileObservedAt()).isEqualTo(now);
   db.update("UPDATE companion_profile SET about='' WHERE minecraft_uuid=?", mc);
   assertThat(controller.profile(device,"Bearer "+secret).getBody().about()).isEmpty();
 }
 @Test void independentCompanionBootIsFreshAfterCurrentServerStart(){
 var now=Instant.now();var t=Timestamp.from(now);
 db.update("INSERT INTO server_bridge_boot(boot_id,server_id,started_at,revision,observed_at,received_at,online,uptime_seconds,players,max_players,minecraft_version,ccec_version,server_version,dropped_events) VALUES(?,'launcher-test',?,1,?,?,TRUE,60,'',15,'1.21.1','1.0.1','test',0)",UUID.randomUUID(),Timestamp.from(now.minusSeconds(60)),t,t);
 var snapshot=new dev.createserver.backend.miniapp.CompanionService.Snapshot("launcher-test",UUID.randomUUID(),now,List.of(),List.of());
 db.update("INSERT INTO companion_snapshot(server_id,boot_id,observed_at,payload) VALUES('launcher-test',?,?,?)",snapshot.bootId(),t,tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(snapshot));
 assertThat(controller.profile(device,"Bearer "+secret).getBody().cityState()).isEqualTo("CURRENT");
 }

 @Test void onlyOwnMembershipsAndDescriptionReachLauncher() {
    var now = Instant.now();
    var other = UUID.randomUUID();
    var me = new CompanionService.Member(mc, "ENGINEER");
    var stranger = new CompanionService.Member(other, "OWNER");
    var snapshot = new CompanionService.Snapshot("launcher-test", UUID.randomUUID(), now, List.of(
        new CompanionService.City(UUID.randomUUID(), "Порт", 2, 10, 300, List.of(me, stranger), 0x3299ef),
        new CompanionService.City(UUID.randomUUID(), "Вокзал", 1, 4, 50, List.of(me)),
        new CompanionService.City(UUID.randomUUID(), "Чужой город", 3, 1, 30, List.of(stranger))), List.of());
    db.update("INSERT INTO companion_snapshot(server_id,boot_id,observed_at,payload) VALUES('launcher-test',?,?,?)",
        snapshot.bootId(),Timestamp.from(now),tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(snapshot));
    db.update("INSERT INTO companion_profile(minecraft_uuid,about,observed_at) VALUES(?,?,?)",mc,"Строю мосты",Timestamp.from(now));
    var profile = controller.profile(device,"Bearer "+secret).getBody();
    assertThat(profile.platformUserId()).isEqualTo(owner);
    assertThat(profile.about()).isEqualTo("Строю мосты");
    assertThat(profile.cities()).extracting("name").containsExactly("Порт","Вокзал");
    assertThat(profile.cities().getFirst().colorRgb()).isEqualTo(0x3299ef);
    assertThat(profile.cities().getFirst().residents()).isEqualTo(2);
    assertThat(profile.cityState()).isEqualTo("STALE");
    assertThat(profile.onlineState()).isEqualTo("UNKNOWN");
    assertThat(profile.toString()).doesNotContain(other.toString());
 }

 @Autowired ProfileChangesController changes;
 @Autowired org.springframework.security.crypto.password.PasswordEncoder encoder;

 @Test void renameOnlyChangesDisplayNameAndEnforcesMonthlyLimit() {
    String auth = "Bearer " + secret;
    var change = new ProfileChangesController.Rename(owner, "New_Name");
    var result = changes.nickname(device, auth, change).getBody();
    var profile = controller.profile(device,auth).getBody();
    assertThat(profile.username()).isEqualTo("New_Name");
    assertThat(profile.minecraftUuid()).isEqualTo(mc);
    assertThat(profile.nextRenameAt()).isEqualTo(result.nextRenameAt());
    assertThat(profile.nextRenameAt()).isBetween(Instant.now().plusSeconds(27*86400),Instant.now().plusSeconds(32*86400));
    assertThat(changes.nickname(device, auth, change).getBody()).isEqualTo(result);
    var next = new ProfileChangesController.Rename(owner, "Next_Name");
    assertThatThrownBy(() -> changes.nickname(device,auth,next)).hasMessage("RENAME_COOLDOWN");
    db.update("UPDATE minecraft_identity SET next_rename_at=? WHERE minecraft_uuid=?", Timestamp.from(Instant.now().minusSeconds(1)), mc);
    assertThat(changes.nickname(device,auth,next).getBody().nickname()).isEqualTo("Next_Name");
    assertThat(db.queryForObject("SELECT username FROM account_credentials WHERE platform_user_id=?",String.class,owner)).isEqualTo("launcherplayer");
 }

 @Test void rejectsForeignInvalidAndTakenNames() {
    String auth = "Bearer " + secret;
    UUID other = UUID.randomUUID();
    var now = Timestamp.from(Instant.now());
    db.update("INSERT INTO platform_user(id,status,created_at,updated_at) VALUES(?,'ACTIVE',?,?)",other,now,now);
    db.update("INSERT INTO minecraft_identity(minecraft_uuid,platform_user_id,current_name) VALUES(?,?,'Taken')",UUID.randomUUID(),other);
    assertThatThrownBy(() -> changes.nickname(device,auth,new ProfileChangesController.Rename(other,"OtherName"))).hasMessage("INVALID_DEVICE");
    assertThatThrownBy(() -> changes.nickname(device,auth,new ProfileChangesController.Rename(owner,"tAKen"))).hasMessage("NAME_TAKEN");
    assertThatThrownBy(() -> changes.nickname(device,auth,new ProfileChangesController.Rename(owner,"../"))).hasMessage("INVALID_NICKNAME");
    assertThat(controller.profile(device,auth).getBody().nextRenameAt()).isNull();
 }

 @Test void passwordRequiresOwnTrustedDeviceAndCurrentSecret() {
    String auth = "Bearer " + secret;
    String old = "original-secret-123";
    String fresh = "updated-secret-123";
    db.update("UPDATE account_credentials SET password_hash=? WHERE platform_user_id=?",encoder.encode(old),owner);
    var change = new ProfileChangesController.Password(owner, old, fresh);
    assertThatThrownBy(() -> changes.password(device,"Bearer wrong",change)).hasMessage("INVALID_DEVICE");
    assertThatThrownBy(() -> changes.password(device,auth,new ProfileChangesController.Password(owner, "wrong",fresh))).hasMessage("INCORRECT_PASSWORD");
    assertThatThrownBy(() -> changes.password(device,auth,new ProfileChangesController.Password(owner, old,"short"))).hasMessage("INVALID_PASSWORD");
    assertThat(changes.password(device,auth,change).getStatusCode().value()).isEqualTo(204);
    var hash = db.queryForObject("SELECT password_hash FROM account_credentials WHERE platform_user_id=?",String.class,owner);
    assertThat(encoder.matches(fresh,hash)).isTrue();
    assertThat(encoder.matches(old,hash)).isFalse();
 }
}

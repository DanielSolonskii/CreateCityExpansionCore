package dev.createserver.backend.miniapp;

import dev.createserver.backend.account.AccountFailure;
import dev.createserver.backend.account.Secrets;
import dev.createserver.backend.launcher.LauncherProfileController;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "GAME_SERVER_ID=directory",
        "spring.datasource.url=jdbc:h2:mem:recruitment;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver"
})
@Transactional
class CityRecruitmentTest {
    @Autowired CityRecruitmentController directory;
    @Autowired LauncherProfileController profiles;
    @Autowired CompanionService companion;
    @Autowired MayorService mayor;
    @Autowired MayorExchange exchange;
    @Autowired JdbcTemplate db;
    private MockMvc mvc;
    private final UUID account = UUID.randomUUID(), device = UUID.randomUUID(), mc = UUID.randomUUID();
    private final UUID city = UUID.randomUUID(), publisher = UUID.randomUUID();
    private final String base = "/api/auth/devices/" + device;
    private final String secret = "a".repeat(43);
    private static final String PUBLIC = "/api/website/cities";
    private long observed;

    @BeforeEach void fixture() {
        mvc = MockMvcBuilders.standaloneSetup(directory, profiles).build();
        var now = Timestamp.from(Instant.now().minusSeconds(1));
        db.update("INSERT INTO platform_user(id,status,created_at,updated_at,starter_city) VALUES(?,'ACTIVE',?,?,?)",
                account, now, now, city);
        db.update("INSERT INTO account_credentials(platform_user_id,username,password_hash) VALUES(?,'traveler',?)",
                account, "t".repeat(60));
        db.update("INSERT INTO telegram_identity(telegram_user_id,platform_user_id,verified_at) VALUES(123,?,?)",account,now);
        db.update("""
                INSERT INTO trusted_device(id,platform_user_id,label,state,credential_hash,polling_hash,verification_hash,
                  created_at,confirmation_expires_at,trusted_expires_at,approved_at)
                VALUES(?,?,'Test','TRUSTED',?,?,?,?,?,?,?)
                """, device, account, Secrets.hash("trusted-device-v1:credential:" + secret), "b".repeat(64), "c".repeat(64),
                now, Timestamp.from(Instant.now().plusSeconds(60)), Timestamp.from(Instant.now().plusSeconds(900)), now);
        db.update("""
                INSERT INTO server_bridge_boot(boot_id,server_id,started_at,revision,observed_at,received_at,
                  online,uptime_seconds,players,max_players,minecraft_version,ccec_version,server_version,dropped_events)
                VALUES(?,'directory',?,1,?,?,TRUE,10,'',100,'mc','core','forge',0)
                """, UUID.randomUUID(), now, now, now);
    }

    private void createCharacter() {
        db.update("INSERT INTO minecraft_identity(minecraft_uuid,platform_user_id,current_name) VALUES(?,?,'Traveler')", mc, account);
    }

    private CompanionService.City town(UUID id, UUID actor, String role, String specialty) {
        var members = List.of(new CompanionService.Member(actor, role),
                new CompanionService.Member(UUID.randomUUID(), "OPERATOR_MANAGER"));
        var opening = specialty == null ? null : new CompanionService.Recruitment(specialty,
                System.currentTimeMillis() + 60_000, actor);
        return new CompanionService.City(id, "Ладога", 3, 5, 1200, members, 0xabcdef, opening);
    }

    private void snapshot(CompanionService.City... cities) {
        observed = Math.max(observed + 2, System.currentTimeMillis());
        companion.receive(new CompanionService.Snapshot("directory", UUID.randomUUID(),
                Instant.ofEpochMilli(observed), List.of(cities), List.of()));
    }

    private ResultActions read(String suffix) throws Exception {
        return mvc.perform(get(base + suffix).header("Authorization", "Bearer " + secret));
    }

    private ResultActions write(UUID target, String operation, Map<String,?> fields) throws Exception {
        return mvc.perform(post(base + "/cities/" + target + "/" + operation).header("Authorization", "Bearer " + secret)
                .contentType("application/json").content(MayorService.JSON.writeValueAsBytes(fields)));
    }

    @Test void onlyCurrentOptInCardsArePublicAndStarterNameIsConditional() throws Exception {
        var open = town(city, publisher, "OWNER", "rail");
        snapshot(open, town(UUID.randomUUID(), publisher, "OWNER", null),
                town(UUID.randomUUID(), publisher, "RESIDENT", "build"),
                town(UUID.randomUUID(), publisher, "OWNER", "unknown"),
                new CompanionService.City(UUID.randomUUID(), "§eCity", 1, 0, 0, open.members(), null, open.recruitment()),
                new CompanionService.City(UUID.randomUUID(), "A\u202EB", 1, 0, 0, open.members(), null, open.recruitment()),
                new CompanionService.City(UUID.randomUUID(), "Expired", 1, 0, 0, open.members(), null,
                        new CompanionService.Recruitment("build", System.currentTimeMillis() - 1, publisher)),
                new CompanionService.City(UUID.randomUUID(), "Too long", 1, 0, 0, open.members(), null,
                        new CompanionService.Recruitment("build", Long.MAX_VALUE, publisher)),
                new CompanionService.City(UUID.randomUUID(), "Removed", 1, 0, 0, List.of(), null, open.recruitment()));
        var body = mvc.perform(get(PUBLIC)).andExpect(status().isOk()).andExpect(jsonPath("$.current").value(true))
                .andExpect(jsonPath("$.cities.length()").value(1)).andExpect(jsonPath("$.cities[0].id").value(city.toString()))
                .andExpect(jsonPath("$.cities[0].residents").value(1)).andExpect(jsonPath("$.cities[0].specialty").value("rail"))
                .andExpect(jsonPath("$.cities[0].expiresAt").value(open.recruitment().expiresAt()))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("actor", "members", "role", "mine", "applied", "starterCity", publisher.toString());
        mvc.perform(get(base + "/cities")).andExpect(status().isUnauthorized());
        read("/cities").andExpect(status().isOk()).andExpect(jsonPath("$.hasCharacter").value(false))
                .andExpect(jsonPath("$.starterCity").value(city.toString())).andExpect(jsonPath("$.mine").isEmpty());
        read("/profile").andExpect(jsonPath("$.starterCityName").value("Ладога"))
                .andExpect(jsonPath("$.cityState").value("UNKNOWN"));
        write(city, "apply", Map.of("text", "Хочу помочь")).andExpect(status().isForbidden());
        snapshot(town(city, publisher, "OWNER", null));
        read("/profile").andExpect(jsonPath("$.starterCityName").doesNotHaveJsonPath());
        mvc.perform(get(PUBLIC)).andExpect(jsonPath("$.cities").isEmpty());
    }

    @Test void applicationsUseTheVerifiedCharacterAndTheSameLimitsAsTheMayorsDesk() throws Exception {
        createCharacter();
        var open = town(city, publisher, "OWNER", "community");
        snapshot(open);
        write(city, "apply", Map.of("text", "  ")).andExpect(status().isBadRequest());
        write(city, "apply", Map.of("text", "a".repeat(161))).andExpect(status().isBadRequest());
        write(city, "apply", Map.of("text", "Hi", "actor", publisher)).andExpect(status().isBadRequest());
        for (int i = 0; i < 2; i++) {
            write(city, "apply", Map.of("text", "Хочу помочь")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("OK"));
        }
        assertThat(db.queryForList("SELECT applicant FROM mayor_application WHERE city=?", UUID.class, city))
                .containsExactly(mc);
        read("/cities").andExpect(jsonPath("$.applied[0]").value(city.toString()))
                .andExpect(jsonPath("$.starterCity").value(city.toString()));
        assertThat(exchange.exchange(new MayorExchange.Batch("directory", null, List.of())).commands()).isEmpty();
        snapshot(town(city, publisher, "OWNER", null));
        write(city, "apply", Map.of("text", "Hi")).andExpect(status().isNotFound());
        snapshot(open, town(UUID.randomUUID(), mc, "RESIDENT", null));
        write(city, "apply", Map.of("text", "Hi")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_MEMBER"));
        for (int i = 1; i <= 5; i++) {
            UUID next = UUID.randomUUID();
            snapshot(town(next, publisher, "OWNER", "rail"));
            write(next, "apply", Map.of("text", "Hi")).andExpect(status().is(i < 5 ? 200 : 429));
        }
    }

    @ParameterizedTest @ValueSource(strings = {"OWNER", "ADMIN", "BUILDER"})
    void recruitmentUsesOneNarrowGameCommandAndOnlyTheGameCanPublish(String role) throws Exception {
        createCharacter();
        snapshot(town(city, mc, role, null));
        read("/cities").andExpect(jsonPath("$.mine[0].role").value(role))
                .andExpect(jsonPath("$.mine[0].specialty").doesNotHaveJsonPath());
        write(city, "recruit", Map.of("specialty", "INVITE")).andExpect(status().isBadRequest());
        write(city, "recruit", Map.of("specialty", "build", "actor", publisher)).andExpect(status().isBadRequest());
        for (int i = 0; i < 2; i++) {
            write(city, "recruit", Map.of("specialty", "build")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("PENDING"));
        }
        write(city, "recruit", Map.of("specialty", "rail")).andExpect(status().isConflict());
        var jobs = exchange.exchange(new MayorExchange.Batch("directory", null, List.of())).commands();
        assertThat(jobs).hasSize(1);
        var job = jobs.getFirst();
        assertThat(job.actor()).isEqualTo(mc);
        assertThat(job.city()).isEqualTo(city);
        assertThat(job.kind()).isEqualTo("RECRUIT");
        assertThat(job.args().toString()).isEqualTo("{\"specialty\":\"build\"}");
        exchange.exchange(new MayorExchange.Batch("directory", null, List.of(new MayorExchange.Ack(job.id(), "ok"))));
        mvc.perform(get(PUBLIC)).andExpect(jsonPath("$.cities").isEmpty());
        snapshot(town(city, mc, role, "build"));
        read("/cities").andExpect(jsonPath("$.mine[0].specialty").value("build"));
        write(city, "recruit", Map.of("specialty", "closed")).andExpect(status().isOk());
        if (!role.equals("OWNER")) {
            assertThatThrownBy(() -> mayor.action(123, city,
                    new MayorActions.Request(UUID.randomUUID(), "ANNOUNCE", Map.of("text", "Hi"))))
                    .isInstanceOf(AccountFailure.class).hasMessage("MAYOR_ACCESS_DENIED");
        }
    }

    @ParameterizedTest @ValueSource(strings = {"RESIDENT", "ENGINEER", "TREASURER", "OPERATOR_MANAGER"})
    void otherRolesCannotRecruit(String role) throws Exception {
        createCharacter();
        snapshot(town(city, mc, role, "industry"));
        write(city, "recruit", Map.of("specialty", "industry")).andExpect(status().isForbidden());
        mvc.perform(get(PUBLIC)).andExpect(jsonPath("$.cities").isEmpty());
        if (role.equals("OPERATOR_MANAGER")) read("/cities").andExpect(jsonPath("$.mine").isEmpty());
        assertThat(db.queryForObject("SELECT COUNT(*) FROM mayor_action", Integer.class)).isZero();
    }

    @Test void confirmedChangesStillCountTowardTheSharedActionLimit() throws Exception {
        createCharacter();
        snapshot(town(city, mc, "BUILDER", null));
        for (int i = 0; i < 10; i++) {
            write(city, "recruit", Map.of("specialty", i % 2 == 0 ? "industry" : "closed")).andExpect(status().isOk());
            var job = exchange.exchange(new MayorExchange.Batch("directory", null, List.of())).commands().getFirst();
            exchange.exchange(new MayorExchange.Batch("directory", null, List.of(new MayorExchange.Ack(job.id(), "ok"))));
        }
        write(city, "recruit", Map.of("specialty", "rail")).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
        assertThat(exchange.exchange(new MayorExchange.Batch("directory", null, List.of())).commands()).isEmpty();
    }

    @Test void offlineServerHidesTheDirectoryAndBlocksBothMutations() throws Exception {
        createCharacter();
        snapshot(town(city, mc, "OWNER", "industry"));
        db.update("UPDATE server_bridge_boot SET observed_at=?", Timestamp.from(Instant.now().minusSeconds(180)));
        mvc.perform(get(PUBLIC)).andExpect(jsonPath("$.current").value(false)).andExpect(jsonPath("$.cities").isEmpty());
        read("/cities").andExpect(jsonPath("$.current").value(false)).andExpect(jsonPath("$.mine").isEmpty());
        write(city, "recruit", Map.of("specialty", "closed")).andExpect(status().isConflict());
        write(city, "apply", Map.of("text", "Привет")).andExpect(status().isConflict());
    }
}

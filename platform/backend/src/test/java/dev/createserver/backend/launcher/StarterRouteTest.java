package dev.createserver.backend.launcher;

import com.jayway.jsonpath.JsonPath;
import com.zaxxer.hikari.HikariDataSource;
import dev.createserver.backend.account.DeviceService;
import dev.createserver.backend.account.PhoneVerificationService;
import dev.createserver.backend.api.AccountController;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:starter-route;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "platform.accounts.telegram-bot-username=create_test_bot",
        "platform.accounts.bot-backend-secret=test-only-service-secret-at-least-32-characters"
})
class StarterRouteTest {
    private static final String PASSWORD = "test-password-long";
    private static final String PROFILE = "/api/auth/devices/{id}/profile";
    @Autowired AccountController accounts;
    @Autowired LauncherProfileController profiles;
    @Autowired PhoneVerificationService phone;
    @Autowired DeviceService devices;
    @Autowired JdbcTemplate db;
    private MockMvc mvc;

    @BeforeEach void setup() {
        mvc = MockMvcBuilders.standaloneSetup(accounts, profiles).build();
    }

    private String register(String name, String optionalFields) throws Exception {
        String body = """
                {"username":"%s","password":"%s","rulesAccepted":true%s}
                """.formatted(name, PASSWORD, optionalFields);
        return mvc.perform(post("/api/registrations").contentType("application/json").content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.starterRoute").doesNotHaveJsonPath())
                .andReturn().getResponse().getContentAsString();
    }

    private DeviceService.Started approve(String name, String registration, long telegramId) {
        String code = JsonPath.read(registration, "$.verificationCode");
        var preview = phone.prepare(null, code, telegramId);
        phone.confirm(preview.confirmationToken(), telegramId, null);
        var device = devices.begin(name, PASSWORD, "Test PC");
        devices.approve(device.deviceId(), telegramId);
        return device;
    }

    @Test void ownerSeesTheChosenRouteBeforeFirstLaunchAndLegacyClientsStillWork() throws Exception {
        UUID city = UUID.randomUUID();
        String selection = ",\"starterRoute\":\"city\",\"referral\":\"train\",\"starterCity\":\"" + city + "\"";
        var owner = approve("Pilot", register("Pilot", selection), 701);
        var legacy = approve("Legacy", register("Legacy", ""), 702);
        mvc.perform(get(PROFILE, owner.deviceId()).header("Authorization", "Bearer " + owner.deviceCredential()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.starterRoute").value("city"))
                .andExpect(jsonPath("$.starterCity").value(city.toString()))
                .andExpect(jsonPath("$.starterCityName").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.minecraftUuid").doesNotExist());
        mvc.perform(get(PROFILE, legacy.deviceId()).header("Authorization", "Bearer " + legacy.deviceCredential()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.starterRoute").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.starterCity").doesNotHaveJsonPath());
        mvc.perform(get(PROFILE, owner.deviceId()).header("Authorization", "Bearer " + legacy.deviceCredential()))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.starterRoute").doesNotHaveJsonPath());

        UUID character = UUID.randomUUID();
        assertThat(db.update("""
                INSERT INTO minecraft_identity(minecraft_uuid, platform_user_id, current_name)
                SELECT ?, platform_user_id, 'Pilot' FROM trusted_device WHERE id=?
                """, character, owner.deviceId())).isOne();
        mvc.perform(get(PROFILE, owner.deviceId()).header("Authorization", "Bearer " + owner.deviceCredential()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.minecraftUuid").value(character.toString()))
                .andExpect(jsonPath("$.starterCity").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.starterRoute").doesNotHaveJsonPath());

        mvc.perform(post("/api/auth/login").contentType("application/json")
                .content("{\"username\":\"Pilot\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.starterRoute").doesNotHaveJsonPath());
        assertThat(db.queryForObject("SELECT COUNT(*) FROM registration_session WHERE referral='train'", Integer.class))
                .isOne();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM mayor_application WHERE city=?", Integer.class, city)).isZero();
    }

    @Test void unknownAndMalformedChoicesDoNotBlockRegistration() throws Exception {
        int index = 0;
        for (String value : new String[]{"null", "\"\"", "\" \"", "\"future\"", "true", "{}", "[]",
                "\"explore\"", "\"community\""}) {
            String name = "visitor" + index++;
            register(name, ",\"starterRoute\":" + value + ",\"starterCity\":" + value);
            assertThat(db.queryForObject("""
                    SELECT u.starter_city FROM platform_user u
                    JOIN account_credentials c ON u.id=c.platform_user_id WHERE c.username=?
                    """, UUID.class, name)).isNull();
            String saved = db.queryForObject("""
                    SELECT u.starter_route FROM platform_user u
                    JOIN account_credentials c ON u.id=c.platform_user_id WHERE c.username=?
                    """, String.class, name);
            String expected = switch (value) {
                case "\"explore\"" -> "explore";
                case "\"community\"" -> "community";
                default -> null;
            };
            assertThat(saved).as("starterRoute %s", value).isEqualTo(expected);
        }
    }

    @Test void migrationPreservesExistingAccountsAndRejectsUnsupportedRoutes() {
        // Keep the H2 sessions that own the CHECK expressions alive across both migrations.
        try (var source = new HikariDataSource()) {
            source.setJdbcUrl("jdbc:h2:mem:route-upgrade;MODE=PostgreSQL");
            source.setUsername("sa");
            source.setMaximumPoolSize(3);
            var sql = new JdbcTemplate(source);
            Flyway.configure().dataSource(source).locations("classpath:h2-migrations").target("28").load().migrate();
            UUID user = UUID.randomUUID();
            sql.update("""
                    INSERT INTO platform_user(id,status,created_at,updated_at)
                    VALUES(?,'ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)
                    """, user);
            Flyway.configure().dataSource(source).locations("classpath:h2-migrations").load().migrate();
            assertThat(sql.queryForObject("SELECT starter_route FROM platform_user WHERE id=? AND status='ACTIVE'",
                    String.class, user)).isNull();
            assertThat(sql.queryForObject("SELECT starter_city FROM platform_user WHERE id=?", UUID.class, user)).isNull();
            assertThat(sql.update("UPDATE platform_user SET starter_route='city' WHERE id=?", user)).isOne();
            assertThatThrownBy(() -> sql.update("UPDATE platform_user SET starter_route='unknown' WHERE id=?", user))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }
    }
}

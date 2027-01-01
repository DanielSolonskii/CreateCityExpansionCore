package dev.createserver.backend.account;

import dev.createserver.backend.api.ReferralController;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:referrals;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa", "spring.datasource.password=",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "platform.accounts.telegram-bot-username=create_test_bot",
    "platform.accounts.bot-backend-secret=test-only-service-secret-at-least-32-characters"
})
class ReferralTest {
    @LocalServerPort int port;
    @Autowired AccountService accounts;
    @Autowired ReferralController visits;
    @Autowired JdbcTemplate db;

    private void signup(String name, String extraFields) throws Exception {
        var endpoint = URI.create("http://127.0.0.1:" + port + "/api/registrations");
        String body = "{\"rulesAccepted\":true,\"username\":\"" + name + "\",\"password\":\"test-password-long\"" + extraFields + "}";
        var request = HttpRequest.newBuilder(endpoint).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        try (var client = HttpClient.newHttpClient()) {
            assertThat(client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(201);
        }
    }

    @Test void signupRecoversMissingVisitBeforeALateRetry() throws Exception {
        UUID id = UUID.randomUUID();
        signup("WebSignup", ",\"referral\":\"VID_1\",\"visitId\":\"" + id + "\"");
        String sql = "select count(*) from referral_visit where referral = 'vid_1' and visit_id = ?";
        assertThat(db.queryForObject(sql, Integer.class, id)).isOne();
        assertThat(visits.visit(new ReferralController.Visit("vid_1", id), new MockHttpServletRequest())
                .getStatusCode().value()).isEqualTo(204);
        assertThat(db.queryForObject(sql, Integer.class, id)).isOne();
    }

    @Test void launcherAndInvalidOptionalVisitIdsDoNotBlockSignup() throws Exception {
        signup("LauncherSignup", "");
        signup("InvalidId", ",\"referral\":\"invalid_id\",\"visitId\":\"not-a-uuid\"");
        signup("ObjectId", ",\"referral\":\"invalid_id\",\"visitId\":{\"id\":123}");
        assertThat(db.queryForObject("select count(*) from referral_visit where referral='invalid_id'", Integer.class)).isZero();
    }

    @Test void unavailableVisitWriteCannotRollBackTheRegistration() throws Exception {
        db.execute("alter table referral_visit add constraint fail_offline check (referral <> 'offline')");
        try {
            signup("OfflineSignup", ",\"referral\":\"offline\",\"visitId\":\"" + UUID.randomUUID() + "\"");
            assertThat(db.queryForObject("select count(*) from registration_session where referral='offline'", Integer.class)).isOne();
        } finally {
            db.execute("alter table referral_visit drop constraint fail_offline");
        }
    }

    @Test void tracksValidSourcesAndIgnoresInvalidOnes() {
        var request = new MockHttpServletRequest();
        assertThat(visits.visit(new ReferralController.Visit("TG_1"), request).getStatusCode().value()).isEqualTo(204);
        assertThat(visits.visit(new ReferralController.Visit("bad tag"), request).getStatusCode().value()).isEqualTo(400);
        assertThat(db.queryForList("select referral from referral_visit where referral = 'tg_1'", String.class)).containsExactly("tg_1");
        assertThat(db.queryForObject("select count(*) from referral_visit where referral = 'bad tag'", Integer.class)).isZero();
        var first = accounts.register("ReferralPlayer", "test-password-long", "TG_1");
        var second = accounts.register("OtherPlayer", "test-password-long", "a".repeat(49));
        String sql = "select referral from registration_session where id = ?";
        assertThat(db.queryForObject(sql, String.class, first.registrationId())).isEqualTo("tg_1");
        assertThat(db.queryForObject(sql, String.class, second.registrationId())).isNull();
    }

    @Test void retriesShareOneVisitAndLegacyRequestsStayIndependent() throws Exception {
        URI endpoint = URI.create("http://127.0.0.1:" + port + "/api/website/referrals");
        String visit = "{\"referral\":\"post\",\"visitId\":\"%s\"}";
        String first = visit.formatted(UUID.randomUUID());
        String second = visit.formatted(UUID.randomUUID());
        String legacy = "{\"referral\":\"post\"}";
        try (var client = HttpClient.newHttpClient()) {
            for (String body : new String[]{first, first, second, legacy, legacy}) {
                var request = HttpRequest.newBuilder(endpoint).header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body)).build();
                assertThat(client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(204);
            }
        }
        assertThat(db.queryForObject("select count(*) from referral_visit where referral='post'", Integer.class)).isEqualTo(4);
    }
}

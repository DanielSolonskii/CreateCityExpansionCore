package dev.createserver.backend.miniapp;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "GAME_SERVER_ID=gazette", "CCEC_BACKEND_SECRET=" + GazetteTest.SECRET,
        "spring.datasource.url=jdbc:h2:mem:gazette;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver"
})
class GazetteTest {
    static final String SECRET = "gazette-test-only-service-secret-at-least-32";
    private static final String PUBLIC = "/api/website/gazette";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    @Autowired JdbcTemplate db;
    @LocalServerPort int port;
    private final HttpClient http = HttpClient.newHttpClient();
    private final UUID actor = UUID.randomUUID(), boot = UUID.randomUUID(), city = UUID.randomUUID();
    private long now;

    @BeforeEach void setUp() {
        db.update("DELETE FROM companion_snapshot WHERE server_id='gazette'");
        db.update("DELETE FROM server_bridge_boot WHERE server_id='gazette'");
        now = System.currentTimeMillis();
        var started = Timestamp.from(Instant.ofEpochMilli(now - 5_000));
        db.update("""
                INSERT INTO server_bridge_boot(boot_id,server_id,started_at,revision,observed_at,received_at,
                  online,uptime_seconds,players,max_players,minecraft_version,ccec_version,server_version,dropped_events)
                VALUES(?,'gazette',?,1,?,?,TRUE,5,'',50,'mc','core','forge',0)
                """, UUID.randomUUID(), started, started, started);
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
    }

    private JsonNode get(String path) throws Exception {
        var response = http.send(request(path).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        if (PUBLIC.equals(path)) assertThat(response.headers().firstValue("Cache-Control")).contains("no-store");
        return JSON.readTree(response.body());
    }

    private void send(Object stories, long at) throws Exception {
        var town = new CompanionService.City(city, "Ладога", 2, 1, 200,
                List.of(new CompanionService.Member(actor, "OWNER")), null,
                new CompanionService.Recruitment("rail", now + 60_000, actor));
        var row = JSON.valueToTree(new CompanionService.Snapshot("gazette", boot, Instant.ofEpochMilli(at),
                List.of(town), List.of(new CompanionService.About(actor, "Личная информация"))));
        if (stories != null) row.asObject().set("gazette", JSON.valueToTree(stories));
        var request = request("/api/internal/game/companion").header("Content-Type", "application/json")
                .header("X-Game-Service-Secret", SECRET)
                .POST(HttpRequest.BodyPublishers.ofString(row.toString())).build();
        assertThat(http.send(request, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);
    }

    private Map<String,Object> story(String kind, Object subject, String place, String detail) {
        return Map.of("kind", kind, "subject", subject, "place", place, "detail", detail, "time", now - 1000);
    }

    @Test void publicEditionContainsOnlyTheFivePrintableFields() throws Exception {
        var rows = List.of(story("NEWCOMER", "Aster", "", ""),
                story("FOUNDED", "Sun_1", "Побережье", ""), story("FOUNDED", "Игрок", "Озеро", ""),
                story("ALLIANCE", "Лига", "Побережье", ""), story("ALLY", "Озеро", "Лига", "2"),
                story("FIRST_SERVICE", "Кольцевая", "Депо", "Вокзал"));
        var data = JSON.valueToTree(rows);
        data.get(0).asObject().put("actor", actor.toString()).put("note", "Секрет");
        send(data, now);
        var response = get(PUBLIC);
        assertThat(response.propertyNames()).containsExactlyInAnyOrder("current", "observedAt", "stories");
        assertThat(response.path("current").asBoolean()).isTrue();
        assertThat(response.path("observedAt").asLong()).isEqualTo(now);
        assertThat(response.path("stories")).isEqualTo(JSON.valueToTree(rows));
    }

    @Test void invalidStoriesAndCityOnlyColumnsNeverReachThePublicFeedOrBlockInvitations() throws Exception {
        var safe = story("NEWCOMER", "Aster", "", "");
        var rows = new ArrayList<Object>();
        for (String kind : List.of("JOINED", "LEFT", "LEVEL", "LEADER", "CITY_REGISTER", "ANNOUNCE", "MANIFESTO", "NEW"))
            rows.add(story(kind, "Мэр", "Клуб", "Закрыто"));
        for (Object name : List.of(actor.toString(), actor.toString().replace("-", ""), "Игрок 12345678",
                "cs1234567890abcd", "§eCity", "A\u202EB", 1234, Map.of("private", "text")))
            rows.add(story("NEWCOMER", name, "", ""));
        rows.add(story("FOUNDED", "Alex", "<script>", ""));
        rows.add(story("ALLIANCE", "Лига", "a".repeat(129), ""));
        rows.add(story("ALLY", "Озеро", "Лига", "Закрыто"));
        rows.add(story("FIRST_SERVICE", "Экспресс", "Депо", actor.toString()));
        rows.add(JSON.valueToTree(safe).asObject().put("time", now + 1));
        rows.add(null);
        rows.add(safe);
        send(rows, now);
        assertThat(get(PUBLIC).path("stories")).isEqualTo(JSON.valueToTree(List.of(safe)));
        assertThat(get("/api/website/cities").path("cities").get(0).path("name").asString()).isEqualTo("Ладога");
    }

    @Test void newerSnapshotsWinAndStaleEditionRemainsReadable() throws Exception {
        send(List.of(story("NEWCOMER", "Aster", "", "")), now);
        send(List.of(), now - 100);
        db.update("UPDATE server_bridge_boot SET online=FALSE WHERE server_id='gazette'");
        var response = get(PUBLIC);
        assertThat(response.path("current").asBoolean()).isFalse();
        assertThat(response.path("observedAt").asLong()).isEqualTo(now);
        assertThat(response.path("stories").get(0).path("subject").asString()).isEqualTo("Aster");
    }

    @Test void missingUnsupportedAndEmptyEditionsAreDistinct() throws Exception {
        var missing = get(PUBLIC);
        assertThat(missing.path("current").asBoolean()).isFalse();
        assertThat(missing.path("observedAt").isNull()).isTrue();
        assertThat(missing.path("stories").isEmpty()).isTrue();
        send(null, now);
        assertThat(get(PUBLIC)).isEqualTo(missing);
        send("broken", now + 1);
        assertThat(get(PUBLIC)).isEqualTo(missing);
        var valid = story("NEWCOMER", "Alex", "", "");
        send(Collections.nCopies(25, valid), now + 2);
        assertThat(get(PUBLIC)).isEqualTo(missing);
        send(Collections.nCopies(24, valid), now + 3);
        assertThat(get(PUBLIC).path("stories").size()).isEqualTo(24);
        send(List.of(), now + 4);
        var empty = get(PUBLIC);
        assertThat(empty.path("current").asBoolean()).isTrue();
        assertThat(empty.path("stories").isEmpty()).isTrue();
    }
}

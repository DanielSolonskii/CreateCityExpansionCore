package dev.createserver.backend.newsroom;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1",
        "spring.datasource.url=jdbc:h2:mem:articles;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "REPORT_ADMIN_TELEGRAM_IDS=891",
        "platform.accounts.bot-backend-secret=test-only-articles-service-secret-at-least-32-characters"
})
class ArticleTest {
    private static final String DESK = "/api/newsroom/articles";
    private static final String SITE = "/api/website/articles";
    private static final String COVER = "assets/viaduct.jpg";
    @TempDir static Path media;
    @DynamicPropertySource static void mediaDirectory(DynamicPropertyRegistry registry) {
        registry.add("COMPANION_MEDIA_DIR", () -> media.toString());
    }

    @Autowired JdbcTemplate db;
    @Autowired NewsroomAccess access;
    @Autowired JsonMapper json;
    @LocalServerPort int port;
    private final HttpClient http = HttpClient.newHttpClient();
    private final UUID account = UUID.randomUUID();
    private String session;

    @BeforeEach void signIn() throws Exception {
        Timestamp now = Timestamp.from(Instant.now());
        db.update("INSERT INTO platform_user(id,status,created_at,updated_at) VALUES(?,'ACTIVE',?,?)", account, now, now);
        db.update("INSERT INTO telegram_identity(telegram_user_id,platform_user_id,verified_at) VALUES(891,?,?)", account, now);
        String ticket = access.link(891).url().split("#ticket=")[1];
        session = request("POST", "/api/newsroom/session", Map.of("ticket", ticket), 200).get("token").asString();
    }

    @AfterEach void clean() {
        http.close();
        db.update("DELETE FROM website_article WHERE id LIKE 'a-%'");
        db.update("DELETE FROM telegram_identity WHERE telegram_user_id=891");
        db.update("DELETE FROM platform_user WHERE id=?", account);
    }

    private HttpRequest.Builder to(String path) {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
        if (session != null && path.startsWith("/api/newsroom/")) builder.header("Authorization", "Bearer " + session);
        return builder;
    }

    private HttpRequest jsonRequest(String method, String path, Object body) {
        var data = body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body));
        return to(path).header("Content-Type", "application/json").method(method, data).build();
    }

    private JsonNode request(String method, String path, Object body, int expected) throws Exception {
        var response = http.send(jsonRequest(method, path, body), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as("%s %s", method, path).isEqualTo(expected);
        assertThat(response.headers().firstValue("Cache-Control")).contains("no-store");
        return expected == 204 ? null : json.readTree(response.body());
    }

    private JsonNode publicList() throws Exception {
        return request("GET", SITE, null, 200);
    }

    private static Map<String, Object> story(String title, String image) {
        return new HashMap<>(Map.of("title", title, "topic", "Города", "summary", "Коротко о стройке",
                "image", image, "sections", List.of(List.of("Первый раздел", "Наши планы", "С чего начать")),
                "action", List.of("Открыть", "/guide.html#start")));
    }

    private String create(Object content) throws Exception {
        JsonNode draft = request("POST", DESK, content, 200);
        assertThat(draft.get("revision").asLong()).isEqualTo(1);
        assertThat(draft.get("dirty").asBoolean()).isTrue();
        assertThat(draft.get("published").isNull()).isTrue();
        assertThat(draft.get("publishedAt").isNull()).isTrue();
        String id = draft.get("id").asString();
        assertThat(id).matches("a-[0-9a-f-]{36}");
        return id;
    }

    private JsonNode change(String id, String action, long revision, int code) throws Exception {
        return request("POST", DESK + "/" + id + "/" + action, Map.of("revision", revision), code);
    }

    private JsonNode edit(String id, long revision, Object content, int code) throws Exception {
        return request("PUT", DESK + "/" + id, Map.of("revision", revision, "draft", content), code);
    }

    @Test void seedsArePublicAndOnlyTheEditorCanMutate() throws Exception {
        JsonNode seeds = publicList();
        assertThat(seeds.size()).isEqualTo(4);
        var ids = List.of("rail", "neighbors", "workshop", "walk");
        var entries = request("GET", DESK, null, 200);
        for (int i = 0; i < ids.size(); i++) {
            JsonNode story = seeds.get(i);
            assertThat(story.get("id").asString()).isEqualTo(ids.get(i));
            assertThat(story.get("revision").asLong()).isEqualTo(1);
            assertThat(Instant.parse(story.get("publishedAt").asString())).isNotNull();
            assertThat(story.get("sections").size()).isEqualTo(3);
            assertThat(story.propertyNames()).containsExactlyInAnyOrder(
                    "id", "revision", "publishedAt", "title", "image", "summary", "topic", "sections", "action");
            assertThat(entries.get(i).get("dirty").asBoolean()).isFalse();
            assertThat(entries.get(i).get("draft")).isEqualTo(entries.get(i).get("published"));
        }
        String active = session;
        session = null;
        request("GET", DESK, null, 401);
        request("POST", DESK, story("Текст", COVER), 401);
        edit("rail", 1, story("Попытка", COVER), 401);
        for (String action : List.of("publish", "discard", "unpublish")) change("rail", action, 1, 401);
        request("DELETE", DESK + "/rail?revision=1", null, 401);
        session = "invalid";
        request("GET", DESK, null, 401);
        session = active;
        db.update("UPDATE platform_user SET status='DISABLED' WHERE id=?", account);
        change("rail", "unpublish", 1, 403);
        assertThat(publicList()).isEqualTo(seeds);
    }

    @Test void draftsNeverLeakAndDiscardRestoresOnlyPublishedText() throws Exception {
        JsonNode before = publicList();
        String id = create(Map.of("title", "Только заголовок"));
        change(id, "publish", 1, 400);
        change(id, "discard", 1, 409);
        change(id, "unpublish", 1, 409);
        assertThat(publicList()).isEqualTo(before);
        var full = story("Новое депо", COVER);
        full.remove("action");
        edit(id, 1, full, 200);
        assertThat(change(id, "publish", 2, 200).get("dirty").asBoolean()).isFalse();
        JsonNode visible = publicList();
        assertThat(visible.size()).isEqualTo(5);
        assertThat(visible.get(0).get("title").asString()).isEqualTo("Новое депо");
        assertThat(visible.get(0).get("action").isNull()).isTrue();
        var pending = edit(id, 3, Map.of("title", "Не для читателей"), 200);
        assertThat(pending.get("dirty").asBoolean()).isTrue();
        assertThat(publicList()).isEqualTo(visible);
        assertThat(edit(id, 3, full, 409).get("code").asString()).isEqualTo("ARTICLE_CONFLICT");
        for (String action : List.of("publish", "discard", "unpublish")) change(id, action, 3, 409);
        change(id, "publish", 4, 400);
        request("DELETE", DESK + "/" + id + "?revision=4", null, 409);
        var reverted = change(id, "discard", 4, 200);
        assertThat(reverted.get("draft")).isEqualTo(reverted.get("published"));
        assertThat(reverted.get("dirty").asBoolean()).isFalse();
        assertThat(publicList()).isEqualTo(visible);
        edit(id, 5, Map.of("title", "Следующая редакция"), 200);
        var removed = change(id, "unpublish", 6, 200);
        assertThat(removed.get("draft").get("title").asString()).isEqualTo("Следующая редакция");
        assertThat(removed.get("published").isNull()).isTrue();
        assertThat(publicList()).isEqualTo(before);
        request("DELETE", DESK + "/" + id, null, 400);
        request("DELETE", DESK + "/" + id + "?revision=6", null, 409);
        request("DELETE", DESK + "/" + id + "?revision=7", null, 204);
        change(id, "publish", 7, 404);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM broadcast_post", Integer.class)).isZero();
    }

    @Test void concurrentUpdatesWithOneRevisionHaveOneWinner() throws Exception {
        String id = create(story("Исходник", COVER));
        var responses = List.of("А", "Б").stream().map(title -> http.sendAsync(
                jsonRequest("PUT", DESK + "/" + id, Map.of("revision", 1, "draft", story(title, COVER))),
                HttpResponse.BodyHandlers.discarding())).toList();
        assertThat(responses.stream().map(result -> result.join().statusCode()).toList()).containsExactlyInAnyOrder(200, 409);
        request("POST", DESK + "/" + id + "/publish", Map.of("revision", 2.5), 400);
        request("POST", DESK + "/" + id + "/publish", Map.of(), 400);
        change(id, "publish", 2, 200);
    }

    @Test void incompleteDraftsAllowedButInvalidFieldsAndUnsafeLinksAreRejected() throws Exception {
        request("POST", DESK, Map.of("title", " "), 400);
        request("POST", DESK, Map.of("title", "\u00a0\uFEFF\u200B"), 400);
        request("POST", DESK, Map.of("title", 42), 400);
        String id = create(Map.of("title", "Текст", "sections", List.of(List.of("", ""))));
        change(id, "publish", 1, 400);
        for (String link : List.of("https://example.org", "//example.org", "/../admin", "/#a%0Ab", "/guide.html#",
                "/news.html#x?url=1", "/rules.html#x\\evil", "/#a" + "x".repeat(160))) {
            edit(id, 1, Map.of("title", "Текст", "action", List.of("Сюда", link)), 400);
        }
        for (String image : List.of("assets/other.jpg", "upload_1-2-3-4-5", "upload_" + UUID.randomUUID())) {
            edit(id, 1, story("Текст", image), 400);
        }
        var over = List.of(Map.of("title", "a".repeat(121)), Map.of("topic", "a".repeat(49)),
                Map.of("summary", "a".repeat(421)), Map.of("action", List.of("a".repeat(65), "/#trip")),
                Map.of("sections", Collections.nCopies(17, List.of("Т", "А"))),
                Map.of("sections", List.of(Collections.nCopies(22, "Т"))),
                Map.of("sections", List.of(List.of("Т".repeat(121), "П"))),
                Map.of("sections", List.of(List.of("Т", "П".repeat(3001)))));
        for (var field : over) {
            var content = story("Перебор", COVER);
            content.putAll(field);
            edit(id, 1, content, 400);
        }
        var section = new ArrayList<>(List.of("Г"));
        section.addAll(Collections.nCopies(9, "П".repeat(3000)));
        section.add("П".repeat(2995));
        var exact = Map.of("title", "Т", "topic", "Т", "summary", "К", "image", COVER,
                "sections", List.of(section), "action", List.of("А", "/atlas.html"));
        edit(id, 1, exact, 200);
        section.set(0, "ГГ");
        edit(id, 2, exact, 400);
        change(id, "publish", 2, 200);
    }

    private byte[] picture(int rgb) throws Exception {
        var image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, rgb);
        var out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private String upload(byte[] picture) throws Exception {
        var response = http.send(to("/api/newsroom/media").header("Content-Type", "image/png")
                .POST(HttpRequest.BodyPublishers.ofByteArray(picture)).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        return json.readTree(response.body()).get("photoFileId").asString();
    }

    private void checkImage(String path, byte[] expected) throws Exception {
        var response = http.send(to(path).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
        if (expected == null) {
            assertThat(response.statusCode()).isEqualTo(404);
        } else {
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.headers().firstValue("Content-Type")).contains("image/png");
            assertThat(response.headers().firstValue("X-Content-Type-Options")).contains("nosniff");
            assertThat(response.body()).isEqualTo(expected);
        }
    }

    @Test void publicImageIsBoundToOneLivePublicationWithoutRevealingMediaIds() throws Exception {
        byte[] first = picture(0xcc0022);
        byte[] second = picture(0x0011bb);
        String firstUpload = upload(first);
        String secondUpload = upload(second);
        String id = create(story("Обложка", firstUpload));
        String endpoint = SITE + "/" + id + "/image";
        checkImage(endpoint + "?v=1", null);
        checkImage(SITE + "/rail/image?v=1", null);
        change(id, "publish", 1, 200);
        var release = publicList();
        assertThat(release.toString()).doesNotContain("upload_", firstUpload.substring(7), secondUpload.substring(7));
        assertThat(release.get(0).get("image").asString()).isEqualTo(endpoint + "?v=1");
        checkImage(endpoint, null);
        checkImage(endpoint + "?v=1", first);
        edit(id, 2, story("Замена", secondUpload), 200);
        assertThat(publicList()).isEqualTo(release);
        checkImage(endpoint + "?v=1", first);
        checkImage(endpoint + "?v=2", null);
        change(id, "publish", 3, 200);
        checkImage(endpoint + "?v=1", null);
        checkImage(endpoint + "?v=2", second);
        change(id, "unpublish", 4, 200);
        checkImage(endpoint + "?v=2", null);
        change(id, "publish", 5, 200);
        checkImage(endpoint + "?v=2", null);
        checkImage(endpoint + "?v=3", second);
    }
}

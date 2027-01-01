package dev.createserver.bot;

import java.net.InetAddress;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import okhttp3.OkHttpClient;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MayorNotificationsTest {
    private static final String APP = "https://example.com/mini/";
    private static final String API = "/api/internal/telegram/mayor/";
    private static final String SENT = "{\"ok\":true,\"result\":{\"message_id\":9}}";
    private final JsonMapper json = JsonMapper.builder().build();
    private final MockWebServer server = new MockWebServer();
    private BackendClient backend;
    private TelegramClient telegram;

    @BeforeEach void setup() throws Exception {
        server.start(InetAddress.getByName("127.0.0.1"), 0);
        URI base = URI.create("http://127.0.0.1:" + server.getPort() + "/");
        backend = new BackendClient(base, "private-test-secret", BotHttpClients.backend());
        telegram = new TelegramClient(base, new OkHttpClient.Builder().callTimeout(3, TimeUnit.SECONDS).build());
    }

    @AfterEach void close() throws Exception {
        server.shutdown();
    }

    private Map<String, Object> notice(long recipient, String section) {
        var row = new LinkedHashMap<String,Object>();
        row.put("id", UUID.randomUUID());
        row.put("attemptToken", UUID.randomUUID());
        row.put("telegramUserId", recipient);
        row.put("text", "Дела города\n<Новый> проект & задача");
        row.put("city", UUID.randomUUID());
        row.put("section", section);
        row.put("item", null);
        return row;
    }

    private void respond(Object body) {
        server.enqueue(new MockResponse().setBody(json.writeValueAsString(body)));
    }

    private RecordedRequest request(String path) throws Exception {
        var actual = server.takeRequest(1, TimeUnit.SECONDS);
        assertThat(actual).isNotNull();
        assertThat(actual.getPath()).isEqualTo(path);
        if (path.startsWith(API)) {
            assertThat(actual.getMethod()).isEqualTo("POST");
            assertThat(actual.getHeader("X-Bot-Service-Secret")).isEqualTo("private-test-secret");
        } else {
            assertThat(actual.getHeader("X-Bot-Service-Secret")).isNull();
        }
        return actual;
    }

    private JsonNode body(String path) throws Exception {
        return json.readTree(request(path).getBody().readUtf8());
    }

    private void assertAck(Map<String,Object> row, String outcome) throws Exception {
        JsonNode ack = body(API + "ack");
        assertThat(ack.size()).isEqualTo(3);
        assertThat(ack.path("id").asText()).isEqualTo(row.get("id").toString());
        assertThat(ack.path("attemptToken").asText()).isEqualTo(row.get("attemptToken").toString());
        assertThat(ack.path("outcome").asText()).isEqualTo(outcome);
    }

    @ParameterizedTest
    @ValueSource(strings = {"residents", "projects", "diplomacy", "treasury", "logistics", "announcements", "overview"})
    void privateNoticeOpensOnlyTheSpecifiedCityAndSection(String section) throws Exception {
        var row = notice(123456789012L, section);
        if (!section.equals("overview")) row.put("item", UUID.randomUUID());
        respond(List.of(row));
        server.enqueue(new MockResponse().setBody(SENT));
        respond(Map.of("accepted", true));

        MayorNotifications.deliver(backend, telegram, APP);
        assertThat(body(API + "claim").toString()).isEqualTo("{}");
        var message = body("/sendMessage");
        assertThat(message.path("chat_id").asLong()).isEqualTo(123456789012L);
        assertThat(message.path("text").asText()).contains("&lt;Новый&gt;", "&amp;");
        assertThat(message.toString()).doesNotContain("callback_data", row.get("attemptToken").toString(),
                row.get("id").toString(), "private-test-secret");
        var button = message.path("reply_markup").path("inline_keyboard").path(0).path(0);
        String link = APP + "?mayor=" + row.get("city") + "&section=" + section;
        if (row.get("item") != null) link += "&item=" + row.get("item");
        assertThat(button.path("web_app").path("url").asText()).isEqualTo(link);
        assertAck(row, "SENT");
        assertThat(server.getRequestCount()).isEqualTo(3);
    }

    @Test void noWebAppStillDeliversTextWithoutButton() throws Exception {
        var row = notice(102, "projects");
        respond(List.of(row, row));
        server.enqueue(new MockResponse().setBody(SENT));
        respond(Map.of("accepted", true));
        MayorNotifications.deliver(backend, telegram, null);
        request(API + "claim");
        assertThat(body("/sendMessage").toString()).contains("Дела города").doesNotContain("web_app", "?mayor=", "callback_data");
        assertAck(row, "SENT");
        assertThat(server.getRequestCount()).isEqualTo(3);
    }

    @Test void invalidDestinationOrLinkNeverReachesTelegram() throws Exception {
        var malformed = notice(901, "residents");
        malformed.put("item", "abc&section=projects");
        var fractional = notice(901, "overview");
        fractional.put("telegramUserId", 901.5);
        var rows = List.of(notice(-100123, "residents"), notice(0, "projects"),
                notice(901, "diplomacy&next=https://example.com"), malformed, fractional);
        respond(rows);
        for (var ignored : rows) respond(Map.of("accepted", true));
        MayorNotifications.deliver(backend, telegram, APP);
        request(API + "claim");
        for (var row : rows) assertAck(row, "FAILED");
        assertThat(server.getRequestCount()).isEqualTo(6);
    }

    @Test void neverResendsOnLostAckAndCompletesTheRemainingBatch() throws Exception {
        var a = notice(101, "projects");
        var b = notice(102, "diplomacy");
        var c = notice(103, "overview");
        respond(List.of(a, b, c));
        server.enqueue(new MockResponse().setBody(SENT));
        server.enqueue(new MockResponse().setResponseCode(503));
        server.enqueue(new MockResponse().setResponseCode(403).setBody("{\"ok\":false}"));
        respond(Map.of("accepted", true));
        server.enqueue(new MockResponse().setBody("malformed"));
        respond(Map.of("accepted", true));
        MayorNotifications.deliver(backend, telegram, APP);
        request(API + "claim");
        assertThat(body("/sendMessage").path("chat_id").asLong()).isEqualTo(101);
        assertAck(a, "SENT");
        assertThat(body("/sendMessage").path("chat_id").asLong()).isEqualTo(102);
        assertAck(b, "FAILED");
        assertThat(body("/sendMessage").path("chat_id").asLong()).isEqualTo(103);
        assertAck(c, "UNCERTAIN");
        assertThat(server.getRequestCount()).isEqualTo(7);
    }

    private Map<String,Object> profile(boolean linked, String role, String state) {
        var city = Map.of("name", "Порт", "role", role, "level", 2, "plots", 3, "blocks", 200, "members", List.of("engineer"));
        var account = Map.of("username", "engineer", "about", "", "cityState", state, "cities", List.of(city),
                "cityObservedAt", "2026-11-11T18:00:00Z");
        return Map.of("account", account, "minecraftLinked", linked, "onlineState", "OFFLINE");
    }

    @Test void cityShortcutRequiresCurrentOwnershipAndKeepsExistingNavigation() throws Exception {
        var active = BotControls.keyboard(new BackendClient.Account("engineer", "ACTIVE"), false);
        assertThat(active.getFirst()).contains("🏙 Города");
        assertThat(BotControls.keyboard(null, false).toString()).doesNotContain("Города");
        assertThat(BotControls.keyboard(new BackendClient.Account("engineer", "DISABLED"), false).toString()).doesNotContain("Города");
        respond(Map.of("platformUserId", UUID.randomUUID(), "username", "engineer", "status", "ACTIVE"));
        respond(profile(true, "OWNER", "CURRENT"));
        server.enqueue(new MockResponse().setBody(SENT));
        var handler = new BotHandler("test_bot", null, null, backend, telegram, Set.of(), APP);
        handler.handle(json.readTree("""
            {"message":{"message_id":1,"chat":{"type":"private","id":123},"from":{"id":123},"text":"🏙 Города"}}
            """));
        assertThat(server.takeRequest().getPath()).isEqualTo("/api/internal/telegram/users/123");
        assertThat(server.takeRequest().getPath()).isEqualTo("/api/internal/telegram/companion/123");
        var rows = body("/sendMessage").path("reply_markup").path("inline_keyboard");
        assertThat(rows.path(0).path(0).path("web_app").path("url").asText()).isEqualTo(APP + "?mayor=mine");
        assertThat(rows.toString()).contains("menu:v1:cities:0", "menu:v1:account");
        for (var data : List.of(profile(false, "OWNER", "CURRENT"), profile(true, "RESIDENT", "CURRENT"),
                profile(true, "OWNER", "STALE"))) {
            respond(data);
            assertThat(PlayerPanel.page(backend, 123, "cities", APP).app()).isNull();
        }
        respond(profile(true, "OWNER", "CURRENT"));
        assertThat(PlayerPanel.page(backend, 123, "cities").app()).isNull();
        respond(profile(true, "RESIDENT", "CURRENT"));
        var account = PlayerPanel.page(backend, 123, "account", APP);
        assertThat(account.app().url()).isEqualTo(APP);
        assertThat(account.inlineKeyboard(-123).toString()).doesNotContain("web_app");
    }

    @Test void globalMenuUsesOnlyTheConfiguredHttpsApplication() throws Exception {
        assertThat(MiniAppMenu.url(Map.of())).isNull();
        for (var invalid : List.of("http://example.org", APP + "?item=bad", APP + "#fragment", "https://user@example.com/")) {
            assertThatThrownBy(() -> MiniAppMenu.url(Map.of("MINI_APP_URL", invalid))).isInstanceOf(IllegalArgumentException.class);
        }
        respond(Map.of("ok", true));
        MiniAppMenu.send(server.url("/setChatMenuButton").uri(), MiniAppMenu.url(Map.of("MINI_APP_URL", APP)), new OkHttpClient());
        assertThat(body("/setChatMenuButton").path("menu_button").path("web_app").path("url").asText()).isEqualTo(APP);
    }
}

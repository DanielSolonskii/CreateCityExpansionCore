package dev.createserver.bot;

import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import okhttp3.OkHttpClient;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.*;

class DeliveryReliabilityTest {
    private final MockWebServer server = new MockWebServer();
    private final JsonMapper json = JsonMapper.builder().build();
    private TelegramClient telegram;
    private BackendClient backend;

    @BeforeEach void start() throws Exception {
        server.start(InetAddress.getByName("127.0.0.1"), 0);
        URI base = URI.create("http://127.0.0.1:" + server.getPort() + "/");
        backend = new BackendClient(base, "test-secret", HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build());
        telegram = new TelegramClient(base, new OkHttpClient());
    }

    @AfterEach void stop() throws Exception {
        server.close();
    }

    @Test void rejectedCallbackAndBrokenUpdateDoNotBlockTheNextChatOrReplayActions() throws Exception {
        server.enqueue(new MockResponse().setBody("""
            {"ok":true,"result":[{"update_id":11},{"update_id":12},{"update_id":12},
                {"update_id":13},{"update_id":14}]}
            """));
        server.enqueue(new MockResponse().setResponseCode(400).setBody("{\"ok\":false}"));
        server.enqueue(new MockResponse().setResponseCode(403).setBody("{\"ok\":false}"));
        server.enqueue(new MockResponse().setBody("{\"ok\":true,\"result\":[]}"));
        var handled = new ArrayList<Integer>();
        long offset = BotMain.pollOnce(telegram, 11, update -> {
            int id = update.path("update_id").asInt();
            handled.add(id);
            if (id == 11) telegram.answer("expired");
            if (id == 12) telegram.send(222, "Blocked", null);
            if (id == 13) throw new IllegalStateException();
        });
        assertThat(handled).containsExactly(11, 12, 13, 14);
        assertThat(offset).isEqualTo(15);
        assertThat(BotMain.pollOnce(telegram, offset, update -> fail("unexpected replay"))).isEqualTo(15);
        assertThat(server.getRequestCount()).isEqualTo(4);
        assertThat(server.takeRequest().getPath()).isEqualTo("/getUpdates");
        assertThat(server.takeRequest().getPath()).isEqualTo("/answerCallbackQuery");
        assertThat(server.takeRequest().getPath()).isEqualTo("/sendMessage");
        var next = server.takeRequest();
        assertThat(next.getPath()).isEqualTo("/getUpdates");
        assertThat(json.readTree(next.getBody().readUtf8()).path("offset").asLong()).isEqualTo(15);
    }

    @Test void pollingUsesTelegramRetryAfterAndPropagatesInterruption() throws Exception {
        server.enqueue(new MockResponse().setResponseCode(429)
            .setBody("{\"ok\":false,\"parameters\":{\"retry_after\":71}}"));
        assertThatThrownBy(() -> BotMain.pollOnce(telegram, 7, update -> fail("unexpected update")))
            .isInstanceOfSatisfying(TelegramClient.Rejected.class,
                error -> assertThat(BotMain.pollDelay(error)).isEqualTo(71));
        server.enqueue(new MockResponse().setBody("{\"ok\":true,\"result\":[{\"update_id\":7}]}"));
        assertThatThrownBy(() -> BotMain.pollOnce(telegram, 7, update -> { throw new InterruptedException(); }))
            .isInstanceOf(InterruptedException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"broadcasts", "support/notices"})
    void lostAckDoesNotStrandOtherAlreadyClaimedRecipients(String queue) throws Exception {
        boolean support = queue.startsWith("support");
        String api = "/api/internal/" + queue;
        var rows = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < 3; i++) {
            rows.add(Map.of(support ? "id" : "postId", UUID.randomUUID(), "attemptToken", UUID.randomUUID(),
                "telegramUserId", 200 + i, "text", "Notice " + i, "kind", "AVAILABILITY"));
        }
        server.enqueue(new MockResponse().setBody(json.writeValueAsString(rows)));
        for (int i = 0; i < rows.size(); i++) {
            server.enqueue(new MockResponse().setBody("{\"ok\":true,\"result\":{\"message_id\":15}}"));
            server.enqueue(i == 0 ? new MockResponse().setResponseCode(503) : new MockResponse().setResponseCode(204));
        }

        if (support) new BotSupportPanel(Set.of(111L), backend, telegram).deliver();
        else new BroadcastPanel(Set.of(111L), backend, telegram).deliver();

        assertThat(server.getRequestCount()).isEqualTo(7);
        assertThat(server.takeRequest().getPath()).isEqualTo(api + "/claim");
        for (var row : rows) {
            var send = server.takeRequest();
            assertThat(send.getPath()).isEqualTo("/sendMessage");
            assertThat(json.readTree(send.getBody().readUtf8()).path("chat_id").asInt()).isEqualTo(row.get("telegramUserId"));
            var ack = server.takeRequest();
            assertThat(ack.getPath()).isEqualTo(api + "/" + row.get(support ? "id" : "postId") + "/ack");
            var receipt = json.readTree(ack.getBody().readUtf8());
            assertThat(receipt.path("attemptToken").asText()).isEqualTo(row.get("attemptToken").toString());
            assertThat(receipt.path("outcome").asText()).isEqualTo("SENT");
        }
    }
}

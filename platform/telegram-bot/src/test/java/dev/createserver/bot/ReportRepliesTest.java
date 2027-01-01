package dev.createserver.bot;

import java.net.http.HttpClient;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import okhttp3.OkHttpClient;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.junit.jupiter.api.*;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.assertThat;

class ReportRepliesTest {
    private final MockWebServer server = new MockWebServer();
    private final JsonMapper json = JsonMapper.builder().build();
    private final UUID id = UUID.randomUUID();
    private ReportTopic topic;

    @BeforeEach void setup() throws Exception {
        server.start();
        topic = new ReportTopic("test",new BackendClient(server.url("/").uri(),"secret",HttpClient.newHttpClient()),
                new TopicTelegram(server.url("/tg/").uri(),new OkHttpClient()),Set.of(11L));
    }
    @AfterEach void close() throws Exception { server.shutdown(); }

    private void respond(Object body) {
        server.enqueue(new MockResponse().setBody(json.writeValueAsString(body)).addHeader("Content-Type","application/json"));
    }

    private Map<String,Object> message(long user) {
        var chat = Map.of("id",ReportTopic.CHAT);
        return Map.of("chat",chat,"from",Map.of("id",user),"message_id",65,"message_thread_id",829,
                "is_topic_message",true,"text","ответ <test>",
                "reply_to_message",Map.of("chat",chat,"from",Map.of("is_bot",true),"message_id",42,
                        "message_thread_id",829,"text","Обращение #старый репорт"));
    }

    private void click(long user, String choice) throws Exception {
        var callback = Map.of("id","abc","from",Map.of("id",user),"data","rr:" + choice + ":" + id,"message",message(22));
        assertThat(topic.handle(null,json.valueToTree(Map.of("callback_query",callback)))).isTrue();
    }

    @Test void onlySendsPlainTextAfterConfirmation() throws Exception {
        assertThat(topic.handle(null,json.valueToTree(Map.of("message",message(55))))).isFalse();
        assertThat(server.getRequestCount()).isZero();
        respond(Map.of("state","DRAFT","id",id,"player","Alice"));
        respond(Map.of("ok",true,"result",true));
        assertThat(topic.handle(null,json.valueToTree(Map.of("message",message(11))))).isTrue();
        var draft = server.takeRequest();
        assertThat(draft.getPath()).endsWith("/draft");
        assertThat(json.readTree(draft.getBody().readUtf8()).path("card").asLong()).isEqualTo(42);
        var prompt = json.readTree(server.takeRequest().getBody().readUtf8());
        assertThat(prompt.path("chat_id").asLong()).isEqualTo(ReportTopic.CHAT);
        assertThat(prompt.path("text").asText()).contains("Alice","ответ <test>");
        assertThat(prompt.at("/reply_markup/inline_keyboard/0/0/callback_data").asText()).isEqualTo("rr:y:" + id);
        assertThat(server.getRequestCount()).isEqualTo(2);
        respond(Map.of("state","SEND","recipient",123,"text","ответ <test>"));
        respond(Map.of("ok",true,"result",Map.of("chat",Map.of("id",123),"message_id",8)));
        server.enqueue(new MockResponse().setResponseCode(204));
        respond(Map.of("ok",true,"result",true));
        respond(Map.of("ok",true,"result",true));
        click(11,"y");
        assertThat(server.takeRequest().getPath()).endsWith("/decide");
        var dm = json.readTree(server.takeRequest().getBody().readUtf8());
        assertThat(dm.path("chat_id").asLong()).isEqualTo(123);
        assertThat(dm.has("parse_mode")).isFalse();
        assertThat(server.takeRequest().getBody().readUtf8()).contains("SENT");
        assertThat(server.getRequestCount()).isEqualTo(7);
    }

    @Test void cancellationAndForeignClicksNeverMessagePlayer() throws Exception {
        respond(Map.of("ok",true,"result",true));
        click(12,"y");
        assertThat(server.takeRequest().getPath()).endsWith("answerCallbackQuery");
        respond(Map.of("state","CANCELLED"));
        respond(Map.of("ok",true,"result",true));
        respond(Map.of("ok",true,"result",true));
        click(11,"n");
        assertThat(json.readTree(server.takeRequest().getBody().readUtf8()).path("send").asBoolean()).isFalse();
        assertThat(server.takeRequest().getPath()).endsWith("answerCallbackQuery");
        assertThat(server.takeRequest().getPath()).endsWith("editMessageText");
    }
}

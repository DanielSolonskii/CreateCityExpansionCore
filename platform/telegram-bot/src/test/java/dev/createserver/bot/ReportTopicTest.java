package dev.createserver.bot;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReportTopicTest {
    private final JsonMapper json = JsonMapper.builder().build();
    private final UUID report = UUID.randomUUID();
    private final UUID attempt = UUID.randomUUID();
    private final List<String> calls = new ArrayList<>();
    private HttpServer server;
    private ReportTopic topic;
    private BotHandler handler;
    private boolean mayWrite = true;
    private int sendStatus = 200;
    private int submitStatus = 200;
    private long resultThread = 829;
    private String state = "PENDING";
    private JsonNode card;
    private JsonNode outcome;
    private JsonNode submission;

    @BeforeEach void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            calls.add(path);
            int status = 200;
            Object result;
            if (path.endsWith("/head")) result = state.equals("DELIVERED") ? Map.of("thread", 829)
                : Map.of("thread", 829, "reportId", report, "state", state, "ready", true);
            else if (path.endsWith("/claim")) {
                state = "RECONCILE";
                result = List.of(Map.of("id", report, "attempt", attempt, "player", "<Player>",
                    "text", "Первый & второй\n\n<i>Абзац</i>"));
            } else if (path.endsWith("/outcome")) {
                outcome = json.readTree(exchange.getRequestBody());
                state = outcome.has("messageId") ? "DELIVERED" : "PENDING";
                result = Map.of();
            } else if (path.endsWith("/submit")) {
                submission = json.readTree(exchange.getRequestBody());
                status = submitStatus;
                result = Map.of("id", report, "cooldown", false);
            } else if (path.endsWith("/getChat")) {
                result = Map.of("id", ReportTopic.CHAT, "type", "supergroup", "is_forum", true);
            } else if (path.endsWith("/getMe")) {
                result = Map.of("id", 321);
            } else if (path.endsWith("/getChatMember")) {
                result = Map.of("status", mayWrite ? "administrator" : "left");
            } else if (path.endsWith("/sendChatAction")) {
                assertThat(json.readTree(exchange.getRequestBody()).path("message_thread_id").asLong()).isEqualTo(829);
                result = true;
            } else if (path.endsWith("/answerCallbackQuery") || path.endsWith("/editMessageText")
                    || path.endsWith("/editMessageReplyMarkup")) {
                result = true;
            } else if (path.endsWith("/sendMessage")) {
                card = json.readTree(exchange.getRequestBody());
                status = sendStatus;
                result = Map.of("message_id", 888, "chat", Map.of("id", ReportTopic.CHAT),
                    "message_thread_id", resultThread, "is_topic_message", true);
            } else {
                status = 404;
                result = Map.of();
            }
            if (status != 200) result = Map.of("ok", false, "error_code", status, "parameters", Map.of("retry_after", 50));
            else if (path.startsWith("/telegram/")) result = Map.of("ok", true, "result", result);
            byte[] payload = json.writeValueAsBytes(result);
            exchange.sendResponseHeaders(status, payload.length);
            try (var body = exchange.getResponseBody()) { body.write(payload); }
        });
        server.start();
        topic = worker();
        URI base = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        handler = new BotHandler("test_report_bot", null, new BackendClient(base, "test-secret", HttpClient.newHttpClient()),
            new TelegramClient(base.resolve("/telegram/"), new OkHttpClient()), Set.of(123L));
    }

    private ReportTopic worker() {
        URI base = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        return new ReportTopic("test_report_bot", new BackendClient(base, "test-secret", HttpClient.newHttpClient()),
            new TopicTelegram(base.resolve("/telegram/"), new OkHttpClient()), Set.of());
    }

    @AfterEach void stop() { server.stop(0); }

    @Test void writesOneEscapedCardAfterPreflightAndStoresMessageId() throws Exception {
        topic.deliver();
        assertThat(calls).containsExactly("/api/internal/report-topic/head", "/telegram/getChat", "/telegram/getMe",
            "/telegram/getChatMember", "/telegram/sendChatAction", "/api/internal/report-topic/claim",
            "/telegram/sendMessage", "/api/internal/report-topic/" + report + "/outcome");
        assertThat(card.path("chat_id").asLong()).isEqualTo(ReportTopic.CHAT);
        assertThat(card.path("message_thread_id").asLong()).isEqualTo(829);
        assertThat(card.path("text").asText()).isEqualTo("<b>Обращение #" + report + "</b>\n"
            + "<b>Игрок: &lt;Player&gt;</b>\n\nПервый &amp; второй\n\n&lt;i&gt;Абзац&lt;/i&gt;");
        assertThat(card.has("reply_markup")).isFalse();
        assertThat(outcome.path("messageId").asLong()).isEqualTo(888);
        worker().deliver();
        assertThat(calls.stream().filter("/telegram/sendMessage"::equals)).hasSize(1);
    }

    @Test void unavailableTopicLeavesQueueUnclaimed() throws Exception {
        mayWrite = false;
        topic.deliver();
        assertThat(state).isEqualTo("PENDING");
        assertThat(calls).doesNotContain("/api/internal/report-topic/claim", "/telegram/sendMessage");
    }

    @Test void mismatchedTelegramResponseRequiresReconciliationAcrossRestart() throws Exception {
        resultThread = 830;
        topic.deliver();
        assertThat(state).isEqualTo("RECONCILE");
        assertThat(outcome).isNull();
        worker().deliver();
        assertThat(calls.stream().filter("/telegram/sendMessage"::equals)).hasSize(1);
    }

    @Test void explicitFloodLimitPersistsRetryDelay() throws Exception {
        sendStatus = 429;
        topic.deliver();
        assertThat(outcome.path("retrySeconds").asInt()).isEqualTo(50);
        assertThat(outcome.has("messageId")).isFalse();
    }

    private JsonNode description(long user, String text) {
        var chat = Map.of("id", user, "type", "private");
        return json.valueToTree(Map.of("message", Map.of("message_id", 9, "chat", chat,
            "from", Map.of("id", user, "username", "telegram_player"), "text", text,
            "reply_to_message", Map.of("chat", chat, "text", ReportTopic.PROMPT,
                "from", Map.of("is_bot", true, "username", "test_report_bot")))));
    }

    @Test void acceptsReportFromUnlinkedTelegramUserAndPreservesParagraphs() throws Exception {
        String text = "Первый абзац\n\nВторой абзац";
        assertThat(topic.handle(handler, message(8, "/report"))).isTrue();
        assertThat(card.at("/reply_markup/force_reply").asBoolean()).isTrue();
        assertThat(topic.handle(handler, message(9, text))).isFalse();
        assertThat(submission).isNull();
        assertThat(topic.handle(handler, description(321, text))).isTrue();
        assertThat(submission.path("messageId").asLong()).isEqualTo(9);
        assertThat(submission.path("player").asText()).isEqualTo("@telegram_player");
        assertThat(submission.path("text").asText()).isEqualTo(text);
        assertThat(card.path("text").asText()).contains(report.toString(), "сохранено");
    }

    private JsonNode compose(String action) {
        return json.valueToTree(Map.of("callback_query", Map.of("id", "button", "data", action,
            "from", Map.of("id", 123), "message", Map.of("message_id", 7, "chat", Map.of("id", 123, "type", "private")))));
    }

    private JsonNode message(int id, String text) {
        return json.valueToTree(Map.of("update_id", id, "message", Map.of("message_id", id, "text", text,
            "from", Map.of("id", 123), "chat", Map.of("id", 123, "type", "private"))));
    }

    private void assertNoPendingInput() throws Exception {
        calls.clear();
        handler.handle(message(10, "Личное сообщение после смены раздела"));
        assertThat(calls).doesNotContain("/api/internal/community/action", "/api/internal/support/123/tickets",
            "/api/internal/broadcasts");
    }

    @ParameterizedTest
    @ValueSource(strings = {"community:reply:12345678-0000-0000-0000-000000000001", "support:new", "broadcast:new"})
    void reportLeavesPreviousComposer(String action) throws Exception {
        handler.handle(compose(action));
        assertThat(calls).contains("/telegram/answerCallbackQuery");
        assertThat(topic.handle(handler, message(9, "/report@test_report_bot Ошибка на сервере"))).isTrue();
        assertThat(submission).isNull();
        assertThat(card.path("text").asText()).isEqualTo(ReportTopic.PROMPT);
        assertNoPendingInput();
    }

    @Test void reportClearsReplyBeforeValidationEvenIfTelegramIsDown() throws Exception {
        handler.handle(compose("community:reply:" + report));
        sendStatus = 503;
        assertThatThrownBy(() -> topic.handle(handler, message(9, "/report"))).isInstanceOf(IOException.class);
        assertThat(submission).isNull();
        sendStatus = 200;
        assertNoPendingInput();
    }

    @Test void uncertainReportSubmissionDoesNotRetryOrResumePreviousReply() throws Exception {
        handler.handle(compose("community:reply:" + report));
        submitStatus = 503;
        assertThat(topic.handle(handler, message(9, "/report Ошибка на сервере"))).isTrue();
        assertThat(submission).isNull();
        assertThat(topic.handle(handler, description(123, "Ошибка на сервере"))).isTrue();
        assertThat(calls).containsOnlyOnce("/api/internal/report-topic/submit");
        assertThat(card.path("text").asText()).contains("Не удалось проверить", "/support").doesNotContain("сохранено.");
        assertNoPendingInput();
    }

    @Test void groupReportCannotCancelPrivateReply() throws Exception {
        handler.handle(compose("community:reply:" + report));
        JsonNode group = json.valueToTree(Map.of("message", Map.of("message_id", 9,
            "from", Map.of("id", 123), "chat", Map.of("id", -321, "type", "group"), "text", "/report Вопрос")));
        assertThat(topic.handle(handler, group)).isFalse();
        handler.handle(message(10, "Ответ игроку"));
        assertThat(submission).isNull();
        assertThat(calls).containsOnlyOnce("/api/internal/community/action");
    }

    @Test void undeliveredReplyPromptDoesNotCaptureNextMessage() throws Exception {
        sendStatus = 503;
        assertThatThrownBy(() -> handler.handle(compose("community:reply:" + report))).isInstanceOf(IOException.class);
        sendStatus = 200;
        assertNoPendingInput();
    }

    @Test void failedReplyConfirmationDoesNotCaptureNextMessage() throws Exception {
        handler.handle(compose("community:reply:" + report));
        sendStatus = 503;
        assertThatThrownBy(() -> handler.handle(message(9, "Первое сообщение"))).isInstanceOf(IOException.class);
        assertThat(calls).containsOnlyOnce("/api/internal/community/action");
        sendStatus = 200;
        assertNoPendingInput();
    }
}

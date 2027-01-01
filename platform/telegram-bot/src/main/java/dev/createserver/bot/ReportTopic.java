package dev.createserver.bot;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

final class ReportTopic {
    static final long CHAT = -1003977444504L;
    static final long ANCHOR = 829;
    private static final String API = "/api/internal/report-topic";
    private final BackendClient backend;
    private final TopicTelegram telegram;
    private final Set<Long> admins;
    private final Pattern submit;
    private final String botUsername;
    static final String PROMPT = "Опишите проблему отдельным ответом на это сообщение (от 5 до 1000 символов). Текст в команде /report не принимается.";
    private final Pattern bind;
    private final ReportReplies replies;
    private Instant retryAt = Instant.MIN;

    ReportTopic(String username, BackendClient backend, TopicTelegram telegram, Set<Long> admins) {
        this.backend = backend;
        this.telegram = telegram;
        this.admins = admins;
        this.botUsername = username;
        this.replies = new ReportReplies(backend, telegram, admins);
        String suffix = "(?:@" + Pattern.quote(username) + ")?";
        submit = Pattern.compile("(?is)^/report" + suffix + "(?:\\s(.*))?$");
        bind = Pattern.compile("(?i)^/reporttopic" + suffix + "$");
    }

    boolean handle(BotHandler handler, JsonNode update) throws IOException, InterruptedException {
        if (replies.handle(update)) return true;
        var message = update.path("message");
        var sender = message.path("from");
        long userId = sender.path("id").asLong();
        long chatId = message.path("chat").path("id").asLong();
        if (userId <= 0 || sender.path("is_bot").asBoolean() || message.has("forward_origin")) return false;
        String text = message.path("text").asText();
        if (chatId == CHAT && admins.contains(userId) && bind.matcher(text).matches()) {
            var anchor = message.path("reply_to_message");
            long thread = message.path("message_thread_id").asLong();
            if (anchor.path("message_id").asLong() == ANCHOR && thread > 0
                && message.path("is_topic_message").asBoolean()
                && anchor.path("chat").path("id").asLong() == CHAT
                && (anchor.path("message_thread_id").asLong() == thread
                    || (thread == ANCHOR && anchor.has("forum_topic_created")))) {
                try {
                    telegram.verifyReportTopic(CHAT, thread);
                    backend.deviceRequest(API + "/destination", Map.of("admin", userId, "thread", thread));
                    System.out.println("Verified report topic " + CHAT + "/" + thread);
                } catch (IOException failure) {
                    System.err.println("Cannot verify or save report topic " + CHAT + "/" + thread);
                }
            }
            return true;
        }

        if (chatId != userId || !message.path("chat").path("type").asText().equals("private")) return false;
        if (submit.matcher(text).matches()) {
            handler.leaveInput(userId);
            telegram.promptReport(chatId, PROMPT);
            return true;
        }
        var prompt = message.path("reply_to_message");
        if (text.startsWith("/") || !message.has("text") || prompt.has("forward_origin")
                || prompt.path("chat").path("id").asLong() != chatId
                || !prompt.path("from").path("is_bot").asBoolean()
                || !botUsername.equalsIgnoreCase(prompt.path("from").path("username").asText(""))
                || !PROMPT.equals(prompt.path("text").asText(""))) return false;
        handler.leaveInput(userId);
        String body = text.strip();
        if (body.length() < 5 || body.length() > 1000
            || body.chars().anyMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\t')) {
            telegram.promptReport(chatId, PROMPT);
            return true;
        }
        String username = sender.path("username").asText();
        String name = (sender.path("first_name").asText() + " " + sender.path("last_name").asText())
            .replaceAll("[\\p{Cntrl}\\p{Zl}\\p{Zp}]+", " ").strip();
        String player = username.matches("[A-Za-z0-9_]{1,32}") ? "@" + username : name;
        if (player.isBlank()) player = "Игрок Telegram";
        if (player.codePointCount(0, player.length()) > 75) player = player.substring(0, player.offsetByCodePoints(0, 75));

        String reply;
        try {
            var saved = backend.deviceRequest(API + "/submit", Map.of("userId", userId,
                "messageId", message.path("message_id").asLong(), "player", player, "text", body));
            reply = saved.path("cooldown").asBoolean()
                ? "Подождите минуту и снова введите /report."
                : "Обращение #" + UUID.fromString(saved.path("id").asText()) + " сохранено.";
        } catch (IOException | IllegalArgumentException unavailable) {
            reply = "Не удалось проверить, сохранилось ли обращение. Чтобы избежать дубля, "
                + "не повторяйте команду сразу. Если нужна помощь, напишите в поддержку через /support.";
        }
        telegram.send(chatId, reply, null);
        return true;
    }

    void deliver() throws InterruptedException {
        if (Instant.now().isBefore(retryAt)) return;
        try {
            var head = backend.deviceRequest(API + "/head", null);
            String report = head.path("reportId").asText("");
            if (report.isEmpty()) return;
            if (head.path("state").asText().equals("RECONCILE")) {
                defer("report " + UUID.fromString(report) + " needs reconciliation", 60);
                return;
            }
            if (!head.path("ready").asBoolean()) return;
            long thread = head.path("thread").asLong();
            if (thread <= 0) throw new IOException("Report thread missing");
            telegram.verifyReportTopic(CHAT, thread);
            var claims = backend.deviceRequest(API + "/claim", Map.of("thread", thread, "reportId", report));
            if (!claims.isArray() || claims.size() > 1) throw new IOException("Invalid report claim");
            if (claims.isEmpty()) return;
            var claim = claims.get(0);
            UUID id = UUID.fromString(claim.path("id").asText());
            UUID attempt = UUID.fromString(claim.path("attempt").asText());
            if (!id.toString().equals(report)) throw new IOException("Mismatched report claim");

            long messageId;
            try {
                messageId = telegram.sendReportCard(CHAT, thread,
                    card(id, claim.path("player").asText(), claim.path("text").asText()));
            } catch (TopicTelegram.Rejected rejected) {
                if (!rejected.explicit() || !Set.of(400, 401, 403, 429).contains(rejected.status())) throw rejected;
                int retry = rejected.status() == 429 ? Math.max(4, rejected.retryAfter()) : 60;
                backend.deviceRequest(API + "/" + id + "/outcome", Map.of("attempt", attempt, "retrySeconds", retry));
                defer("Telegram rejected the message (HTTP " + rejected.status() + ")", retry);
                return;
            }
            backend.deviceRequest(API + "/" + id + "/outcome", Map.of("attempt", attempt, "messageId", messageId));
        } catch (TopicTelegram.Rejected rejected) {
            defer("Telegram unavailable (HTTP " + rejected.status() + ")", Math.max(30, rejected.retryAfter()));
        } catch (IOException | RuntimeException failure) {
            defer("queue or Telegram topic unavailable, check pending delivery state", 30);
        }
    }

    private void defer(String reason, long seconds) {
        retryAt = Instant.now().plus(Duration.ofSeconds(seconds));
        System.err.println("Report topic " + CHAT + " delivery deferred: " + reason);
    }

    static String card(UUID id, String player, String text) {
        return "<b>Обращение #" + id + "</b>\n<b>Игрок: " + html(player) + "</b>\n\n" + html(text);
    }

    private static String html(String content) {
        return content.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}

package dev.createserver.bot;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/** Claims are already scoped to a linked mayor and their preferences by the backend. */
final class MayorNotifications {
    private static final String API = "/api/internal/telegram/mayor/";
    private static final Map<String, String> SECTIONS = Map.of(
            "residents", "Жители", "projects", "Проекты", "diplomacy", "Дипломатия",
            "treasury", "Казна", "logistics", "Логистика", "announcements", "Объявления",
            "overview", "Обзор города");

    private MayorNotifications() {}

    static void deliver(BackendClient backend, TelegramClient telegram, String appUrl) throws InterruptedException {
        JsonNode rows;
        try {
            rows = backend.deviceRequest(API + "claim", Map.of());
            if (!rows.isArray() || rows.size() > 5) throw new IOException("Invalid mayor notice batch");
        } catch (IOException unavailable) {
            System.err.println("Mayor notifications deferred.");
            return;
        }
        var seen = new HashSet<UUID>();
        for (var row : rows) {
            try {
                UUID id = uuid(row.path("id"));
                UUID attempt = uuid(row.path("attemptToken"));
                if (!seen.add(id)) continue;
                String outcome = send(row, telegram, appUrl);
                var ack = backend.deviceRequest(API + "ack",
                        Map.of("id", id, "attemptToken", attempt, "outcome", outcome));
                if (!ack.path("accepted").asBoolean()) throw new IOException("Unconfirmed notice");
            } catch (IllegalArgumentException | IOException unavailable) {
                // Never resend an ambiguous delivery. Finish the rest of the already claimed batch.
                System.err.println("Mayor notice could not be acknowledged.");
            }
        }
    }

    private static String send(JsonNode row, TelegramClient telegram, String appUrl) throws InterruptedException {
        var recipient = row.path("telegramUserId");
        var text = row.path("text");
        String section = row.path("section").asText("");
        if (!recipient.isIntegralNumber() || !recipient.canConvertToLong() || recipient.asLong() <= 0
                || !text.isTextual() || text.asText().isBlank() || text.asText().length() > 4000
                || !SECTIONS.containsKey(section)) return "FAILED";
        try {
            UUID city = uuid(row.path("city"));
            UUID item = row.hasNonNull("item") ? uuid(row.path("item")) : null;
            var page = new BotPage(text.asText(), List.of());
            if (appUrl != null) {
                String url = appUrl + "?mayor=" + city + "&section=" + section + (item == null ? "" : "&item=" + item);
                page = page.withApp(item == null ? SECTIONS.get(section) : "Открыть дело", url);
            }
            telegram.sendPage(recipient.asLong(), page);
            return "SENT";
        } catch (IllegalArgumentException invalid) {
            return "FAILED";
        } catch (TelegramClient.Rejected rejected) {
            return rejected.status() >= 500 ? "UNCERTAIN" : "FAILED";
        } catch (IOException uncertain) {
            return "UNCERTAIN";
        }
    }

    private static UUID uuid(JsonNode node) {
        String raw = node.asText("");
        UUID value = UUID.fromString(raw);
        if (!value.toString().equalsIgnoreCase(raw)) throw new IllegalArgumentException("Invalid notice ID");
        return value;
    }
}

package dev.createserver.bot;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

final class ReportReplies {
    private static final String API = "/api/internal/report-topic/replies";
    private static final long CHAT = ReportTopic.CHAT;
    private final BackendClient backend;
    private final TopicTelegram telegram;
    private final Set<Long> admins;

    ReportReplies(BackendClient backend, TopicTelegram telegram, Set<Long> admins) {
        this.backend = backend;
        this.telegram = telegram;
        this.admins = admins;
    }

    boolean handle(JsonNode update) throws IOException, InterruptedException {
        var callback = update.path("callback_query");
        String data = callback.path("data").asText("");
        if (data.startsWith("rr:")) {
            decide(callback, data);
            return true;
        }
        var message = update.path("message");
        var card = message.path("reply_to_message");
        var sender = message.path("from");
        long admin = sender.path("id").asLong();
        long thread = message.path("message_thread_id").asLong();
        long source = message.path("message_id").asLong();
        String text = message.path("text").asText("").strip();
        if (message.path("chat").path("id").asLong() != CHAT || !admins.contains(admin)
                || sender.path("is_bot").asBoolean() || message.has("sender_chat") || message.has("forward_origin")
                || !message.path("is_topic_message").asBoolean() || thread <= 0 || source <= 0
                || card.path("chat").path("id").asLong() != CHAT || card.path("message_thread_id").asLong() != thread
                || !card.path("from").path("is_bot").asBoolean() || card.has("forward_origin")
                || card.path("message_id").asLong() <= 0 || !card.path("text").asText("").startsWith("Обращение #")
                || text.isEmpty() || text.startsWith("/")) return false;

        if (text.length() > 3000) {
            telegram.replyPrompt(thread,source,"Сократите ответ до 3000 символов.",List.of());
            return true;
        }
        JsonNode draft;
        try {
            draft = backend.deviceRequest(API + "/draft",Map.of("admin",admin,"thread",thread,
                    "card",card.path("message_id").asLong(),"source",source,"text",text));
        } catch (IOException failure) {
            telegram.replyPrompt(thread,source,"Не удалось создать черновик. Игроку ничего не отправлено.",List.of());
            return true;
        }
        switch (draft.path("state").asText("")) {
            case "DRAFT" -> {
                UUID id = UUID.fromString(draft.path("id").asText());
                telegram.replyPrompt(thread, source, "Отправить игроку " + draft.path("player").asText()
                        + " в личные сообщения?\nПодтвердите в течение 10 минут.\n\n" + text,
                        List.of(List.of(Map.of("text","Отправить игроку","callback_data","rr:y:" + id),
                                        Map.of("text","Отменить","callback_data","rr:n:" + id))));
            }
            case "UNBOUND" -> telegram.replyPrompt(thread,source,"Нет привязанного Telegram. Ответ не отправлен.",List.of());
            case "UNKNOWN" -> telegram.replyPrompt(thread,source,"Карточка не найдена. Ответ не отправлен.",List.of());
        }
        return true;
    }

    private void decide(JsonNode query, String data) throws IOException, InterruptedException {
        var sender = query.path("from");
        long admin = sender.path("id").asLong();
        var message = query.path("message");
        long thread = message.path("message_thread_id").asLong();
        String callbackId = query.path("id").asText();
        if (!admins.contains(admin) || sender.path("is_bot").asBoolean()
                || message.path("chat").path("id").asLong() != CHAT || thread <= 0
                || message.has("forward_origin") || !message.path("is_topic_message").asBoolean()
                || !data.matches("rr:[yn]:[a-f0-9-]{36}")) {
            telegram.answer(callbackId,"Нет доступа к ответу.");
            return;
        }
        String path = API + "/" + UUID.fromString(data.substring(5));
        JsonNode decision;
        try {
            decision = backend.deviceRequest(path + "/decide",Map.of("admin",admin,"thread",thread,"send",data.startsWith("rr:y:")));
        } catch (IOException unavailable) {
            telegram.answer(callbackId,"Не удалось проверить ответ. Проверьте статус повторным нажатием.");
            return;
        }
        String state = decision.path("state").asText();
        if (state.equals("DENIED")) {
            telegram.answer(callbackId,"Подтвердить или отменить может только автор ответа.");
            return;
        }
        if (state.equals("SEND")) {
            long recipient = decision.path("recipient").asLong();
            String text = decision.path("text").asText("");
            if (recipient <= 0 || text.isBlank()) throw new IOException("Invalid reply destination");
            try {
                telegram.sendPlayerReply(recipient,text);
                state = "SENT";
            } catch (TopicTelegram.Rejected rejected) {
                state = rejected.explicit() && rejected.status() < 500 ? "FAILED" : "UNCERTAIN";
            } catch (IOException uncertain) {
                state = "UNCERTAIN";
            }
            try {
                backend.deviceRequest(path + "/result",Map.of("admin",admin,"state",state));
            } catch (IOException unavailable) {
                System.err.println("Could not record report reply outcome " + state + " for " + data.substring(5));
            }
        }
        String status = switch (state) {
            case "SENT" -> "Ответ отправлен игроку в Telegram.";
            case "CANCELLED" -> "Отправка отменена.";
            case "FAILED" -> "Telegram отклонил сообщение. Ответ не доставлен.";
            case "EXPIRED" -> "Срок истёк или привязка изменилась. Ответьте на карточку заново.";
            default -> "Доставка не подтверждена. Повторно не отправляем.";
        };
        try { telegram.answer(callbackId,status); }
        catch (IOException expired) { /* The confirmation message still needs its final status. */ }
        if (!state.equals("SENDING"))
            telegram.editPage(CHAT,message.path("message_id").asLong(),new BotPage(status,List.of()));
    }
}

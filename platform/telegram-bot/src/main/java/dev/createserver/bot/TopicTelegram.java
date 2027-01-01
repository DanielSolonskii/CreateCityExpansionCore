package dev.createserver.bot;

import java.io.IOException;
import java.net.URI;
import okhttp3.*;
import java.util.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

public final class TopicTelegram {
    private final URI apiRoot;
    private final OkHttpClient http;
    private final JsonMapper json = JsonMapper.builder().build();
    public TopicTelegram(String token, OkHttpClient http) {
        this(URI.create("https://api.telegram.org/bot" + token + "/"), http);
    }
    // Injectable local fake API for tests; production always uses the official HTTPS endpoint.
    TopicTelegram(URI apiRoot, OkHttpClient http) { this.apiRoot = apiRoot; this.http = http; }

    public JsonNode updates(long offset) throws IOException, InterruptedException {
        return post("getUpdates", Map.of("offset", offset, "timeout", 30, "allowed_updates", List.of("message", "callback_query")));
    }
    /** Fixed Telegram host only. Never expose or log token-bearing file URLs. */
    byte[] photo(String fileId)throws IOException,InterruptedException{
        if(!fileId.matches("[A-Za-z0-9_-]{1,512}"))throw new IOException("Invalid photo");
        var file=post("getFile",Map.of("file_id",fileId));String path=file.path("file_path").asText();
        if(!path.matches("photos/[A-Za-z0-9_./-]{1,250}")||path.contains("..")||file.path("file_size").asLong()>8*1024*1024)throw new IOException("Invalid photo metadata");
        String tokenPath=apiRoot.getPath().substring(1);URI url=apiRoot.resolve("/file/"+tokenPath+path);
        try(var response=http.newCall(new Request.Builder().url(url.toString()).get().build()).execute()){
            if(!response.isSuccessful()||response.body()==null)throw new IOException("Photo unavailable");
            try(var stream=response.body().byteStream()){byte[] bytes=stream.readNBytes(8*1024*1024+1);if(bytes.length>8*1024*1024||!validPhoto(bytes))throw new IOException("Invalid image");return bytes;}
        }
    }
    static boolean validPhoto(byte[] b){return b.length>=3&&(b[0]&255)==255&&(b[1]&255)==216&&(b[2]&255)==255||b.length>=8&&b[0]==(byte)137&&b[1]==80&&b[2]==78&&b[3]==71&&b[4]==13&&b[5]==10&&b[6]==26&&b[7]==10;}
    public void send(long chatId, String message, String launcherUrl) throws IOException, InterruptedException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("chat_id", chatId); body.put("text", message);
        if (launcherUrl != null) {
            body.put("reply_markup", Map.of("inline_keyboard", List.of(List.of(
                    Map.of("text", "Скачать launcher", "url", launcherUrl)))));
        }
        post("sendMessage", body);
    }
    public long sendPage(long chatId, BotPage page) throws IOException, InterruptedException {
        long id = post("sendMessage", pageBody(chatId, page)).path("message_id").asLong();
        if (id <= 0) throw new IOException("Invalid Telegram message response");
        return id;
    }
    /** Plain text/caption: admin input never becomes Telegram markup or a remote URL. */
    public long sendPost(long chatId,String text,String photoFileId) throws IOException,InterruptedException {
        Map<String,Object> body=new LinkedHashMap<>();body.put("chat_id",chatId);
        if(photoFileId==null)body.put("text",text);
        else {body.put("photo",photoFileId);body.put("caption",text);}
        long id=post(photoFileId==null?"sendMessage":"sendPhoto",body).path("message_id").asLong();
        if(id<=0)throw new IOException("Invalid Telegram message response");return id;
    }
    public static final class Rejected extends IOException {
        private final int status,retryAfter;
        private final boolean explicit;
        Rejected(int status,int retryAfter){this(status,retryAfter,false);}
        Rejected(int status,int retryAfter,boolean explicit){super("Telegram communication failed");this.status=status;this.retryAfter=retryAfter;this.explicit=explicit;}
        public int status(){return status;}public int retryAfter(){return retryAfter;}
        boolean explicit(){return explicit;}
    }
    void verifyReportTopic(long chatId, long thread) throws IOException, InterruptedException {
        var chat = post("getChat", Map.of("chat_id", chatId));
        if (chat.path("id").asLong() != chatId || !chat.path("type").asText().equals("supergroup")
            || !chat.path("is_forum").asBoolean()) throw new IOException("Report forum unavailable");
        long botId = post("getMe", Map.of()).path("id").asLong();
        if (botId <= 0) throw new IOException("Telegram bot identity unavailable");
        var member = post("getChatMember", Map.of("chat_id", chatId, "user_id", botId));
        boolean mayWrite = switch (member.path("status").asText()) {
            case "creator", "administrator" -> true;
            case "member" -> chat.path("permissions").path("can_send_messages").asBoolean();
            case "restricted" -> member.path("is_member").asBoolean() && member.path("can_send_messages").asBoolean();
            default -> false;
        };
        if (!mayWrite) throw new IOException("Bot cannot write to report forum");
        if (!post("sendChatAction", Map.of("chat_id", chatId, "message_thread_id", thread,
            "action", "typing")).asBoolean()) throw new IOException("Report topic unavailable");
    }

    void promptReport(long chatId, String text) throws IOException, InterruptedException {
        post("sendMessage", Map.of("chat_id", chatId, "text", text,
            "reply_markup", Map.of("force_reply", true, "input_field_placeholder", "Описание проблемы")), true);
    }

    void replyPrompt(long thread, long source, String text, List<List<Map<String,String>>> keyboard)
            throws IOException, InterruptedException {
        post("sendMessage", Map.of("chat_id", ReportTopic.CHAT, "message_thread_id", thread,
                "reply_parameters", Map.of("message_id", source), "text", text,
                "link_preview_options", Map.of("is_disabled", true),
                "reply_markup", Map.of("inline_keyboard", keyboard)), true);
    }

    void sendPlayerReply(long recipient, String text) throws IOException, InterruptedException {
        var sent = post("sendMessage", Map.of("chat_id", recipient, "text", text,
                "link_preview_options", Map.of("is_disabled", true)), true);
        if (sent.path("chat").path("id").asLong() != recipient || sent.path("message_id").asLong() <= 0)
            throw new IOException("Unconfirmed player reply");
    }

    long sendReportCard(long chatId, long thread, String html) throws IOException, InterruptedException {
        var sent = post("sendMessage", Map.of("chat_id", chatId, "message_thread_id", thread,
            "text", html, "parse_mode", "HTML", "link_preview_options", Map.of("is_disabled", true)), true);
        long messageId = sent.path("message_id").asLong();
        if (messageId <= 0 || sent.path("chat").path("id").asLong() != chatId
            || sent.path("message_thread_id").asLong() != thread || !sent.path("is_topic_message").asBoolean())
            throw new IOException("Unconfirmed report topic delivery");
        return messageId;
    }
    /** False only for an explicitly missing/uneditable message, never for transport failures. */
    public boolean editPage(long chatId, long messageId, BotPage page) throws IOException, InterruptedException {
        Map<String, Object> body = pageBody(chatId, page);
        body.put("message_id", messageId);
        try { post("editMessageText", body); return true; }
        catch (EditRejected exception) { return exception.unchanged; }
    }
    /** Retire only the old menu's buttons; never delete conversation history. */
    public void clearKeyboard(long chatId, long messageId) throws IOException, InterruptedException {
        post("editMessageReplyMarkup", Map.of("chat_id", chatId, "message_id", messageId,
                "reply_markup", Map.of("inline_keyboard", List.of())));
    }
    private Map<String, Object> pageBody(long chatId, BotPage page) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("chat_id", chatId); body.put("text", page.html());
        body.put("parse_mode", "HTML");
        body.put("reply_markup", Map.of("inline_keyboard", page.keyboard()));
        body.put("link_preview_options", Map.of("is_disabled", true));
        return body;
    }
    private JsonNode post(String method, Object body) throws IOException, InterruptedException {
        return post(method, body, false);
    }

    private JsonNode post(String method, Object body, boolean oneShot) throws IOException, InterruptedException {
        RequestBody payload = RequestBody.create(json.writeValueAsString(body), MediaType.get("application/json"));
        // A report card must survive an ambiguous response as a single attempt, including HTTP follow-ups.
        RequestBody requestBody = oneShot ? new RequestBody() {
            @Override public MediaType contentType() { return payload.contentType(); }
            @Override public long contentLength() throws IOException { return payload.contentLength(); }
            @Override public boolean isOneShot() { return true; }
            @Override public void writeTo(okio.BufferedSink sink) throws IOException { payload.writeTo(sink); }
        } : payload;
        Request request = new Request.Builder().url(apiRoot.resolve(method).toString())
                .post(requestBody).build();
        try (Response response = http.newCall(request).execute()) {
            if (response.body() == null) { throw new IOException("Telegram request failed"); }
            JsonNode result;
            try { result = json.readTree(response.body().string()); }
            catch (RuntimeException exception) { throw new IOException("Invalid Telegram response"); }
            if (response.code() == 400 && method.equals("editMessageText")) {
                String description = result.path("description").asText().toLowerCase(Locale.ROOT);
                if (description.contains("message is not modified")) throw new EditRejected(true);
                if (description.contains("message to edit not found") || description.contains("message can't be edited"))
                    throw new EditRejected(false);
            }
            if (response.code() != 200 || !result.path("ok").asBoolean()) {
                boolean explicit = result.path("ok").isBoolean() && !result.path("ok").asBoolean()
                    && result.path("error_code").asInt() == response.code();
                throw new Rejected(response.code(),Math.min(86400,Math.max(1,result.path("parameters").path("retry_after").asInt(30))),explicit);
            }
            return result.path("result");
        } catch (EditRejected exception) {
            throw exception;
        } catch (Rejected exception) {
            throw exception;
        } catch (IOException | RuntimeException exception) {
            // URLs, proxy credentials and response bodies never escape into diagnostics.
            throw new IOException("Telegram communication failed");
        }
    }
    private static final class EditRejected extends IOException {
        private final boolean unchanged;
        EditRejected(boolean unchanged) { super("Telegram message edit unavailable"); this.unchanged = unchanged; }
    }
    public void confirmation(long chatId, String username, String ticket) throws IOException, InterruptedException {
        post("sendMessage", Map.of("chat_id", chatId,
            "text", "Вы подтверждаете регистрацию RE:CREATED для аккаунта " + username +
                ". Подтверждайте только свой аккаунт. Если это не ваш запрос, не нажимайте кнопку.",
            "reply_markup", Map.of("inline_keyboard", List.of(List.of(Map.of(
                "text", "Подтвердить регистрацию", "callback_data", "verify:" + ticket))))));
    }
    public void answer(String callbackId) throws IOException, InterruptedException {
        post("answerCallbackQuery", Map.of("callback_query_id", callbackId));
    }
    public void answer(String callbackId, String text) throws IOException, InterruptedException {
        post("answerCallbackQuery", Map.of("callback_query_id", callbackId, "text", text));
    }
}

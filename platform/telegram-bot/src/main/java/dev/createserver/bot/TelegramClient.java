package dev.createserver.bot;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.Request.Builder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

public final class TelegramClient {
   private final URI apiRoot;
   private final OkHttpClient http;
   private final String mediaDirectory;
   private final JsonMapper json = JsonMapper.builder().build();

   public TelegramClient(String token, OkHttpClient http) {
      this(URI.create("https://api.telegram.org/bot" + token + "/"), http);
   }

   TelegramClient(URI apiRoot, OkHttpClient http) {
      this(apiRoot, http, System.getenv("COMPANION_MEDIA_DIR"));
   }

   TelegramClient(URI apiRoot, OkHttpClient http, String mediaDirectory) {
      this.apiRoot = apiRoot;
      this.http = http;
      this.mediaDirectory = mediaDirectory;
   }

   public JsonNode updates(long offset) throws IOException, InterruptedException {
      return this.post("getUpdates", Map.of("offset", offset, "timeout", 30, "allowed_updates", List.<String>of("message", "callback_query")));
   }

   byte[] photo(String fileId) throws IOException, InterruptedException {
      if (!fileId.matches("[A-Za-z0-9_-]{1,512}")) {
         throw new IOException("Invalid photo");
      } else {
         JsonNode file = this.post("getFile", Map.of("file_id", fileId));
         String path = file.path("file_path").asText();
         if (path.matches("photos/[A-Za-z0-9_./-]{1,250}") && !path.contains("..") && file.path("file_size").asLong() <= 8388608L) {
            String tokenPath = this.apiRoot.getPath().substring(1);
            URI url = this.apiRoot.resolve("/file/" + tokenPath + path);
            Response response = this.http.newCall(new Builder().url(url.toString()).get().build()).execute();

            byte[] var9;
            try {
               if (!response.isSuccessful() || response.body() == null) {
                  throw new IOException("Photo unavailable");
               }

               try (InputStream stream = response.body().byteStream()) {
                  byte[] bytes = stream.readNBytes(8388609);
                  if (bytes.length > 8388608 || !validPhoto(bytes)) {
                     throw new IOException("Invalid image");
                  }

                  var9 = bytes;
               }
            } catch (Throwable var13) {
               if (response != null) {
                  try {
                     response.close();
                  } catch (Throwable var10) {
                     var13.addSuppressed(var10);
                  }
               }

               throw var13;
            }

            if (response != null) {
               response.close();
            }

            return var9;
         } else {
            throw new IOException("Invalid photo metadata");
         }
      }
   }

   static boolean validPhoto(byte[] b) {
      return b.length >= 3 && (b[0] & 255) == 255 && (b[1] & 255) == 216 && (b[2] & 255) == 255
         || b.length >= 8 && b[0] == -119 && b[1] == 80 && b[2] == 78 && b[3] == 71 && b[4] == 13 && b[5] == 10 && b[6] == 26 && b[7] == 10;
   }

   public void send(long chatId, String message, String launcherUrl) throws IOException, InterruptedException {
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("chat_id", chatId);
      body.put("text", message);
      if (launcherUrl != null) {
         body.put("reply_markup", Map.of("inline_keyboard", List.of(List.of(Map.of("text", "Скачать launcher", "url", launcherUrl)))));
      }

      this.post("sendMessage", body);
   }

   public long sendPage(long chatId, BotPage page) throws IOException, InterruptedException {
      long id = this.post("sendMessage", this.pageBody(chatId, page)).path("message_id").asLong();
      if (id <= 0L) {
         throw new IOException("Invalid Telegram message response");
      } else {
         return id;
      }
   }

   public long sendPageWithKeyboard(long chatId, BotPage page, List<List<String>> labels) throws IOException, InterruptedException {
      Map<String, Object> body = this.pageBody(chatId, page);
      List<List<Map<String, String>>> rows = labels.stream().map(row -> row.stream().map(label -> Map.of("text", label)).toList()).toList();
      body.put(
         "reply_markup",
         Map.of("keyboard", rows, "resize_keyboard", true, "is_persistent", true, "one_time_keyboard", false, "input_field_placeholder", "Выберите действие")
      );
      long id = this.post("sendMessage", body).path("message_id").asLong();
      if (id <= 0L) {
         throw new IOException("Invalid Telegram message response");
      } else {
         return id;
      }
   }

   public long sendPost(long chatId, String text, String photoFileId) throws IOException, InterruptedException {
      if (photoFileId != null && photoFileId.startsWith("upload_")) {
         return this.uploadedPost(chatId, text, photoFileId);
      } else {
         Map<String, Object> body = new LinkedHashMap<>();
         body.put("chat_id", chatId);
         if (photoFileId == null) {
            body.put("text", text);
         } else {
            body.put("photo", photoFileId);
            body.put("caption", text);
         }

         long id = this.post(photoFileId == null ? "sendMessage" : "sendPhoto", body).path("message_id").asLong();
         if (id <= 0L) {
            throw new IOException("Invalid Telegram message response");
         } else {
            return id;
         }
      }
   }

   public long sendPostHtml(long chatId, String html, String photoFileId) throws IOException, InterruptedException {
      if (html == null || html.isBlank() || html.getBytes(StandardCharsets.UTF_8).length > 65536) {
         throw new IOException("Invalid formatted publication");
      } else if (photoFileId != null && photoFileId.startsWith("upload_")) {
         return this.uploadedPost(chatId, html, photoFileId, "HTML");
      } else {
         Map<String, Object> body = new LinkedHashMap<>();
         body.put("chat_id", chatId);
         body.put("parse_mode", "HTML");
         if (photoFileId == null) {
            body.put("text", html);
            body.put("link_preview_options", Map.of("is_disabled", true));
         } else {
            body.put("photo", photoFileId);
            body.put("caption", html);
         }

         long id = this.post(photoFileId == null ? "sendMessage" : "sendPhoto", body).path("message_id").asLong();
         if (id <= 0L) {
            throw new IOException("Invalid Telegram message response");
         } else {
            return id;
         }
      }
   }

   private long uploadedPost(long chatId, String text, String photoFileId) throws IOException {
      return this.uploadedPost(chatId, text, photoFileId, null);
   }

   private long uploadedPost(long chatId, String text, String photoFileId, String parseMode) throws IOException {
      try {
         UUID id = UUID.fromString(photoFileId.substring(7));
         String directory = this.mediaDirectory;
         if (directory == null) {
            throw new IOException();
         } else {
            Path file = Path.of(directory).toAbsolutePath().resolve(id + ".img");
            if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && Files.size(file) <= 8388608L) {
               byte[] bytes = Files.readAllBytes(file);
               if (!validPhoto(bytes)) {
                  throw new IOException();
               } else {
                  okhttp3.MultipartBody.Builder builder = new okhttp3.MultipartBody.Builder()
                     .setType(MultipartBody.FORM)
                     .addFormDataPart("chat_id", Long.toString(chatId))
                     .addFormDataPart("caption", text);
                  if (parseMode != null) {
                     builder.addFormDataPart("parse_mode", parseMode);
                  }

                  MultipartBody body = builder.addFormDataPart(
                        "photo", "publication.img", RequestBody.create(bytes, MediaType.get((bytes[0] & 255) == 137 ? "image/png" : "image/jpeg"))
                     )
                     .build();
                  Response response = this.http.newCall(new Builder().url(this.apiRoot.resolve("sendPhoto").toString()).post(body).build()).execute();

                  long var16;
                  try {
                     if (response.body() == null) {
                        throw new IOException();
                     }

                     JsonNode result = this.json.readTree(response.body().string());
                     if (response.code() != 200 || !result.path("ok").asBoolean()) {
                        throw new TelegramClient.Rejected(
                           response.code(), Math.min(86400, Math.max(1, result.path("parameters").path("retry_after").asInt(30)))
                        );
                     }

                     long messageId = result.path("result").path("message_id").asLong();
                     if (messageId <= 0L) {
                        throw new IOException();
                     }

                     var16 = messageId;
                  } catch (Throwable var19) {
                     if (response != null) {
                        try {
                           response.close();
                        } catch (Throwable var18) {
                           var19.addSuppressed(var18);
                        }
                     }

                     throw var19;
                  }

                  if (response != null) {
                     response.close();
                  }

                  return var16;
               }
            } else {
               throw new IOException();
            }
         }
      } catch (TelegramClient.Rejected var20) {
         throw var20;
      } catch (RuntimeException | IOException var21) {
         throw new IOException("Telegram photo delivery unavailable");
      }
   }

   public boolean editPage(long chatId, long messageId, BotPage page) throws IOException, InterruptedException {
      Map<String, Object> body = this.pageBody(chatId, page);
      body.put("message_id", messageId);

      try {
         this.post("editMessageText", body);
         return true;
      } catch (TelegramClient.EditRejected var8) {
         return var8.unchanged;
      }
   }

   public void clearKeyboard(long chatId, long messageId) throws IOException, InterruptedException {
      this.post(
         "editMessageReplyMarkup", Map.of("chat_id", chatId, "message_id", messageId, "reply_markup", Map.<String, List>of("inline_keyboard", List.of()))
      );
   }

   private Map<String, Object> pageBody(long chatId, BotPage page) {
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("chat_id", chatId);
      body.put("text", page.html());
      body.put("parse_mode", "HTML");
      body.put("reply_markup", Map.of("inline_keyboard", page.inlineKeyboard(chatId)));
      body.put("link_preview_options", Map.of("is_disabled", true));
      return body;
   }

   private JsonNode post(String method, Object body) throws IOException, InterruptedException {
      Request request = new Builder()
         .url(this.apiRoot.resolve(method).toString())
         .post(RequestBody.create(this.json.writeValueAsString(body), MediaType.get("application/json")))
         .build();

      try {
         Response response = this.http.newCall(request).execute();

         JsonNode var13;
         try {
            if (response.body() == null) {
               throw new IOException("Telegram request failed");
            }

            JsonNode result;
            try {
               result = this.json.readTree(response.body().string());
            } catch (RuntimeException var8) {
               throw new IOException("Invalid Telegram response");
            }

            if (response.code() == 400 && method.equals("editMessageText")) {
               String description = result.path("description").asText().toLowerCase(Locale.ROOT);
               if (description.contains("message is not modified")) {
                  throw new TelegramClient.EditRejected(true);
               }

               if (description.contains("message to edit not found") || description.contains("message can't be edited")) {
                  throw new TelegramClient.EditRejected(false);
               }
            }

            if (response.code() != 200 || !result.path("ok").asBoolean()) {
               throw new TelegramClient.Rejected(response.code(), Math.min(86400, Math.max(1, result.path("parameters").path("retry_after").asInt(30))));
            }

            var13 = result.path("result");
         } catch (Throwable var9) {
            if (response != null) {
               try {
                  response.close();
               } catch (Throwable var7) {
                  var9.addSuppressed(var7);
               }
            }

            throw var9;
         }

         if (response != null) {
            response.close();
         }

         return var13;
      } catch (TelegramClient.EditRejected var10) {
         throw var10;
      } catch (TelegramClient.Rejected var11) {
         throw var11;
      } catch (RuntimeException | IOException var12) {
         throw new IOException("Telegram communication failed");
      }
   }

   public void confirmation(long chatId, String username, String ticket) throws IOException, InterruptedException {
      this.post(
         "sendMessage",
         Map.of(
            "chat_id",
            chatId,
            "text",
            "Вы подтверждаете регистрацию RE:CREATED для аккаунта "
               + username
               + ". Подтверждайте только свой аккаунт. Если это не ваш запрос, не нажимайте кнопку.",
            "reply_markup",
            Map.<String, List<List<Map<String, String>>>>of(
               "inline_keyboard", List.of(List.of(Map.of("text", "Подтвердить регистрацию", "callback_data", "verify:" + ticket)))
            )
         )
      );
   }

   public void answer(String callbackId) throws IOException, InterruptedException {
      this.post("answerCallbackQuery", Map.of("callback_query_id", callbackId));
   }

   public void answer(String callbackId, String text) throws IOException, InterruptedException {
      this.post("answerCallbackQuery", Map.of("callback_query_id", callbackId, "text", text));
   }

   private static final class EditRejected extends IOException {
      private final boolean unchanged;

      EditRejected(boolean unchanged) {
         super("Telegram message edit unavailable");
         this.unchanged = unchanged;
      }
   }

   public static final class Rejected extends IOException {
      private final int status;
      private final int retryAfter;

      Rejected(int status, int retryAfter) {
         super("Telegram communication failed");
         this.status = status;
         this.retryAfter = retryAfter;
      }

      public int status() {
         return this.status;
      }

      public int retryAfter() {
         return this.retryAfter;
      }
   }
}

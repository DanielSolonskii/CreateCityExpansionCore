package dev.createserver.bot;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

public final class BroadcastPanel {
   private static final String API = "/api/internal/broadcasts";
   private final Set<Long> admins;
   private final BackendClient backend;
   private final TelegramClient telegram;
   private final Set<Long> composing = new HashSet<>();

   public BroadcastPanel(Set<Long> admins, BackendClient backend, TelegramClient telegram) {
      this.admins = Set.copyOf(admins);
      this.backend = backend;
      this.telegram = telegram;
   }

   public boolean admin(long id) {
      return this.admins.contains(id);
   }

   public void leave(long id) {
      this.composing.remove(id);
   }

   private static Map<String, String> button(String text, String action) {
      return Map.of("text", text, "callback_data", "broadcast:" + action);
   }

   private BotPage home(long user) throws IOException, InterruptedException {
      JsonNode rows = this.backend.deviceRequest("/api/internal/broadcasts?telegramUserId=" + user, null);
      if (rows.isArray() && rows.size() <= 10) {
         List<List<Map<String, String>>> keys = new ArrayList<>();
         keys.add(List.of(Map.of("text", "\ud83c\udf10 Открыть редактор новостей", "callback_data", "admin:newsroom")));

         for (JsonNode row : rows) {
            String id = UUID.fromString(row.path("id").asText()).toString();
            String title = row.path("text")
               .asText()
               .lines()
               .findFirst()
               .orElse("")
               .codePoints()
               .limit(32L)
               .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
               .toString();
            keys.add(List.of(button(label(row.path("status").asText()) + " · " + (title.isBlank() ? id.substring(0, 8) : title), "view:" + id)));
         }

         keys.add(List.of(Map.of("text", "← Администрирование", "callback_data", "admin:home")));
         return new BotPage(
            "\ud83d\udcf0 Публикации и доставка\n\nОбщая история новостей бота и лаунчера. Написание, выбор каналов и публикация — в браузерном редакторе.\n\nПоследние материалы:",
            keys
         );
      } else {
         throw new IOException("Invalid broadcast list");
      }
   }

   public BotPage page(long user, String data) throws IOException, InterruptedException {
      if (!this.admin(user)) {
         throw new IOException("Admin required");
      } else {
         this.composing.remove(user);
         if (data.equals("broadcast:new")) {
            this.composing.add(user);
            return new BotPage(
               "✏️ Новый пост\n\nОтправьте текст (до 4000 символов) или одну фотографию с подписью (до 1024).\n\nПосле подтверждения пост появится и в новостях Launcher. Для changelog первая строка: #update 1.0.18\nНиже — список изменений. Обычный пост без маркера останется новостью.\n\nСледующий шаг — предпросмотр, не рассылка. Для отмены: /start.",
               List.of(List.of(button("Отмена", "home")))
            );
         } else if (data.equals("broadcast:home")) {
            return this.home(user);
         } else {
            try {
               String[] parts = data.split(":", 3);
               if (parts.length == 3 && Set.of("view", "send", "cancel").contains(parts[1])) {
                  String id = UUID.fromString(parts[2]).toString();
                  JsonNode post = parts[1].equals("view")
                     ? this.backend.deviceRequest("/api/internal/broadcasts/" + id + "?telegramUserId=" + user, null)
                     : this.backend
                        .deviceRequest("/api/internal/broadcasts/" + id + (parts[1].equals("send") ? "/publish" : "/cancel"), Map.of("telegramUserId", user));
                  return this.detail(post);
               } else {
                  throw new IllegalArgumentException();
               }
            } catch (IllegalArgumentException var7) {
               return new BotPage("Эта кнопка устарела. Откройте список постов.", List.of(List.of(button("\ud83d\udce3 Рассылки", "home"))));
            }
         }
      }
   }

   public BotPage message(long user, long updateId, JsonNode message) throws IOException, InterruptedException {
      if (this.admin(user) && this.composing.contains(user)) {
         String text = message.path("text").asText();
         if (text.startsWith("/")) {
            this.leave(user);
            return null;
         } else {
            String photo = null;
            if (message.has("photo")) {
               JsonNode photos = message.path("photo");
               if (!photos.isArray() || photos.isEmpty()) {
                  return this.inputError();
               }

               photo = photos.get(photos.size() - 1).path("file_id").asText();
               text = message.path("caption").asText();
               if (!photo.matches("[A-Za-z0-9_-]{1,512}")) {
                  return this.inputError();
               }
            }

            if (message.has("media_group_id")) {
               return new BotPage("Пришлите одну фотографию, не альбом. Рассылка ещё не создана.", List.of(List.of(button("Отмена", "home"))));
            } else if (updateId > 0L
               && (photo != null || !text.isBlank())
               && text.length() <= (photo == null ? 4000 : 1024)
               && !text.codePoints().anyMatch(c -> Character.isISOControl(c) && c != 10 && c != 9)) {
               UUID id = UUID.nameUUIDFromBytes(("broadcast-draft-v1:" + user + ":" + updateId).getBytes(StandardCharsets.UTF_8));
               Map<String, Object> body = new LinkedHashMap<>();
               body.put("telegramUserId", user);
               body.put("commandId", id);
               body.put("text", text);
               body.put("photoFileId", photo);
               JsonNode post = this.backend.deviceRequest("/api/internal/broadcasts", body);
               this.leave(user);
               this.telegram.sendPost(user, text, photo);
               return this.detail(post);
            } else {
               return this.inputError();
            }
         }
      } else {
         return null;
      }
   }

   private BotPage inputError() {
      return new BotPage("Нужен текст до 4000 символов или одна фотография с подписью до 1024. Попробуйте ещё раз.", List.of(List.of(button("Отмена", "home"))));
   }

   private BotPage detail(JsonNode p) {
      String id = UUID.fromString(p.path("id").asText()).toString();
      String status = p.path("status").asText();
      List<List<Map<String, String>>> keys = new ArrayList<>();
      String content = "\ud83d\udce3 Пост · " + id.substring(0, 8) + "\n\n" + label(status);
      if (status.equals("DRAFT")) {
         String full = p.path("text").asText();
         String excerpt = full.codePoints().limit(500L).collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
         content = content
            + "\n"
            + (p.path("photoFileId").isTextual() ? "\ud83d\uddbc С изображением" : "Текстовый материал")
            + "\n\n"
            + excerpt
            + (excerpt.length() < full.length() ? "…" : "")
            + "\n\nИгроки ещё не видят этот материал. Проверьте полный текст, каналы и аудиторию в редакторе перед публикацией.";
         if (content.length() > 3800) {
            content = "\ud83d\udcf0 Черновик · " + id.substring(0, 8) + "\n\nОткройте редактор, чтобы проверить и опубликовать материал.";
         }
      } else {
         content = content
            + "\n\nВсего: "
            + p.path("total").asLong()
            + "\nДоставлено: "
            + p.path("sent").asLong()
            + "\nНе доставлено: "
            + p.path("failed").asLong()
            + "\nНеопределённый результат: "
            + p.path("uncertain").asLong()
            + "\nВ очереди: "
            + p.path("pending").asLong();
         if (p.path("uncertain").asLong() > 0L) {
            content = content + "\nНеопределённые отправки не повторяются автоматически, чтобы не создавать дубли.";
         }

         keys.add(List.of(button("↻ Обновить", "view:" + id)));
      }

      keys.add(List.of(Map.of("text", "\ud83c\udf10 Редактор новостей", "callback_data", "admin:newsroom")));
      keys.add(List.of(button("← Публикации", "home")));
      return new BotPage(content, keys);
   }

   private static String label(String status) {
      return switch (status) {
         case "DRAFT" -> "Черновик";
         case "QUEUED" -> "Отправляется";
         case "COMPLETED" -> "Рассылка завершена";
         case "CANCELLED" -> "Отменено";
         default -> "Недоступно";
      };
   }

   public void deliver() throws InterruptedException {
      if (!this.admins.isEmpty()) {
         long admin = Collections.min(this.admins);
         JsonNode rows;
         try {
            rows = this.backend.deviceRequest("/api/internal/broadcasts/claim", Map.of("telegramUserId", admin));
            if (!rows.isArray() || rows.size() > 3) {
               throw new IOException("Invalid delivery batch");
            }
         } catch (IOException unavailable) {
            System.err.println("Broadcast delivery deferred; check admin delivery report.");
            return;
         }

         for (JsonNode d : rows) {
            try {
               UUID post = UUID.fromString(d.path("postId").asText());
               UUID token = UUID.fromString(d.path("attemptToken").asText());
               long recipient = d.path("telegramUserId").asLong();
               if (recipient <= 0L) {
                  throw new IOException("Invalid recipient");
               }

               String photo = d.path("photoFileId").isTextual() ? d.path("photoFileId").asText() : null;
               String outcome = "UNCERTAIN";
               long messageId = 0L;
               int retry = 0;

               try {
                  JsonNode html = d.path("telegramHtml");
                  messageId = html.isTextual() && !html.asText().isBlank()
                     ? this.telegram.sendPostHtml(recipient, html.asText(), photo)
                     : this.telegram.sendPost(recipient, d.path("text").asText(), photo);
                  outcome = "SENT";
               } catch (TelegramClient.Rejected var16) {
                  if (var16.status() == 429) {
                     outcome = "RETRY";
                     retry = var16.retryAfter();
                  } else if (var16.status() >= 400 && var16.status() < 500) {
                     outcome = "FAILED";
                  }
               } catch (IOException var17) {
               }

               this.backend
                  .deviceRequest(
                     "/api/internal/broadcasts/" + post + "/ack",
                     Map.of(
                        "telegramUserId",
                        admin,
                        "recipientId",
                        recipient,
                        "attemptToken",
                        token,
                        "outcome",
                        outcome,
                        "messageId",
                        messageId,
                        "retryAfter",
                        retry
                     )
                  );
            } catch (IllegalArgumentException | IOException unavailable) {
               // Every row is already claimed. Leave this attempt for reconciliation and finish the batch.
               System.err.println("Broadcast delivery could not be acknowledged.");
            }
            Thread.sleep(500L);
         }
      }
   }
}

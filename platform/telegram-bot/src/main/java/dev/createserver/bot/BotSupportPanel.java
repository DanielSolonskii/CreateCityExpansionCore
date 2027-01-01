package dev.createserver.bot;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import tools.jackson.databind.JsonNode;

final class BotSupportPanel {
   private static final int THREAD_LIMIT = 30;
   private final Map<Long, BotSupportPanel.Pending> pending = new LinkedHashMap<Long, BotSupportPanel.Pending>() {
      @Override
      protected boolean removeEldestEntry(Entry<Long, BotSupportPanel.Pending> entry) {
         return this.size() > 1000;
      }
   };
   private final Set<Long> admins;
   private final BackendClient backend;
   private final TelegramClient telegram;
   private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM HH:mm 'МСК'").withZone(ZoneOffset.ofHours(3));

   BotSupportPanel(Set<Long> admins, BackendClient backend, TelegramClient telegram) {
      this.admins = Set.copyOf(admins);
      this.backend = backend;
      this.telegram = telegram;
   }

   static boolean handles(String data) {
      return data.startsWith("support:");
   }

   void leave(long actor) {
      this.pending.remove(actor);
   }

   private static Map<String, String> button(String text, String action) {
      return Map.of("text", text, "callback_data", "support:" + action);
   }

   private static boolean canReply(JsonNode detail) {
      String status = detail.path("ticket").path("status").asText();
      JsonNode messages = detail.path("messages");
      return (status.equals("OPEN") || status.equals("IN_PROGRESS"))
         && messages.isArray() && !messages.isEmpty() && messages.size() < THREAD_LIMIT;
   }

   private static String categoryLabel(String key) {
      return switch(key) {
         case "login" -> "Вход"; case "code" -> "Код или QR"; case "start" -> "Первый вход";
         case "game" -> "Запуск игры"; case "access" -> "Доступ"; case "install" -> "Установка"; default -> "Общий вопрос";
      };
   }

   private static String state(String value) {
      return switch (value) {
         case "OPEN" -> "Получено";
         case "IN_PROGRESS" -> "В работе";
         case "CLOSED" -> "Закрыто";
         default -> "Статус недоступен";
      };
   }

   private void active(long actor) throws IOException, InterruptedException {
      BackendClient.Account account = this.backend.account(actor);
      if (account == null || !account.active()) {
         throw new IOException("Account unavailable");
      }
   }

   BotPage page(long actor, String data) throws IOException, InterruptedException {
      this.leave(actor);
      String action = data.startsWith("support:") ? data.substring(8) : "home";
      if (action.startsWith("photo:") || action.startsWith("adminphoto:")) {
         boolean admin = action.startsWith("adminphoto:");
         if (admin && !admins.contains(actor)) throw new IOException("Access denied");
         String[] parts = action.split(":");
         if(parts.length!=3) throw new IOException("Invalid attachment");
         UUID id=uuid(parts[1]);
         JsonNode detail=backend.deviceRequest(admin ? "/api/internal/support/admin/"+id+"?telegramUserId="+actor : "/api/internal/support/"+actor+"/tickets/"+id,null);
         int index=pageIndex(parts[2]);
         JsonNode row=detail.path("messages").path(index);
         String file=row.path("photoId").asText("");
         if(!file.matches("[A-Za-z0-9_-]{1,512}") || file.startsWith("upload_")) throw new IOException("Invalid attachment");
         telegram.sendPost(actor,"Скриншот к обращению #"+id.toString().substring(0,8),file);
         return this.detail(detail,admin,index);
      }
      if (action.startsWith("admin")) {
         if (!this.admins.contains(actor)) {
            throw new IOException("Admin unavailable");
         } else if (action.equals("admin")) {
            return this.inbox(this.backend.deviceRequest("/api/internal/support/admin?telegramUserId=" + actor, null), true);
         } else {
            String[] parts = action.split(":");
            if (parts.length < 2) {
               throw new IOException("Invalid support action");
            } else {
               UUID id = uuid(parts[1]);
               JsonNode detail = this.backend.deviceRequest("/api/internal/support/admin/" + id + "?telegramUserId=" + actor, null);
               if (!canReply(detail) || (!action.startsWith("admin_reply:") && !action.startsWith("admin_close:"))) {
                  return this.detail(detail, true, parts.length > 2 ? pageIndex(parts[2]) : -1);
               } else {
                  this.pending
                     .put(
                        actor,
                        new BotSupportPanel.Pending(action.startsWith("admin_close:") ? "ADMIN_CLOSE" : "ADMIN_REPLY", id, System.currentTimeMillis() + 300000L)
                     );
                  return new BotPage(
                     "✍️ Ответ поддержки\n\nНапишите ответ одним сообщением, до 2000 символов."
                        + (action.startsWith("admin_close:") ? " После отправки обращение будет закрыто." : " Обращение останется открытым.")
                        + "\n\n/cancel — отмена. Переход в другой раздел также отменит ввод.",
                     List.of(List.of(button("← К обращению", "admin_ticket:" + id)))
                  );
               }
            }
         }
      } else {
         if (action.startsWith("availability")) {
            String path = "/api/internal/support/" + actor + "/availability";
            JsonNode value = action.equals("availability:on")
               ? this.backend.deviceRequest(path, Map.of("enabled", true))
               : (action.equals("availability:off") ? this.backend.deviceRequest(path, Map.of("enabled", false)) : this.backend.deviceRequest(path, null));
            if (value.path("enabled").isBoolean() && value.path("queued").isBoolean()) {
               boolean enabled = value.path("enabled").asBoolean();
               boolean queued = value.path("queued").asBoolean();
               String var10 = value.path("serverState").asText();

               String server = switch (var10) {
                  case "ONLINE" -> "\ud83d\udfe2 Сервер сейчас в сети.";
                  case "OFFLINE" -> "⚫ Сервер сейчас остановлен.";
                  default -> "⚪ Сейчас нет свежих данных о сервере.";
               };
               var keys = new ArrayList<List<Map<String,String>>>();
               String result;
               if (enabled || queued) {
                  result = queued ? "Уведомление о запуске в очереди." : "Подписка сохранена. Напишем один раз, когда сервер заработает.";
                  keys.add(List.of(button("🔕 Отменить подписку","availability:off")));
               } else {
                  result = action.equals("availability:off") ? "Подписка отменена. Уже отправленное уведомление может прийти." : "Подписка выключена.";
                  if (var10.equals("OFFLINE")) keys.add(List.of(button("🔔 Сообщить, когда сервер заработает","availability:on")));
               }
               keys.add(List.of(BotPage.button("← Сервер", "server"), BotPage.button("Уведомления", "preferences")));
               return new BotPage("🔔 Уведомление о запуске\n\n"+server+"\n\n"+result,keys);
            } else {
               throw new IOException("Invalid subscription");
            }
         } else if ((action.equals("new") || action.matches("new:(general|login|code|game|access|install|start)"))) {
            this.pending.put(actor, new BotSupportPanel.Pending(action.contains(":") ? "NEW:"+action.substring(4) : "NEW:general", null, System.currentTimeMillis() + 300000L));
            return new BotPage(
               "✍️ Новое обращение\n\nОпишите проблему одним сообщением от 5 до 1000 символов. Можно прикрепить скриншот с описанием."
                  + "\n\nСообщение сразу получит поддержка. Скройте пароли и коды."
                  + "\n\nНа отправку есть 5 минут. Для отмены нажмите /cancel.",
               List.of(List.of(button("← Поддержка", "home")))
            );
         } else if (!action.startsWith("ticket:") && !action.startsWith("reply:")) {
            return this.inbox(this.backend.deviceRequest("/api/internal/support/" + actor + "/tickets", null), false);
         } else {
            String[] parts = action.split(":");
            if (parts.length < 2) {
               throw new IOException("Invalid support action");
            } else {
               UUID id = uuid(parts[1]);
               JsonNode detail = this.backend.deviceRequest("/api/internal/support/" + actor + "/tickets/" + id, null);
               if (action.startsWith("reply:")) {
                  if (!canReply(detail)) {
                     return this.detail(detail, false, -1);
                  } else {
                     this.pending.put(actor, new BotSupportPanel.Pending("PLAYER_REPLY", id, System.currentTimeMillis() + 300000L));
                     return new BotPage(
                        "✍️ Дополнить обращение\n\nНапишите сообщение до 1000 символов. Можно приложить скриншот. Оно сразу появится в переписке с поддержкой.\n\n/cancel — отмена. Пароли и коды входа отправлять не нужно.",
                        List.of(List.of(button("← К обращению", "ticket:" + id)))
                     );
                  }
               } else {
                  return this.detail(detail, false, parts.length > 2 ? pageIndex(parts[2]) : -1);
               }
            }
         }
      }
   }

   private static UUID uuid(String value) throws IOException {
      try {
         return UUID.fromString(value);
      } catch (IllegalArgumentException var2) {
         throw new IOException("Invalid support id");
      }
   }

   private static int pageIndex(String value) throws IOException {
      try {
         int page = Integer.parseInt(value);
         if (page >= 0 && page < THREAD_LIMIT) {
            return page;
         } else {
            throw new IllegalArgumentException();
         }
      } catch (IllegalArgumentException var2) {
         throw new IOException("Invalid support page");
      }
   }

   private BotPage inbox(JsonNode rows, boolean admin) throws IOException {
      if (rows.isArray() && rows.size() <= (admin ? 20 : 10)) {
         StringBuilder text = new StringBuilder(
            admin
               ? "\ud83d\udcec Поддержка · Входящие\n\nОткрытые обращения игроков из Telegram."
               : "💬 Поддержка RE:CREATED\n\nЗдесь хранятся вопросы из этого чата. Репорты из игры ищите в «Мой профиль → Игровые репорты»."
         );
         ArrayList<List<Map<String, String>>> keys = new ArrayList<>();
         if (!admin) {
            keys.add(List.of(button("✍️ Написать в поддержку", "new")));
         }

         if (rows.isEmpty()) {
            text.append(admin ? "\n\nОткрытых обращений нет." : "\n\nВаших обращений пока нет.");
         } else {
            text.append(admin ? "\n\nОткрытые обращения, до 20 последних" : "\n\nВаши обращения, до 10 последних");
         }

         for (JsonNode row : rows) {
            UUID id = uuid(row.path("id").asText());
            String preview = row.path("preview").asText();
            String username = row.path("username").asText();
            if (preview.length() > 101 || username.length() > 100) {
               throw new IOException("Invalid support row");
            }

            text.append("\n• ").append(id.toString(), 0, 8).append(" · ").append(state(row.path("status").asText()));
            if (admin) {
               text.append(" · ").append(username);
            }

            text.append("\n").append(preview.length() > 70 ? preview.substring(0, 70) + "…" : preview).append("\n");
            keys.add(
               List.of(
                  button(
                     id.toString().substring(0, 8) + " · " + (admin ? username : state(row.path("status").asText())),
                     (admin ? "admin_ticket:" : "ticket:") + id
                  )
               )
            );
         }

         keys.add(List.of(button("↻ Обновить", admin ? "admin" : "home"), BotPage.button("Главное меню", "home")));
         return new BotPage(text.toString(), keys);
      } else {
         throw new IOException("Invalid support inbox");
      }
   }

   private BotPage detail(JsonNode value, boolean admin, int requested) throws IOException {
      JsonNode ticket = value.path("ticket");
      JsonNode rows = value.path("messages");
      UUID id = uuid(ticket.path("id").asText());
      String username = ticket.path("username").asText();
      if (rows.isArray() && !rows.isEmpty() && rows.size() <= THREAD_LIMIT && username.length() <= 100) {
         int index = requested < 0 ? rows.size() - 1 : Math.min(requested, rows.size() - 1);
         JsonNode row = rows.get(index);
         String body = row.path("text").asText();
         if (body.length() > 2000) {
            throw new IOException("Invalid support message");
         } else {
            String time;
            try {
               time = TIME.format(Instant.parse(row.path("createdAt").asText()));
            } catch (DateTimeException var16) {
               throw new IOException("Invalid support time");
            }

            String text = "\ud83d\udcec Обращение · "
               + id.toString().substring(0, 8)
               + "\n\n"
               + state(ticket.path("status").asText())
               + (admin ? " · " + username + " · " + categoryLabel(ticket.path("category").asText()) : "")
               + "\n\n"
               + (row.path("authorRole").asText().equals("ADMIN") ? "Поддержка" : "Игрок")
               + " · "
               + time
               + "\n"
               + body
               + "\n\nСообщение "
               + (index + 1)
               + " из "
               + rows.size();
            ArrayList<List<Map<String, String>>> keys = new ArrayList<>();
            ArrayList<Map<String, String>> pages = new ArrayList<>();
            if(row.path("photoId").isString()) keys.add(List.of(button("📎 Открыть скриншот",(admin?"adminphoto:":"photo:")+id+":"+index)));
            String prefix = (admin ? "admin_ticket:" : "ticket:") + id + ":";
            if (index > 0) {
               pages.add(button("← Раньше", prefix + (index - 1)));
            }

            if (index + 1 < rows.size()) {
               pages.add(button("Позже →", prefix + (index + 1)));
            }

            if (!pages.isEmpty()) {
               keys.add(pages);
            }

            if (canReply(value)) {
               if (admin) {
                  keys.add(List.of(button("✍️ Ответить", "admin_reply:" + id), button("Ответить и закрыть", "admin_close:" + id)));
               } else {
                  keys.add(List.of(button("✍️ Дополнить обращение", "reply:" + id)));
               }
            } else if (rows.size() == THREAD_LIMIT && !ticket.path("status").asText().equals("CLOSED")) {
               text += "\n\nВ переписке уже " + THREAD_LIMIT + " сообщений. "
                  + (admin ? "Ответить или закрыть её через бота больше нельзя."
                           : "Чтобы продолжить, создайте новое обращение и укажите номер этого.");
               if (!admin) keys.add(List.of(button("✍️ Новое обращение", "new")));
            }

            keys.add(List.of(button("↻ Обновить", (admin ? "admin_ticket:" : "ticket:") + id), button("← Поддержка", admin ? "admin" : "home")));
            return new BotPage(text, keys);
         }
      } else {
         throw new IOException("Invalid support thread");
      }
   }

   BotPage message(long actor, long updateId, JsonNode incoming) throws IOException, InterruptedException {
      BotSupportPanel.Pending value = this.pending.get(actor);
      if (value == null) {
         return null;
      } else {
         JsonNode photos = incoming.path("photo");
         String photo = !value.mode().startsWith("ADMIN") && photos.isArray() && photos.size()>0 ? photos.get(photos.size()-1).path("file_id").asText() : null;
         String text = incoming.path(photo == null ? "text" : "caption").asText("").strip();
         if (photo != null && text.isEmpty() && value.mode().equals("PLAYER_REPLY")) text="Скриншот";
         if (text.startsWith("/")) {
            this.leave(actor);
            return null;
         } else if (value.expires() < System.currentTimeMillis()) {
            this.leave(actor);
            return new BotPage("Время ввода истекло\n\nОткройте обращение и начните ввод ещё раз.", List.of(List.of(button("Поддержка", "home"))));
         } else {
            int limit = value.mode().startsWith("ADMIN") ? 2000 : 1000;
            if (text.codePointCount(0, text.length()) >= (value.mode().startsWith("NEW:") ? 5 : 1)
               && text.length() <= limit
               && !text.codePoints().anyMatch(c -> Character.isISOControl(c) && c != 10 && c != 9)) {
               UUID command = UUID.nameUUIDFromBytes(
                  ("support:" + actor + ":" + updateId + ":" + value.mode() + ":" + value.ticket()).getBytes(StandardCharsets.UTF_8)
               );
               this.leave(actor);

               try {
                  JsonNode detail;
                  Map<String,Object> submission = new java.util.HashMap<>();
                  submission.put("commandId",command);
                  submission.put("text",text);
                  if (photo != null) submission.put("photoId",photo);
                  if (value.mode().startsWith("NEW:")) {
                     JsonNode sender = incoming.path("from");
                     String name = sender.path("username").asText("");
                     submission.put("display",name.isBlank() ? sender.path("first_name").asText("Игрок Telegram") : "@"+name);
                     submission.put("category",value.mode().substring(4));
                     detail = this.backend.deviceRequest("/api/internal/support/" + actor + "/tickets", submission);
                  } else if (value.mode().equals("PLAYER_REPLY")) {
                     detail = this.backend
                        .deviceRequest(
                           "/api/internal/support/" + actor + "/tickets/" + value.ticket() + "/messages", submission
                        );
                  } else {
                     detail = this.backend
                        .deviceRequest(
                           "/api/internal/support/admin/" + value.ticket() + "/reply",
                           Map.of("telegramUserId", actor, "commandId", command, "text", text, "close", value.mode().equals("ADMIN_CLOSE"))
                        );
                  }

                  return this.detail(detail, value.mode().startsWith("ADMIN"), -1);
               } catch (IOException var11) {
                  return new BotPage(
                     "Не удалось подтвердить отправку\n\nСообщение могло сохраниться, либо действует ограничение частоты. Сначала обновите список обращений и проверьте переписку перед повторной отправкой.",
                     List.of(List.of(button("Проверить обращения", value.mode().startsWith("ADMIN") ? "admin" : "home")))
                  );
               }
            } else {
               return new BotPage(
                  "Нужно текстовое сообщение\n\n" + (value.mode().startsWith("NEW:") ? "От 5 до " : "До ") + limit + " символов. /cancel — отмена.",
                  List.of(List.of(button("Отмена", value.mode().startsWith("ADMIN") ? "admin" : "home")))
               );
            }
         }
      }
   }

   void deliver() throws InterruptedException {
      if (!this.admins.isEmpty()) {
         long admin = this.admins.stream().sorted().findFirst().orElseThrow();
         JsonNode notices;
         try {
            notices = this.backend.deviceRequest("/api/internal/support/notices/claim", Map.of("telegramUserId", admin));
            if (!notices.isArray() || notices.size() > 3) {
               throw new IOException("Invalid support notices");
            }
         } catch (IOException unavailable) {
            System.err.println("Support notifications deferred.");
            return;
         }

         for (JsonNode row : notices) {
            try {
               UUID id = uuid(row.path("id").asText());
               UUID token = uuid(row.path("attemptToken").asText());
               long recipient = row.path("telegramUserId").asLong();
               String body = row.path("text").asText();
               String kind = row.path("kind").asText();
               if (recipient <= 0L || body.length() > 3000) {
                  throw new IOException("Invalid support notice");
               }

               List<List<Map<String, String>>> keys = kind.equals("AVAILABILITY")
                  ? List.of(List.of(BotPage.button("\ud83c\udf0d Сервер", "server")))
                  : List.of(
                     List.of(button("Открыть обращение", (kind.equals("SUPPORT_ADMIN") ? "admin_ticket:" : "ticket:") + uuid(row.path("ticketId").asText())))
                  );
               String outcome = "UNCERTAIN";
               int retry = 30;

               try {
                  this.telegram.sendPage(recipient, new BotPage(body, keys));
                  outcome = "SENT";
               } catch (TelegramClient.Rejected var16) {
                  outcome = var16.status() == 429 ? "RETRY" : (var16.status() >= 500 ? "UNCERTAIN" : "FAILED");
                  retry = var16.retryAfter();
               } catch (IOException var17) {
               }

               this.backend
                  .deviceRequest(
                     "/api/internal/support/notices/" + id + "/ack",
                     Map.of("telegramUserId", admin, "attemptToken", token, "outcome", outcome, "retryAfter", retry)
                  );
            } catch (IllegalArgumentException | IOException unavailable) {
               System.err.println("Support notification could not be acknowledged.");
            }
         }
      }
   }

   private record Pending(String mode, UUID ticket, long expires) {
   }
}

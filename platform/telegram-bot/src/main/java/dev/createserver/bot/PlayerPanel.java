package dev.createserver.bot;

import java.io.IOException;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import tools.jackson.databind.JsonNode;

final class PlayerPanel {
   private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm 'UTC+3'").withZone(ZoneOffset.ofHours(3));

   private PlayerPanel() {
   }

   static boolean handles(String action) {
      return Set.of("account", "cities", "preferences", "notifications", "reports").contains(action)
         || action.matches("(?:cities|reports):[0-9]{1,3}")
         || action.matches("pref:(?:news|maintenance|reports):(?:on|off)");
   }

   static BotPage page(BackendClient backend, long actor, String action) throws IOException, InterruptedException {
      return page(backend, actor, action, null);
   }

   static BotPage page(BackendClient backend, long actor, String action, String appUrl) throws IOException, InterruptedException {
      String api = "/api/internal/telegram/companion/" + actor;
      if (!action.equals("preferences") && !action.equals("notifications") && !action.startsWith("pref:")) {
         JsonNode profile = backend.deviceRequest(api, null);
         JsonNode account = profile.path("account");
         if (!account.isObject()) {
            throw invalid();
         } else if (action.startsWith("cities")) {
            BotPage page = cities(profile, account, offset(action));
            if (appUrl != null && bool(profile, "minecraftLinked") && account.path("cityState").asText().equals("CURRENT")) {
               for (var city : account.path("cities")) {
                  if (city.path("role").asText().equals("OWNER")) {
                     return page.withApp("🏛 Дела моего города", appUrl + "?mayor=mine");
                  }
               }
            }
            return page;
         } else {
            if (action.startsWith("reports")) return reports(account, offset(action));
            BotPage page = profile(profile, account);
            return appUrl == null ? page : page.withApp("Открыть приложение", appUrl);
         }
      } else {
         JsonNode value;
         if (action.startsWith("pref:")) {
            String[] parts = action.split(":");
            value = backend.deviceRequest(api + "/preferences", Map.of("field", parts[1], "enabled", parts[2].equals("on")));
         } else {
            value = backend.deviceRequest(api + "/preferences", null);
         }

         return preferences(value);
      }
   }

   private static BotPage profile(JsonNode data, JsonNode account) throws IOException {
      String name = text(account, "username", 32);
      String about = text(account, "about", 180);
      String state = text(data, "onlineState", 10);
      String status = switch (state) {
         case "ONLINE" -> "🟢 В игре";
         case "OFFLINE" -> "⚪ Не в игре";
         case "UNKNOWN" -> "Нет свежих данных";
         default -> throw invalid();
      };
      if (!bool(data,"minecraftLinked")) status = "Ещё нет игрового профиля";
      StringBuilder body = new StringBuilder("👤 ").append(name).append("\n\n").append(status);
      var zone = ZoneOffset.ofHours(3);
      var today = java.time.LocalDate.now(zone);
      JsonNode play = data.path("playtimeSeconds");
      if (play.isIntegralNumber() && play.canConvertToLong() && play.asLong() >= 0) {
         long minutes = play.asLong()/60;
         body.append("\nВремя в игре: ").append(minutes/60).append(" ч ").append(minutes%60).append(" мин");
         if (data.path("statsObservedAt").isString()) {
            var date = Instant.parse(data.path("statsObservedAt").asText()).atOffset(zone).toLocalDate();
            if (!date.equals(today)) body.append(" (на ").append(date.format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))).append(")");
         }
      } else {
         body.append("\nИгровая статистика ещё не получена");
      }
      if (account.path("lastSeen").isString()) {
         var session = Instant.parse(account.path("lastSeen").asText()).atOffset(zone);
         body.append("\nПоследняя сессия: ").append(session.toLocalDate().equals(today)
            ? "сегодня в "+session.format(DateTimeFormatter.ofPattern("HH:mm"))
            : session.format(DateTimeFormatter.ofPattern("dd.MM.yyyy в HH:mm")));
      }
      if (!about.isBlank()) body.append("\n\nО себе\n").append(about);
      return new BotPage(body.toString(),List.of(
         List.of(BotPage.button("🏙 Мои города","cities"),BotPage.button("💻 Устройства","devices")),
         List.of(BotPage.button("📋 Игровые репорты","reports"),Map.of("text","💬 Поддержка","callback_data","support:home")),
         List.of(BotPage.button("🔔 Уведомления","preferences"),BotPage.button("← Назад","home"))
      ));
   }

   private static BotPage cities(JsonNode profile, JsonNode account, int requested) throws IOException {
      JsonNode rows = array(account, "cities", 1000);
      String state = text(account, "cityState", 10);
      if (!Set.of("CURRENT", "STALE", "UNKNOWN").contains(state)) {
         throw invalid();
      } else {
         StringBuilder content = new StringBuilder("\ud83c\udfd9 Мои города\n\n");
         boolean linked = bool(profile, "minecraftLinked");
         if (!linked) {
            content.append("Игровой профиль ещё не связан. Войдите на сервер через лаунчер.");
         } else if (state.equals("UNKNOWN")) {
            content.append("Данные о городах ещё не получены. Зайдите в игру и обновите страницу позже.");
         } else {
            if (!state.equals("CURRENT")) {
               content.append("\ud83d\udfe1 Снимок устарел. Состав и роли могли измениться.\n");
            }

            content.append("Обновлено: ").append(time(account, "cityObservedAt")).append("\n");
            if (rows.isEmpty()) {
               content.append(
                  state.equals("CURRENT")
                     ? "\nВы пока не состоите в городе. Создать город или вступить в него можно в игре."
                     : "\nВ последнем снимке городов нет. Обновите данные после входа на сервер."
               );
            }
         }

         int start = pageStart(requested, rows.size());
         if (linked && !state.equals("UNKNOWN")) {
            for (int i = start; i < Math.min(start + 5, rows.size()); i++) {
               JsonNode city = rows.get(i);
               String name = text(city, "name", 128);
               String role = text(city, "role", 32);
               JsonNode members = array(city, "members", 1000);
               content.append("\n\n")
                  .append(i + 1)
                  .append(". ")
                  .append(name)
                  .append("\nВаша роль: ")
                  .append(role(role))
                  .append("\nУровень: ")
                  .append(number(city, "level"))
                  .append(" · Участков: ")
                  .append(number(city, "plots"))
                  .append("\nБлоков территории: ")
                  .append(number(city, "blocks"))
                  .append("\nЖителей: ")
                  .append(members.size());

               for (int j = 0; j < Math.min(5, members.size()); j++) {
                  if (!members.get(j).isTextual() || members.get(j).asText().length() > 32) {
                     throw invalid();
                  }

                  content.append(j == 0 ? "\n" : " · ").append(members.get(j).asText());
               }

               if (members.size() > 5) {
                  content.append(" · ещё ").append(members.size() - 5);
               }
            }
         }

         return paged(content.toString(), "cities", start, linked && !state.equals("UNKNOWN") ? rows.size() : 0);
      }
   }

   private static BotPage reports(JsonNode account, int requested) throws IOException {
      JsonNode rows = array(account, "reports", 30);
      int start = pageStart(requested, rows.size());
      StringBuilder text = new StringBuilder("\ud83d\udcec Мои обращения\n\nПоследние обращения, отправленные из игры.");
      if (rows.isEmpty()) {
         text.append("\n\nОбращений пока нет.");
      }

      for (int i = start; i < Math.min(start + 5, rows.size()); i++) {
         JsonNode row = rows.get(i);
         String body = text(row, "text", 1000);
         text.append("\n\n")
            .append(i + 1)
            .append(". ")
            .append(reportState(text(row, "status", 20)))
            .append(" · ")
            .append(time(row, "createdAt"))
            .append("\n")
            .append(body.length() > 180 ? body.substring(0, 180) + "…" : body);
      }

      return paged(text.toString(), "reports", start, rows.size());
   }

   private static BotPage preferences(JsonNode data) throws IOException {
      boolean news = bool(data, "news");
      boolean maintenance = bool(data, "maintenance");
      boolean reports = bool(data, "reports");
      return new BotPage(
         "\ud83d\udd14 Уведомления\n\nВыберите, что получать в этом чате. Настройки общие с Mini App.\n\n"
            + flag(news)
            + " Новости и обновления\n"
            + flag(maintenance)
            + " Технические работы\n"
            + flag(reports)
            + " Ответы по обращениям\n\nНажмите на категорию, чтобы изменить её. Изменения действуют для новых уведомлений; сообщения из очереди могут ещё прийти.\n\nЭти настройки не влияют на подтверждения входа и сообщения сообщества.",
         List.of(
            List.of(preference("Новости", "news", news)),
            List.of(preference("Технические работы", "maintenance", maintenance)),
            List.of(preference("Ответы по обращениям", "reports", reports)),
            List.of(BotPage.button("↻ Обновить", "preferences"), BotPage.button("← Главное меню", "home"))
         )
      );
   }

   private static Map<String, String> preference(String label, String field, boolean enabled) {
      return BotPage.button(
         (enabled ? "\ud83d\udd14 " : "\ud83d\udd15 ") + label + (enabled ? " · вкл." : " · выкл."), "pref:" + field + ":" + (enabled ? "off" : "on")
      );
   }

   private static String flag(boolean enabled) {
      return enabled ? "✅" : "➖";
   }

   private static BotPage paged(String text, String action, int start, int total) {
      ArrayList<List<Map<String, String>>> keyboard = new ArrayList<>();
      ArrayList<Map<String, String>> pages = new ArrayList<>();
      if (start > 0) {
         pages.add(BotPage.button("← Назад", action + ":" + (start - 5)));
      }

      if (start + 5 < total) {
         pages.add(BotPage.button("Далее →", action + ":" + (start + 5)));
      }

      if (!pages.isEmpty()) {
         keyboard.add(pages);
      }

      keyboard.add(List.of(BotPage.button("↻ Обновить", action + ":" + start), BotPage.button("← Профиль", "account")));
      keyboard.add(List.of(BotPage.button("Главное меню", "home")));
      return new BotPage(text, keyboard);
   }

   private static int offset(String action) {
      return action.contains(":") ? Integer.parseInt(action.split(":")[1]) : 0;
   }

   private static int pageStart(int offset, int size) {
      return size == 0 ? 0 : Math.min(offset / 5 * 5, (size - 1) / 5 * 5);
   }

   private static String role(String value) {
      return switch (value) {
         case "OWNER" -> "Глава города";
         case "ADMIN" -> "Администратор";
         case "BUILDER" -> "Строитель";
         case "RESIDENT" -> "Житель";
         case "ENGINEER" -> "Инженер";
         case "OPERATOR_MANAGER" -> "Управляющий операторами";
         case "TREASURER" -> "Казначей";
         default -> "Неизвестная роль";
      };
   }

   private static String reportState(String value) {
      return switch (value) {
         case "OPEN" -> "Получено";
         case "IN_PROGRESS" -> "В работе";
         case "CLOSED" -> "Закрыто";
         case "REJECTED" -> "Отклонено";
         default -> "Статус недоступен";
      };
   }

   private static String time(JsonNode object, String field) throws IOException {
      JsonNode value = object.path(field);
      if (!value.isNull() && !value.isMissingNode()) {
         try {
            return TIME.format(Instant.parse(value.asText()));
         } catch (DateTimeException var4) {
            throw invalid();
         }
      } else {
         return "нет данных";
      }
   }

   private static String text(JsonNode object, String field, int max) throws IOException {
      JsonNode value = object.path(field);
      if (value.isTextual() && value.asText().length() <= max) {
         return value.asText();
      } else {
         throw invalid();
      }
   }

   private static long number(JsonNode object, String field) throws IOException {
      JsonNode value = object.path(field);
      if (value.isIntegralNumber() && value.asLong() >= 0L) {
         return value.asLong();
      } else {
         throw invalid();
      }
   }

   private static boolean bool(JsonNode object, String field) throws IOException {
      if (!object.path(field).isBoolean()) {
         throw invalid();
      } else {
         return object.path(field).asBoolean();
      }
   }

   private static JsonNode array(JsonNode object, String field, int max) throws IOException {
      JsonNode value = object.path(field);
      if (value.isArray() && value.size() <= max) {
         return value;
      } else {
         throw invalid();
      }
   }

   private static IOException invalid() {
      return new IOException("Player data unavailable");
   }
}

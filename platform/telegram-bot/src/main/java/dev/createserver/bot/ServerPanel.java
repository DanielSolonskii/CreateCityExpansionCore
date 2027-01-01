package dev.createserver.bot;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;

public final class ServerPanel {
   private ServerPanel() {
   }

   public static String summary(BackendClient backend) throws IOException, InterruptedException {
      JsonNode status = backend.deviceRequest("/api/internal/bridge/status", null);
      String var2 = status.path("state").asText();

      return switch (var2) {
         case "ONLINE" -> {
            ServerPanel.Capacity capacity = capacity(status);
            yield capacity == null
               ? "\ud83d\udfe2 Сервер онлайн · число игроков недоступно"
               : "\ud83d\udfe2 Сервер онлайн · " + capacity.players() + " / " + capacity.maximum() + " игроков";
         }
         case "OFFLINE" -> "⚫ Сервер остановлен";
         default -> "⚪ Нет свежих данных о сервере";
      };
   }

   static Map<String, String> adminButton(String text, String action) {
      return Map.of("text", text, "callback_data", "admin:" + action);
   }

   public static BotPage players(BackendClient backend, long admin) throws IOException, InterruptedException {
      JsonNode data = backend.deviceRequest("/api/internal/bridge/admin?telegramUserId=" + admin, null);
      JsonNode rows = data.path("players");
      if (rows.isArray() && rows.size() <= 100) {
         StringBuilder text = new StringBuilder("👥 Игроки RE:CREATED\n\n");
         if (!data.path("status").path("state").asText().equals("ONLINE")) {
            text.append("Нет свежих данных об игроках.");
         } else if (rows.isEmpty()) {
            text.append("Сейчас игроков нет.");
         } else {
            text.append("В игре: ").append(rows.size()).append("\n");
            for (JsonNode row : rows) {
               text.append("• ").append(playerName(row)).append("\n");
            }
         }

         return new BotPage(
            text.toString(),
            List.of(
               List.of(adminButton("↻ Обновить", "players"), adminButton("\ud83d\udcca Статистика", "stats")),
               List.of(adminButton("← Администрирование", "home"))
            )
         );
      } else {
         throw new IOException("Invalid bridge players");
      }
   }

   public static BotPage page(BackendClient backend, Long admin) throws IOException, InterruptedException {
      JsonNode data = backend.deviceRequest(admin == null ? "/api/internal/bridge/status" : "/api/internal/bridge/admin?telegramUserId=" + admin, null);
      JsonNode status = admin == null ? data : data.path("status");
      String state = status.path("state").asText();
      if (admin == null) {
         String content = "\ud83c\udf10 Сервер RE:CREATED\n\n" + switch (state) {
            case "ONLINE" -> "\ud83d\udfe2 Сервер в сети\n\n" + population(status);
            case "OFFLINE" -> "⚫ Сервер остановлен\n\nС активным аккаунтом можно получить одно уведомление, когда сервер снова заработает.";
            default -> "⚪ Нет свежих данных о сервере\n\nНе удалось проверить, можно ли зайти. Обновите статус немного позже.";
         };
         if (!status.path("minecraftVersion").asText().isBlank()) {
            content = content + "\n\nMinecraft " + status.path("minecraftVersion").asText();
         }

         var keys = new java.util.ArrayList<List<Map<String,String>>>();
         if (state.equals("OFFLINE")) keys.add(List.of(Map.of("text","🔔 Сообщить, когда сервер заработает","callback_data","support:availability:on")));
         keys.add(List.of(BotPage.button("↻ Обновить", "server"), BotPage.button("← Главное меню", "home")));
         return new BotPage(content,keys);
      } else {
         String text = "\ud83c\udfae Сервер RE:CREATED\n\n" + switch (state) {
            case "ONLINE" -> "\ud83d\udfe2 Онлайн";
            case "OFFLINE" -> "⚫ Остановлен";
            default -> "⚪ Нет свежих данных";
         };
         if (state.equals("ONLINE")) {
            Capacity count = capacity(status);
            text += count == null ? "\nЧисло игроков недоступно." : "\nИгроков: " + count.players() + " / " + count.maximum();
            if (status.path("uptimeSeconds").isIntegralNumber()) {
               text += "\nВремя работы: " + status.path("uptimeSeconds").asLong() / 60L + " мин";
            }
         }

         if (!status.path("minecraftVersion").asText().isBlank()) {
            text = text
               + "\nMinecraft: "
               + status.path("minecraftVersion").asText()
               + "\nCCEC: "
               + status.path("ccecVersion").asText()
               + "\nСервер: "
               + status.path("serverVersion").asText();
         }

         if (admin != null) {
            text = text
               + "\n\n\ud83d\udcca События за 24 ч: "
               + data.path("events24h").asLong()
               + "\nСессии: "
               + data.path("sessions").asLong()
               + "\nУчтено игрового времени: "
               + data.path("playtimeSeconds").asLong() / 60L
               + " мин\nПропущено событий с запуска: "
               + status.path("droppedEvents").asLong()
               + "\n\nТекущие игроки:";
            JsonNode players = data.path("players");
            if (!players.isArray() || players.size() > 100) {
               throw new IOException("Invalid bridge players");
            }

            if (!state.equals("ONLINE")) {
               text += "\nНет свежих данных об игроках.";
            } else if (players.isEmpty()) {
               text += "\nСейчас игроков нет.";
            } else {
               for (int i = 0; i < Math.min(30, players.size()); i++) {
                  text += "\n• " + playerName(players.get(i));
               }
               if (players.size() > 30) text += "\n…и ещё " + (players.size() - 30);
            }
         }

         return new BotPage(text, List.of(
            List.of(adminButton("↻ Обновить", "stats"), adminButton("👥 Все игроки", "players")),
            List.of(adminButton("← Администрирование", "home"))
         ));
      }
   }

   private static String playerName(JsonNode player) throws IOException {
      String name = player.path("username").asText("");
      if (name.isBlank() || name.length() > 32) throw new IOException("Invalid bridge player");
      return name;
   }

   private static ServerPanel.Capacity capacity(JsonNode status) {
      JsonNode players = status.path("playerCount");
      JsonNode maximum = status.path("maxPlayers");
      if (players.isIntegralNumber() && maximum.isIntegralNumber() && players.canConvertToInt() && maximum.canConvertToInt()) {
         int count = players.asInt();
         int limit = maximum.asInt();
         return count >= 0 && limit > 0 && count <= limit ? new ServerPanel.Capacity(count, limit) : null;
      } else {
         return null;
      }
   }

   private static String population(JsonNode status) {
      ServerPanel.Capacity capacity = capacity(status);
      if (capacity == null) {
         return "Число игроков пока недоступно.\nОбновите статус немного позже.";
      } else {
         int count = capacity.players();
         int limit = capacity.maximum();
         int filled = count == 0 ? 0 : (count == limit ? 10 : Math.max(1, Math.min(9, (int)Math.round(10.0 * count / limit))));
         long percent = count == limit ? 100L : Math.min(99L, Math.round(100.0 * count / limit));
         String percentage = count > 0 && percent == 0L ? "<1%" : percent + "%";
         String text = "\ud83d\udc65 Игроки · " + count + " из " + limit + "\n" + "■".repeat(filled) + "□".repeat(10 - filled) + "  " + percentage;
         return text
            + (
               count == limit
                  ? "\n\nВсе места заняты.\nОбновите статус немного позже."
                  : "\nСвободных мест: " + (limit - count) + "\n\nОткройте лаунчер и нажмите «Играть»."
            );
      }
   }

   private record Capacity(int players, int maximum) {
   }
}

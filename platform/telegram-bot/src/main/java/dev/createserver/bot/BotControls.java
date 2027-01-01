package dev.createserver.bot;

import java.util.ArrayList;
import java.util.List;

final class BotControls {
   private BotControls() {
   }

   static String command(String text) {
      return switch (text) {
         case "📥 Скачать лаунчер", "📥 Скачать игру" -> "/play";
         case "🔑 У меня есть код" -> "/code";
         case "💬 Нужна помощь", "💬 Помощь" -> "/help";
         case "👤 Мой профиль" -> "/profile";
         case "\ud83d\udc64 Профиль" -> "/profile";
         case "\ud83c\udfd9 Города" -> "/cities";
         case "\ud83c\udfae Играть" -> "/play";
         case "\ud83c\udf0d Сервер" -> "/server";
         case "\ud83d\udd14 Уведомления" -> "/notifications";
         case "❓ Помощь" -> "/help";
         case "\ud83d\udd11 Ввести код" -> "/code";
         case "\ud83c\udfe0 Главное меню" -> "/menu";
         case "\ud83d\udee0 Администрирование" -> "/admin";
         case "\ud83c\udd98 Поддержка" -> "/support";
         default -> null;
      };
   }

   static List<List<String>> keyboard(BackendClient.Account account, boolean admin) {
      ArrayList<List<String>> rows = new ArrayList<>();
      if (account != null && account.active()) {
         rows.add(List.of("👤 Мой профиль", "🏙 Города"));
         rows.add(List.of("🌍 Сервер", "🔔 Уведомления"));
         rows.add(List.of("📥 Скачать лаунчер", "💬 Помощь"));
      } else {
         rows.add(List.of("📥 Скачать лаунчер", account == null ? "🔑 У меня есть код" : "🆘 Поддержка"));
         rows.add(List.of("🌍 Сервер", "💬 Помощь"));
      }
      if (admin) {
         rows.add(List.of("\ud83d\udee0 Администрирование"));
      }

      return List.copyOf(rows);
   }
}

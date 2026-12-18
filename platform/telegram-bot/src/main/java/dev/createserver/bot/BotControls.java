package dev.createserver.bot;

import java.util.ArrayList;
import java.util.List;

final class BotControls {
   private BotControls() {
   }

   static String command(String text) {
      return switch (text) {
         case "📥 Скачать игру" -> "/play";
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

   static List<List<String>> keyboard(boolean active, boolean admin, boolean appEnabled) {
      ArrayList<List<String>> rows = new ArrayList<>();
      if (active) {
         if (appEnabled) {
            rows.add(List.of("👤 Мой профиль", "🏙 Города"));
            rows.add(List.of("🌍 Сервер", "🔔 Уведомления"));
         } else {
            rows.add(List.of("🌍 Сервер", "👤 Мой профиль"));
         }
         rows.add(List.of("💬 Помощь", "📥 Скачать игру"));
      } else {
         rows.add(List.of("📥 Скачать игру", "🔑 У меня есть код"));
         rows.add(List.of("💬 Нужна помощь"));
      }
      if (admin) {
         rows.add(List.of("\ud83d\udee0 Администрирование"));
      }

      return List.copyOf(rows);
   }
}

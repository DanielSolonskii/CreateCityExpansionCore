package dev.createserver.bot;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

record BotPage(String text, List<List<Map<String, String>>> keyboard, AppButton app) {
   record AppButton(String text, String url) {}

   BotPage(String text, List<List<Map<String, String>>> keyboard) {
      this(text, keyboard, null);
   }

   BotPage withApp(String label, String url) {
      return new BotPage(text, keyboard, new AppButton(label, url));
   }

   List<?> inlineKeyboard(long chatId) {
      if (app == null || chatId <= 0) return keyboard;
      var rows = new ArrayList<List<?>>();
      rows.add(List.of(Map.of("text", app.text(), "web_app", Map.of("url", app.url()))));
      rows.addAll(keyboard);
      return rows;
   }

   String html() {
      String safe = this.text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
      int end = safe.indexOf(10);
      return end < 0 ? "<b>" + safe + "</b>" : "<b>" + safe.substring(0, end) + "</b>" + safe.substring(end);
   }

   static Map<String, String> button(String text, String action) {
      return Map.of("text", text, "callback_data", "menu:v1:" + action);
   }

   static BotPage notice(String text) {
      return new BotPage(text, List.of(List.of(support("login")), List.of(button("← Главное меню", "home"))));
   }

   // Home uses the persistent reply keyboard from BotControls. Other pages use inline buttons.
   static BotPage render(String action, BackendClient.Account account, String launcherUrl, String macLauncherUrl) {
      return switch (action) {
         case "home" -> new BotPage(welcome(account), List.of());
         case "code" -> new BotPage(
            "🔑 Код регистрации\n\nПришлите короткий код из 10 символов с сайта или из лаунчера. Можно и просто отсканировать QR."
               + "\n\nПроверьте имя аккаунта, подтвердите его и вернитесь в окно регистрации."
               + "\n\nДля нового устройства откройте ссылку из лаунчера. Пароль сюда не отправляйте.",
            List.of(List.of(button("Код или QR не работает", "help_code")), List.of(button("← Главное меню", "home")))
         );
         case "help" -> new BotPage(
            "❓ Чем помочь?\n\nВыберите тему или напишите в поддержку. Ответ придёт в этот чат."
               + "\n\n/menu — главное меню\n/cancel — отменить ввод",
            List.of(
               List.of(button("🚀 Первый вход", "help_start"), button("🔑 Код или QR", "help_code")),
               List.of(button("🔐 Не получается войти", "help_login")),
               List.of(button("🎮 Игра не запускается", "help_game")),
               List.of(support("general")),
               List.of(Map.of("text", "📬 Обращения в поддержку", "callback_data", "support:home")),
               List.of(button("← Главное меню", "home"))
            )
         );
         case "help_start" -> help(
            "🚀 Первый вход\n\n1. Создайте аккаунт на https://recreated.ru/ или в лаунчере для Windows. На Mac используйте сайт."
               + "\n2. Откройте ссылку, отсканируйте QR или пришлите код в этот чат."
               + "\n3. Подтвердите аккаунт и вернитесь в окно регистрации."
               + "\n4. Войдите в лаунчер и нажмите «Играть».\n\nАккаунт уже есть? Начните с шага 4.",
            "start"
         );
         case "help_code" -> help(
            "🔑 Код или QR не работает\n\nПри регистрации запросите новый код на сайте или в лаунчере. Отправьте его сюда одним сообщением."
               + "\n\nПодтверждаете устройство? Откройте свежую ссылку из лаунчера в том Telegram, который привязали к аккаунту.",
            "code"
         );
         case "help_login" -> help(
            "🔐 Не получается войти\n\nПроверьте имя и пароль в лаунчере. Если забыли пароль, начните восстановление там же."
               + "\n\nНа новом устройстве откройте ссылку или QR из лаунчера в привязанном Telegram. Проверьте имя и устройство, подтвердите свой вход и вернитесь в лаунчер."
               + "\n\nНикому не сообщайте пароль и коды.",
            "login"
         );
         case "help_game" -> help(
            "🎮 Игра не запускается\n\nДождитесь обновления сборки, проверьте сервер и нажмите «Играть» ещё раз."
               + "\n\nЕсли ошибка осталась, пришлите в поддержку её текст, версию лаунчера и вашу систему. На скриншоте скройте пароли и коды.",
            "game"
         );
         case "help_access" -> help(
            "🌐 Где создать аккаунт\n\nНа Windows и Mac откройте https://recreated.ru/ и выберите регистрацию. На Windows можно также зарегистрироваться в лаунчере."
               + "\n\nПодтвердите аккаунт в этом чате и вернитесь в окно регистрации.",
            "access"
         );
         case "launcher" -> new BotPage(
            "📥 Скачать лаунчер\n\nВыберите систему компьютера. Установите лаунчер, войдите в аккаунт и нажмите «Играть»."
               + "\n\nДля macOS нужен Mac с чипом Apple M1 или новее.",
            List.of(List.of(installer("Windows (x64)", launcherUrl, "launcher_windows")),
                    List.of(installer("macOS (Apple Silicon)", macLauncherUrl, "launcher_macos")),
                    List.of(button("🚀 Первый вход", "help_start"), button("← Главное меню", "home")),
                    List.of(support("install")))
         );
         case "launcher_windows" -> download("Windows", launcherUrl);
         case "launcher_macos" -> download("macOS", macLauncherUrl);
         default -> throw new IllegalArgumentException("Unknown menu page");
      };
   }

   private static String welcome(BackendClient.Account account) {
      if (account == null) {
         return "🏙 Добро пожаловать в RE:CREATED!\n\nМир городов и заводов в Minecraft."
            + "\n\nСоздайте аккаунт на https://recreated.ru/ или в лаунчере для Windows. На Mac используйте сайт."
            + "\n\nУже есть код? Пришлите его сюда или отсканируйте QR. После подтверждения вернитесь в окно регистрации.";
      }
      if (!account.active()) {
         return "🔐 Доступ к RE:CREATED\n\nTelegram привязан, но аккаунт пока не активен."
            + " Проверьте статус в лаунчере или нажмите «Поддержка». Повторная регистрация не нужна.";
      }
      return "👋 Привет, " + account.username() + "!";
   }

   static Map<String, String> support(String category) {
      return Map.of("text", "✍️ Написать в поддержку", "callback_data", "support:new:" + category);
   }

   private static Map<String, String> installer(String name, String url, String fallback) {
      return url == null ? button(name + " · нет ссылки", fallback) : Map.of("text", name, "url", url);
   }

   private static BotPage help(String text, String category) {
      var keys = new ArrayList<List<Map<String, String>>>();
      switch (category) {
         case "start", "access" -> {
            keys.add(List.of(button("📥 Скачать лаунчер", "launcher"), button("🔑 Ввести код", "code")));
            if (category.equals("start")) keys.add(List.of(button("🌐 Где создать аккаунт", "help_access")));
         }
         case "game" -> keys.add(List.of(button("🌍 Проверить сервер", "server")));
         case "code" -> keys.add(List.of(button("🔑 Ввести код", "code")));
      }
      keys.add(List.of(support(category)));
      keys.add(List.of(button("← Помощь", "help"), button("Главное меню", "home")));
      return new BotPage(text, keys);
   }

   private static BotPage download(String platform, String url) {
      var keys = new ArrayList<List<Map<String, String>>>();
      String info;
      if (url == null) {
         info = "Ссылка пока не настроена для " + platform + ". Запросите её в поддержке.";
         keys.add(List.of(support("install")));
      } else {
         keys.add(List.of(Map.of("text", "📥 Скачать для " + platform, "url", url)));
         info = platform.equals("macOS")
            ? "Для Mac с чипом Apple M1 или новее. Создайте аккаунт на https://recreated.ru/ и войдите в лаунчер."
            : "Для Windows x64. Создайте аккаунт на https://recreated.ru/ или в лаунчере.";
      }
      keys.add(List.of(button("🚀 Первый вход", "help_start")));
      keys.add(List.of(button("← Выбрать систему", "launcher"), button("Главное меню", "home")));
      return new BotPage("📥 Лаунчер · " + platform + "\n\n" + info, keys);
   }
}

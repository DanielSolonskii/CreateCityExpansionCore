package dev.createserver.bot;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
      return Map.of("text", text.startsWith("← ") ? "← Назад" : text, "callback_data", "menu:v1:" + action);
   }

   static BotPage notice(String text) {
      return new BotPage(text, List.of(List.of(support("login")),List.of(button("← Назад", "home"))));
   }

   static BotPage render(String action, BackendClient.Account account, String launcherUrl) {
      return render(action, account, launcherUrl, null);
   }

   static BotPage render(String action, BackendClient.Account account, String launcherUrl, String macLauncherUrl) {
      boolean active = account != null && account.active();
      if (Set.of("account", "notifications").contains(action) && !active) {
         action = "home";
      }
      return switch (action) {
         case "account" -> new BotPage(
            "\ud83d\udc64 Мой профиль\n\n" + account.username() + "\nTelegram привязан. Аккаунт активен.",
            List.of(List.of(button("\ud83d\udcbb Мои устройства", "devices")), List.of(button("← Главное меню", "home")))
         );
         case "server" -> notice("\ud83c\udf0d Сервер RE:CREATED\n\nСтатус пока недоступен. Попробуйте обновить страницу.");
         case "notifications" -> notice("\ud83d\udd14 Уведомления\n\nОткройте настройки уведомлений в главном меню.");
         case "code" -> new BotPage(
            "\ud83d\udd11 Код регистрации\n\nОтправьте сюда короткий код с сайта или из лаунчера. Например, /code XXXXX-XXXXX\n\nМожно отправить короткий код без команды. Или отсканируйте QR. После подтверждения вернитесь в окно регистрации.\n\nДля подтверждения нового устройства откройте ссылку или QR из лаунчера. Пароль боту не нужен.",
            List.of(List.of(button("Код или QR не работает", "help_code")), List.of(button("← Главное меню", "home")))
         );
         case "help" -> new BotPage(
            "❓ Чем помочь?\n\nВыберите ситуацию — подскажем следующий шаг.\n\n/menu — открыть меню\n/cancel — отменить ввод сообщения",
            List.of(
               List.of(button("\ud83d\ude80 Первый вход", "help_start")),
               List.of(button("\ud83d\udd11 Код или QR не работает", "help_code")),
               List.of(button("\ud83d\udd10 Не получается войти", "help_login")),
               List.of(button("\ud83c\udfae Игра не запускается", "help_game")),
               List.of(button("Где создать аккаунт", "help_access")),
               List.of(support("general")), List.of(Map.of("text","📬 Мои обращения","callback_data","support:home")),
               List.of(button("← Главное меню", "home"))
            )
         );
         case "help_start" -> help(
            "\ud83d\ude80 Первый вход\n\n1. Создайте аккаунт на https://recreated.ru/ или в лаунчере для Windows. На Mac используйте сайт.\n2. Откройте ссылку, отсканируйте QR или отправьте код регистрации в этот чат.\n3. Подтвердите аккаунт и вернитесь в окно регистрации.\n4. Установите лаунчер, если ещё не сделали этого. Войдите в аккаунт и нажмите «Играть».\n\nЕсли аккаунт уже есть, переходите сразу к шагу 4.",
            true,"start"
         );
         case "help_code" -> help(
            "\ud83d\udd11 Код или QR не работает\n\nВернитесь в окно регистрации на сайте или в лаунчере. Если код истёк, запросите новый и отправьте его сюда или отсканируйте QR.\n\nДля нового устройства откройте ссылку или QR из запроса на вход.\n\nЕсли регистрация уже завершилась, войдите в лаунчере. Если Telegram занят другим аккаунтом, обратитесь в поддержку.",
            false,"code"
         );
         case "help_login" -> help(
            "\ud83d\udd10 Не получается войти\n\n1. Проверьте имя аккаунта и пароль в лаунчере.\n2. Если нужен допуск устройства, откройте свежую ссылку или QR в том Telegram, который привязали при регистрации.\n3. Проверьте аккаунт и устройство, подтвердите свой запрос и вернитесь в лаунчер.\n\nНет доверенных устройств? Первое устройство подтверждается через привязанный Telegram. Создавать новый аккаунт не нужно.\n\nНе помогло? Передайте организатору текст ошибки. Пароль боту не нужен.",
            false,"login"
         );
         case "help_game" -> help(
            "\ud83c\udfae Игра не запускается\n\n1. Дождитесь обновления сборки в лаунчере.\n2. Проверьте состояние сервера кнопкой ниже.\n3. Повторите запуск.\n\nЕсли ошибка повторяется, передайте организатору её текст, систему компьютера и версию лаунчера. Перед отправкой скриншота скройте пароли, коды и ключи.",
            true,"game"
         );
         case "help_access" -> help(
            "Где создать аккаунт\n\nРегистрация открыта на https://recreated.ru/ для Windows и macOS. На Windows можно также зарегистрироваться в лаунчере.\n\nПодтвердите регистрацию в этом чате и вернитесь в окно, где начали регистрацию.",
            false,"access"
         );
         case "launcher" -> new BotPage(
            "📥 Скачать игру\n\nВыберите систему компьютера. После установки откройте лаунчер и войдите в аккаунт.",
            List.of(List.of(installer("Windows (x64)",launcherUrl,"launcher_windows")),
                    List.of(installer("macOS (Apple Silicon)",macLauncherUrl,"launcher_macos")),
                    List.of(support("install"),button("← Назад","home")))
         );
         case "launcher_windows" -> download("Windows", launcherUrl);
         case "launcher_macos" -> download("macOS", macLauncherUrl);
         default -> active
            ? new BotPage(
               "Привет, " + account.username() + "!",
               List.of(
                  List.of(button("\ud83d\udc64 Мой профиль", "account"), button("\ud83c\udfd9 Мои города", "cities")),
                  List.of(button("\ud83c\udfae Начать играть", "launcher"), button("\ud83c\udf0d Сервер", "server")),
                  List.of(button("\ud83d\udd14 Уведомления", "preferences"), button("❓ Помощь", "help"))
               )
            )
            : new BotPage(
               "RE:CREATED · Добро пожаловать\n\n"
                  + (
                     account == null
                        ? "Мир городов, производства и совместной игры.\n\n1. Создайте аккаунт на https://recreated.ru/ или в лаунчере для Windows. На Mac используйте сайт.\n2. Подтвердите регистрацию здесь и вернитесь в окно регистрации.\n3. Войдите в аккаунт в лаунчере.\n\nУже видите QR или код? Отсканируйте QR или отправьте код в этот чат."
                        : "Telegram привязан, но аккаунт пока не активен. Проверьте лаунчер или обратитесь к организатору альфы. Повторная регистрация не нужна."
                  ),
               List.of(
                  List.of(button("\ud83c\udfae Скачать лаунчер", "launcher")),
                  List.of(button("\ud83d\udd11 Ввести код", "code")),
                  List.of(button("\ud83c\udf0d Сервер", "server"), button("❓ Помощь", "help"))
               )
            );
      };
   }

   static Map<String,String> support(String category) {
      return Map.of("text","✍️ Написать в поддержку","callback_data","support:new:"+category);
   }

   private static Map<String,String> installer(String name,String url,String fallback) {
      return url == null ? button(name,fallback) : Map.of("text",name,"url",url);
   }

   private static BotPage help(String text, boolean download,String category) {
      ArrayList<List<Map<String, String>>> keys = new ArrayList<>();
      keys.add(List.of(support(category)));
      if (download) {
         keys.add(List.of(button("\ud83c\udfae Скачать лаунчер", "launcher"), button("\ud83c\udf0d Сервер", "server")));
      }

      keys.add(List.of(button("← Назад","help")));
      return new BotPage(text, keys);
   }

   private static BotPage download(String platform, String url) {
      ArrayList<List<Map<String, String>>> keys = new ArrayList<>();
      if (url != null) {
         keys.add(List.of(Map.of("text", "\ud83d\udce5 Скачать для " + platform, "url", url)));
      }

      keys.add(List.of(button("\ud83d\ude80 Как установить", "help_start")));
      keys.add(List.of(button("← Выбрать систему", "launcher"), button("Главное меню", "home")));
      String compatibility = platform.equals("macOS")
         ? "Для Mac с Apple Silicon (M1 и новее). Для Intel Mac уточните доступность у организатора."
         : "Установщик лаунчера для Windows.";
      return new BotPage(
         "\ud83d\udce5 Лаунчер · "
            + platform
            + "\n\n"
            + (
               url == null
                  ? "Ссылка пока не настроена для " + platform + ". Уточните её у организатора альфы."
                  : compatibility + "\n\nСкачайте и установите лаунчер. Если у вас ещё нет аккаунта, создайте его на https://recreated.ru/"
                    + (platform.equals("macOS") ? "." : " или в лаунчере.") + " Затем войдите в аккаунт."
            ),
         keys
      );
   }
}

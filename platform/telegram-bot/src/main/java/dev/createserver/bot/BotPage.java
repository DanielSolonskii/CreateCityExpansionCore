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
            "\ud83d\udd11 Код из лаунчера\n\nОтправьте сюда короткий код с экрана регистрации. Например:\n/code XXXXX-XXXXX\n\nМожно отправить короткий код без команды. Или отсканируйте QR. После подтверждения вернитесь к компьютеру. Для подтверждения нового устройства откройте ссылку или QR из лаунчера.\n\nПароль и альфа-ключ боту не нужны.",
            List.of(List.of(button("Код или QR не работает", "help_code")), List.of(button("← Главное меню", "home")))
         );
         case "help" -> new BotPage(
            "❓ Чем помочь?\n\nВыберите ситуацию — подскажем следующий шаг.\n\n/menu — открыть меню\n/cancel — отменить ввод сообщения",
            List.of(
               List.of(button("\ud83d\ude80 Первый вход", "help_start")),
               List.of(button("\ud83d\udd11 Код или QR не работает", "help_code")),
               List.of(button("\ud83d\udd10 Не получается войти", "help_login")),
               List.of(button("\ud83c\udfae Игра не запускается", "help_game")),
               List.of(button("\ud83c\udf9f Где взять альфа-ключ", "help_access")),
               List.of(support("general")), List.of(Map.of("text","📬 Мои обращения","callback_data","support:home")),
               List.of(button("← Главное меню", "home"))
            )
         );
         case "help_start" -> help(
            "\ud83d\ude80 Первый вход\n\n1. Скачайте лаунчер для своего компьютера.\n2. Создайте аккаунт с альфа-ключом.\n3. Откройте QR или ссылку из лаунчера в Telegram и подтвердите свой аккаунт. Можно также отправить сюда короткий код регистрации.\n4. Вернитесь в лаунчер, войдите и нажмите «Играть».\n\nУже есть аккаунт? Повторная регистрация не нужна — войдите в него.",
            true,"start"
         );
         case "help_code" -> help(
            "\ud83d\udd11 Код или QR не работает\n\nСрок действия ограничен. Откройте лаунчер и запросите новый QR или код, затем сразу откройте его здесь.\n\nРегистрация: отправьте короткий код или откройте QR.\nНовое устройство: откройте ссылку или QR именно из запроса на вход.\n\nЕсли регистрация уже завершилась, вернитесь ко входу в лаунчере. Если Telegram занят другим аккаунтом, обратитесь к организатору альфы.",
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
            "\ud83c\udf9f Доступ к альфе\n\nАльфа-ключ выдаёт организатор RE:CREATED. Он нужен один раз — при создании аккаунта в лаунчере.\n\nЕсли ключа нет или он не принимается, уточните доступ у организатора. Бот ключи не выдаёт; отправлять их сюда не нужно.",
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
                        ? "Мир городов, производства и совместной игры.\n\n1. Скачайте лаунчер.\n2. Создайте аккаунт с альфа-ключом.\n3. Подтвердите Telegram здесь.\n\nУже видите QR или код в лаунчере? Откройте QR или отправьте код в этот чат."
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
                  : compatibility + "\n\nСкачайте и установите лаунчер. Затем войдите в аккаунт или создайте новый с альфа-ключом."
            ),
         keys
      );
   }
}

package dev.createserver.bot;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

public final class BotHandler {
   private final String botUsername;
   private final String launcherUrl;
   private final String macLauncherUrl;
   private final String appUrl;
   private final BackendClient backend;
   private final TelegramClient telegram;
   private final ReportAdminPanel reports;
   private final BroadcastPanel broadcasts;
   private final BotSupportPanel support;
   private final Map<Long, Long> menus = new LinkedHashMap<Long, Long>(128, 0.75F, true) {
      @Override
      protected boolean removeEldestEntry(Entry<Long, Long> entry) {
         return this.size() > 10000;
      }
   };
   private final Map<Long, Boolean> freshMenus = new LinkedHashMap<Long, Boolean>(128, 0.75F, true) {
      @Override
      protected boolean removeEldestEntry(Entry<Long, Boolean> entry) {
         return this.size() > 10000;
      }
   };
   private final Map<Long, List<List<String>>> shownControls = new LinkedHashMap<Long, List<List<String>>>(128, 0.75F, true) {
      @Override
      protected boolean removeEldestEntry(Entry<Long, List<List<String>>> entry) {
         return this.size() > 10000;
      }
   };
   private static final Set<String> ACTIONS = Set.of(
      "home",
      "account",
      "server",
      "launcher",
      "notifications",
      "help",
      "code",
      "devices",
      "launcher_windows",
      "launcher_macos",
      "help_start",
      "help_code",
      "help_login",
      "help_game",
      "help_access"
   );
   private static final Map<String, String> SHORTCUTS = Map.of(
      "play", "launcher", "profile", "account", "cities", "cities", "server", "server", "devices", "devices", "notifications", "preferences"
   );
   private static final Pattern REGISTRATION_CODE = Pattern.compile("(?i)[23456789ABCDEFGHJKLMNPQRSTUVWXYZ]{5}-?[23456789ABCDEFGHJKLMNPQRSTUVWXYZ]{5}");

   public BotHandler(String username, String launcherUrl, BackendClient backend, TelegramClient telegram) {
      this(username, launcherUrl, backend, telegram, Set.of());
   }

   public BotHandler(String username, String launcherUrl, BackendClient backend, TelegramClient telegram, Set<Long> admins) {
      this(username, launcherUrl, null, backend, telegram, admins);
   }

   public BotHandler(String username, String launcherUrl, String macLauncherUrl, BackendClient backend, TelegramClient telegram, Set<Long> admins) {
      this(username, launcherUrl, macLauncherUrl, backend, telegram, admins, null);
   }

   BotHandler(String username, String launcherUrl, String macLauncherUrl, BackendClient backend, TelegramClient telegram,
              Set<Long> admins, String appUrl) {
      this.botUsername = username;
      this.launcherUrl = launcherUrl;
      this.macLauncherUrl = macLauncherUrl;
      this.appUrl = appUrl;
      this.backend = backend;
      this.telegram = telegram;
      this.reports = new ReportAdminPanel(admins, backend, telegram);
      this.broadcasts = new BroadcastPanel(admins, backend, telegram);
      this.support = new BotSupportPanel(admins, backend, telegram);
   }

   public void notifyReports() throws InterruptedException {
      this.reports.notifyPending();
   }

   public void notifyBroadcasts() throws InterruptedException {
      this.broadcasts.deliver();
   }

   public void notifySupport() throws InterruptedException {
      this.support.deliver();
   }

   void leaveInput(long userId) {
      this.broadcasts.leave(userId);
      this.support.leave(userId);
      CommunityBot.leave(userId);
   }

   public void handle(JsonNode update) throws IOException, InterruptedException {
      boolean callback = update.has("callback_query");
      JsonNode event = callback ? update.path("callback_query") : update.path("message");
      JsonNode message = callback ? event.path("message") : event;
      JsonNode sender = event.path("from");
      long userId = sender.path("id").asLong();
      long chatId = message.path("chat").path("id").asLong();
      if (message.path("chat").path("type").asText().equals("private")
         && !sender.path("is_bot").asBoolean()
         && userId > 0L
         && chatId == userId
         && !message.has("forward_origin")) {
         String text = callback ? "" : message.path("text").asText("").strip();
         String shortcutCommand = BotControls.command(text);
         if (shortcutCommand != null) text = shortcutCommand;
         // Clear all recipients before any composer can consume a navigation command or code.
         if (callback || text.startsWith("/") || REGISTRATION_CODE.matcher(text).matches()) {
            this.leaveInput(userId);
         }

         if (!CommunityBot.handle(update, userId, this.backend, this.telegram)) {
            if (callback) {
               String data = event.path("data").asText();
               long messageId = message.path("message_id").asLong();
               if (BotSupportPanel.handles(data)) {
                  this.telegram.answer(event.path("id").asText());
                  if (messageId > 0L) {
                     BotPage page;
                     try {
                        Long current = menus.get(chatId);
                        boolean stale = current != null && current != messageId;
                        boolean write = data.startsWith("support:new") || data.contains("reply:") || data.contains("admin_close:") || data.startsWith("support:availability:");
                        page = this.support.page(userId, stale && write ? "support:home" : data);
                     } catch (IOException var28) {
                        boolean subscription = data.startsWith("support:availability");
                        page = new BotPage(
                           subscription
                              ? "\ud83d\udd14 Подписка на запуск сервера\n\nНе удалось проверить или сохранить подписку. Изменение могло примениться — обновите её состояние. Для подписки нужен активный аккаунт с привязанным Telegram."
                              : "\ud83c\udd98 Поддержка\n\nНе удалось открыть обращение или сохранить действие. Обновите список: при потере связи изменение могло уже примениться.",
                           List.of(
                              List.of(
                                 Map.of(
                                    "text",
                                    subscription ? "Проверить подписку" : "Мои обращения",
                                    "callback_data",
                                    subscription ? "support:availability" : "support:home"
                                 )
                              ),
                              List.of(BotPage.button("❓ Помощь", "help"), BotPage.button("Главное меню", "home"))
                           )
                        );
                     }

                     try {
                        this.renderConfirmation(chatId, messageId, page);
                     } catch (IOException | InterruptedException failure) {
                        this.support.leave(userId);
                        throw failure;
                     }
                  }
               } else {
                  if (data.startsWith("broadcast:")) {
                     this.telegram.answer(event.path("id").asText(), this.broadcasts.admin(userId) ? "" : "Нет доступа.");
                     if (this.broadcasts.admin(userId) && messageId > 0L) {
                        BotPage page;
                        try {
                           page = this.broadcasts.page(userId, data);
                        } catch (IOException var20) {
                           page = new BotPage(
                              "Рассылки временно недоступны или действие уже изменено. Обновите список, прежде чем создавать новый пост.",
                              List.of(List.of(Map.of("text", "\ud83d\udce3 Рассылки", "callback_data", "broadcast:home")))
                           );
                        }

                        try {
                           this.renderConfirmation(chatId, messageId, page);
                        } catch (IOException | InterruptedException failure) {
                           this.broadcasts.leave(userId);
                           throw failure;
                        }
                     }
                  } else {
                     if (data.startsWith("admin:")) {
                        this.telegram.answer(event.path("id").asText(), this.reports.admin(userId) ? "" : "Нет доступа.");
                        if (this.reports.admin(userId) && messageId > 0L) {
                           BotPage page;
                           try {
                              page = this.reports.page(userId, data, event.path("id").asText());
                           } catch (IOException var21) {
                              page = new BotPage(
                                 "Репорт недоступен, уже изменён другим админом или сервис временно не отвечает.",
                                 List.of(List.of(Map.of("text", "↻ Репорты", "callback_data", "admin:list:0")))
                              );
                           }

                           Long current = this.menus.get(chatId);
                           if (current != null && current != messageId && data.matches("admin:(?:take|close|reject):.*")) {
                              this.telegram.editPage(chatId, messageId, page);
                           }

                           this.renderConfirmation(chatId, messageId, page);
                        }
                     } else if (data.matches("(?:trust|drop|revoke):[0-9a-fA-F-]{36}")) {
                        this.telegram.answer(event.path("id").asText());
                        if (messageId > 0L) {
                           String id;
                           try {
                              id = UUID.fromString(data.substring(data.indexOf(58) + 1)).toString();
                           } catch (IllegalArgumentException var22) {
                              return;
                           }

                           BotPage pagex;
                           try {
                              if (data.startsWith("drop:")) {
                                 JsonNode rows = this.backend.deviceRequest("/api/internal/devices/telegram/" + userId, null);
                                 String label = null;
                                 for (JsonNode row : rows) {
                                    if (row.path("deviceId").asText().equals(id)) {
                                       label = row.path("label").asText("").strip();
                                       break;
                                    }
                                 }

                                 if (label == null || label.isEmpty() || label.length() > 64 || label.codePoints().anyMatch(Character::isISOControl)) {
                                    throw new IOException("Device unavailable");
                                 }

                                 pagex = new BotPage(
                                    "💻 Отозвать доступ?\n\nУстройство: " + label
                                       + "\n\nПри следующем входе на этом устройстве понадобятся пароль и подтверждение через Telegram.",
                                    List.of(
                                       List.of(Map.of("text", "Отозвать устройство", "callback_data", "revoke:" + id)),
                                       List.of(BotPage.button("Отмена", "devices"))
                                    )
                                 );
                              } else {
                                 this.backend
                                    .deviceRequest(
                                       "/api/internal/devices/" + id + (data.startsWith("trust:") ? "/approve" : "/revoke"), Map.of("telegramUserId", userId)
                                    );
                                 pagex = new BotPage(
                                    data.startsWith("trust:")
                                       ? "✅ Устройство подтверждено\n\nВернитесь в лаунчер — теперь можно войти и нажать «Играть»."
                                       : "✅ Доверие устройству отозвано\n\nДля следующего входа на нём потребуется новое подтверждение.",
                                    List.of(
                                       List.of(BotPage.button("\ud83d\udcbb Мои устройства", "devices")), List.of(BotPage.button("← Главное меню", "home"))
                                    )
                                 );
                              }
                           } catch (IOException var29) {
                              pagex = new BotPage(
                                 "\ud83d\udd10 Не удалось подтвердить действие\n\nЗапрос мог истечь, а при потере связи действие могло уже примениться. Сначала проверьте лаунчер и список устройств. Если вход не разрешён, откройте свежий QR в лаунчере.",
                                 List.of(
                                    List.of(BotPage.button("\ud83d\udcbb Проверить устройства", "devices")),
                                    List.of(BotPage.support("login")),
                                    List.of(BotPage.button("← Главное меню", "home"))
                                 )
                              );
                           }

                           this.renderConfirmation(chatId, messageId, pagex);
                        }
                     } else if (data.matches("verify:[A-Za-z0-9_-]{43}")) {
                        this.telegram.answer(event.path("id").asText());
                        String username = sender.path("username").isTextual() ? sender.path("username").asText() : null;

                        String reply;
                        int status;
                        try {
                           status = this.backend.accept(data.substring(7), userId, username);
                           checkService(status);
                           reply = status == 200
                              ? "✅ Аккаунт подтверждён\n\nВернитесь в окно регистрации на сайте или в лаунчере. Затем войдите в лаунчер и нажмите «Играть»."
                              : (
                                 status == 409
                                    ? "\ud83d\udd11 Подтверждение недоступно\n\nTelegram уже может быть привязан. Проверьте состояние регистрации на сайте или в лаунчере. Если аккаунт готов, переходите ко входу."
                                    : "\ud83d\udd11 Код уже не действует\n\nКод истёк или уже использован. Вернитесь в окно регистрации на сайте или в лаунчере. Если регистрация не завершилась, запросите новый QR или код."
                              );
                        } catch (IOException var23) {
                           reply = "Подтверждение сейчас недоступно. Проверьте состояние регистрации на сайте или в лаунчере и при необходимости повторите попытку.";
                           this.renderConfirmation(
                              chatId, messageId, new BotPage(reply, List.of(
                                 List.of(Map.of("text", "Повторить подтверждение", "callback_data", data)),
                                 List.of(BotPage.button("← Главное меню", "home"))))
                           );
                           return;
                        }

                        this.renderConfirmation(
                           chatId,
                           messageId,
                           new BotPage(reply, List.of(
                              List.of(status == 200 ? BotPage.button("📥 Скачать лаунчер", "launcher") : BotPage.button("🔑 Помощь с кодом", "help_code")),
                              List.of(BotPage.button("← Главное меню", "home"))))
                        );
                     } else {
                        String action = data.startsWith("menu:v1:") ? data.substring(8) : "";
                        if (action.equals("here")) {
                           this.telegram.answer(event.path("id").asText());
                           if (messageId > 0L) {
                              this.freshMenus.put(chatId, true);
                              this.show(chatId, "home", null);
                           }
                        } else {
                           boolean known = ACTIONS.contains(action) || PlayerPanel.handles(action);
                           if (known) {
                              this.telegram.answer(event.path("id").asText());
                           } else {
                              this.telegram.answer(event.path("id").asText(), "Эта кнопка устарела. Открываю главное меню.");
                           }

                           if (messageId > 0L) {
                              Long current = this.menus.get(chatId);
                              if (current != null && current != messageId) {
                                 // Server availability notices have their own message, separate from the current menu.
                                 if (!action.equals("server")) action = "home";
                              } else {
                                 this.menus.put(chatId, messageId);
                              }

                              this.show(chatId, known ? action : "home", null);
                           }
                        }
                     }
                  }
               }
            } else {
               if (message.path("message_id").asLong() > 0L) {
                  this.freshMenus.put(chatId, true);
               }

               try {
                  BotPage ticket = this.support.message(userId, update.path("update_id").asLong(), message);
                  if (ticket != null) {
                     this.showPage(chatId, ticket);
                     return;
                  }
               } catch (IOException var27) {
                  this.showPage(
                     chatId,
                     new BotPage(
                        "\ud83c\udd98 Не удалось подтвердить сохранение\n\nСообщение могло сохраниться. Проверьте обращение в списке перед повторной отправкой.",
                        List.of(List.of(Map.of("text", "Мои обращения", "callback_data", "support:home")), List.of(BotPage.button("Главное меню", "home")))
                     )
                  );
                  return;
               }

               try {
                  BotPage draft = this.broadcasts.message(userId, update.path("update_id").asLong(), message);
                  if (draft != null) {
                     this.showPage(chatId, draft);
                     return;
                  }
               } catch (IOException var31) {
                  this.showPage(
                     chatId,
                     new BotPage(
                        "Не удалось подготовить предпросмотр. Проверьте список черновиков: пост мог быть сохранён. Игрокам ничего не отправлено без подтверждения.",
                        List.of(List.of(Map.of("text", "\ud83d\udce3 Рассылки", "callback_data", "broadcast:home")))
                     )
                  );
                  return;
               }

               if (text.matches("(?i)/cancel(?:@" + Pattern.quote(this.botUsername) + ")?")) {
                  this.show(chatId, "home", "Ввод отменён. Выберите раздел меню.");
               } else if (text.matches("(?i)/support(?:@" + Pattern.quote(this.botUsername) + ")?")) {
                  try {
                     this.showPage(chatId, this.support.page(userId, "support:home"));
                  } catch (IOException var24) {
                     this.showPage(
                        chatId,
                        new BotPage(
                           "\ud83c\udd98 Поддержка\n\nСписок обращений временно недоступен. Откройте /support ещё раз.",
                           List.of(List.of(BotPage.button("❓ Помощь со входом", "help_login")), List.of(BotPage.button("Главное меню", "home")))
                        )
                     );
                  }
               } else if (!text.matches("(?i)/admin(?:@" + Pattern.quote(this.botUsername) + ")?")) {
                  for (Entry<String, String> shortcut : SHORTCUTS.entrySet()) {
                     if (text.matches("(?i)/" + shortcut.getKey() + "(?:@" + Pattern.quote(this.botUsername) + ")?")) {
                        this.show(chatId, shortcut.getValue(), null);
                        return;
                     }
                  }

                  if (!text.matches("(?i)/start(?:@" + Pattern.quote(this.botUsername) + ")?\\s+d_[A-Za-z0-9_-]{43}")) {
                     String var19 = PasswordResetTelegram.notice(text, this.botUsername, userId, this.backend);
                     if (var19 != null) {
                        this.showNotice(chatId, var19);
                     } else {
                        Optional<StartCommand> start = StartCommand.parse(text, this.botUsername);
                        String token = start.isPresent() ? start.get().registrationToken() : null;
                        String code = null;
                        String command = "(?i)/code(?:@" + Pattern.quote(this.botUsername) + ")?";
                        if (text.matches(command)) {
                           this.show(chatId, "code", null);
                        } else {
                           if (text.matches(command + "\\s+(?s:.*)")) {
                              code = text.split("\\s+", 2)[1].trim();
                              if (!REGISTRATION_CODE.matcher(code).matches()) {
                                 this.showPage(chatId, new BotPage(
                                    "🔑 Проверьте код\n\nНужны 10 букв и цифр с сайта или из лаунчера. Можно с дефисом посередине или без него. Отправьте только код, без пароля.",
                                    List.of(List.of(BotPage.button("Код или QR не работает", "help_code")),
                                       List.of(BotPage.button("← Главное меню", "home")))));
                                 return;
                              }
                           } else if (REGISTRATION_CODE.matcher(text).matches()) {
                              code = text;
                           }

                           if (token == null && code == null) {
                              if (text.matches("(?i)/help(?:@" + Pattern.quote(this.botUsername) + ")?")) {
                                 this.show(chatId, "help", null);
                              } else if (text.matches("(?i)/menu(?:@" + Pattern.quote(this.botUsername) + ")?")) {
                                 this.show(chatId, "home", null);
                              } else {
                                 this.show(
                                    chatId,
                                    "home",
                                    start.isPresent() ? null : "Не понял сообщение. Выберите раздел ниже или откройте /help."
                                 );
                              }
                           } else {
                              BackendClient.Preview preview;
                              try {
                                 preview = this.backend.prepare(token, code, userId);
                                 checkService(preview.status());
                              } catch (IOException var26) {
                                 this.showNotice(chatId, "Подтверждение сейчас недоступно. Попробуйте позже. Пароль боту не нужен.");
                                 return;
                              }

                              if (preview.status() == 200) {
                                 this.showPage(
                                    chatId,
                                    new BotPage(
                                       "\ud83d\udd11 Подтверждение регистрации\n\nАккаунт: "
                                          + preview.username()
                                          + "\n\nПроверьте имя. Этот Telegram будет привязан к аккаунту. Подтверждайте только свою регистрацию, затем вернитесь в окно регистрации на сайте или в лаунчере.",
                                       List.of(
                                          List.of(Map.of("text", "✅ Подтвердить регистрацию", "callback_data", "verify:" + preview.ticket())),
                                          List.of(BotPage.button("← Главное меню", "home"))
                                       )
                                    )
                                 );
                              } else {
                                 this.showNotice(
                                    chatId,
                                    preview.status() == 429
                                       ? "Слишком много попыток. Подождите 15 минут и повторите."
                                       : "\ud83d\udd11 Код или ссылка уже не действуют\n\nЗапросите свежий QR или код в окне регистрации на сайте или в лаунчере. Если регистрация уже завершилась, просто войдите в аккаунт."
                                 );
                              }
                           }
                        }
                     }
                  } else {
                     try {
                        JsonNode previewx = this.backend
                           .deviceRequest(
                              "/api/internal/devices/preview", Map.of("verificationToken", text.split("\\s+", 2)[1].substring(2), "telegramUserId", userId)
                           );
                        String idx = UUID.fromString(previewx.path("deviceId").asText()).toString();
                        String username = previewx.path("username").asText();
                        String label = previewx.path("label").asText();
                        if (!username.matches("[a-z][a-z0-9_]{2,31}") || label.length() > 64) {
                           throw new IOException("Invalid preview");
                        }

                        this.showPage(
                           chatId,
                           new BotPage(
                              "\ud83d\udd10 Это ваш вход?\n\nАккаунт: "
                                 + username
                                 + "\nУстройство: "
                                 + label
                                 + "\n\nПодтвердите устройство, только если вы сейчас входите в лаунчер. Если запрос не ваш, не подтверждайте его.",
                              List.of(
                                 List.of(Map.of("text", "✅ Подтвердить устройство", "callback_data", "trust:" + idx)),
                                 List.of(BotPage.button("Закрыть без подтверждения", "home"))
                              )
                           )
                        );
                     } catch (IllegalArgumentException | IOException var30) {
                        this.showPage(
                           chatId,
                           new BotPage(
                              "\ud83d\udd10 Не удалось открыть запрос\n\nQR мог истечь или Telegram не совпадает с привязанным при регистрации. Запросите свежий QR в лаунчере своего аккаунта и откройте его снова.",
                              List.of(List.of(BotPage.support("login")), List.of(BotPage.button("← Главное меню", "home")))
                           )
                        );
                     }
                  }
               } else if (!this.reports.admin(userId)) {
                  this.showNotice(chatId, "Нет доступа.");
               } else {
                  try {
                     this.showPage(chatId, this.reports.page(userId, "admin:home", "command"));
                  } catch (IOException var25) {
                     this.showNotice(chatId, "Админ-раздел временно недоступен.");
                  }
               }
            }
         }
      }
   }

   private void show(long chatId, String action, String notice) throws IOException, InterruptedException {
      if (action.startsWith("help") || action.startsWith("launcher") || action.equals("code")) {
         this.showPage(chatId, BotPage.render(action, null, this.launcherUrl, this.macLauncherUrl));
      } else if (action.equals("server")) {
         BotPage status;
         try {
            status = ServerPanel.page(this.backend, null);
         } catch (IOException var15) {
            status = new BotPage(
               "\ud83c\udf0d Статус сервера\n\nНе удалось получить свежие данные. Это ещё не означает, что сервер выключен. Попробуйте обновить страницу.",
               List.of(List.of(BotPage.button("↻ Обновить", "server")), List.of(BotPage.button("← Главное меню", "home")))
            );
         }

         this.showPage(chatId, status);
      } else {
         BackendClient.Account account;
         try {
            account = this.backend.account(chatId);
         } catch (IOException unavailable) {
            String title = notice == null ? "RE:CREATED" : notice;
            this.showPage(chatId, new BotPage(
               title + "\n\nНе удалось загрузить аккаунт. Попробуйте ещё раз или откройте помощь.",
               List.of(
                  List.of(BotPage.button("↻ Повторить", "home")),
                  List.of(BotPage.button("📥 Скачать лаунчер", "launcher"), BotPage.button("🌍 Сервер", "server")),
                  List.of(BotPage.button("❓ Помощь", "help"))
               )
            ));
            return;
         }

         if (action.equals("home") || account == null || !account.active()) {
            String summary;
            try {
               summary = ServerPanel.summary(this.backend);
            } catch (IOException var16) {
               summary = "⚪ Статус сервера временно недоступен";
            }

            String welcome = BotPage.render("home", account, this.launcherUrl, this.macLauncherUrl).text();
            String text = (notice == null ? "" : notice + "\n\n") + welcome + "\n\n" + summary;
            this.showPage(chatId, new BotPage(text, List.of()), BotControls.keyboard(account, this.reports.admin(chatId)));
            return;
         }

         BotPage page;
         if (PlayerPanel.handles(action)) {
            try {
               page = PlayerPanel.page(this.backend, chatId, action, appUrl);
            } catch (IOException var19) {
               page = new BotPage(
                  action.startsWith("pref:")
                     ? "\ud83d\udd14 Настройки уведомлений\n\nНе удалось подтвердить сохранение. Изменение могло примениться. Обновите настройки и проверьте состояние."
                     : "Данные игрока временно недоступны\n\nПопробуйте обновить раздел позже.",
                  List.of(
                     List.of(BotPage.button("↻ Обновить", action.startsWith("pref:") ? "preferences" : action)),
                     List.of(BotPage.button("← Главное меню", "home"))
                  )
               );
            }
         } else if (action.equals("devices")) {
            try {
               JsonNode rows = this.backend.deviceRequest("/api/internal/devices/telegram/" + chatId, null);
               if (!rows.isArray() || rows.size() > 20) {
                  throw new IOException("Invalid device list");
               }

               List<List<Map<String, String>>> keyboard = new ArrayList<>();
               StringBuilder content = new StringBuilder(
                  "\ud83d\udcbb Мои устройства\n\nДоступ к вашему аккаунту. Отзывайте устройства, которыми больше не пользуетесь.\n\n"
               );

               for (JsonNode row : rows) {
                  String id = UUID.fromString(row.path("deviceId").asText()).toString();
                  String label = row.path("label").asText();
                  if (label.length() > 64) {
                     throw new IOException("Invalid label");
                  }

                  content.append(row.path("state").asText().equals("TRUSTED") ? "✅ " : "⏳ ")
                     .append(label)
                     .append(row.path("state").asText().equals("TRUSTED") ? " — доверенное\n" : " — ожидает подтверждения\n");
                  keyboard.add(List.of(Map.of("text", "Отозвать: " + label, "callback_data", "drop:" + id)));
               }

               if (rows.isEmpty()) {
                  content.append("Доверенных устройств пока нет. Войдите в лаунчер и откройте QR для подтверждения первого устройства.");
               }

               keyboard.add(List.of(BotPage.button("↻ Обновить", "devices"), BotPage.button("← Профиль", "account")));
               keyboard.add(List.of(BotPage.button("Главное меню", "home")));
               page = new BotPage(content.toString(), keyboard);
            } catch (IllegalArgumentException | IOException var18) {
               page = BotPage.notice("Список устройств временно недоступен. Попробуйте позже.");
            }
         } else {
            throw new IllegalArgumentException("Unknown account page");
         }
         this.showPage(chatId, page);
      }
   }

   private void showNotice(long chatId, String text) throws IOException, InterruptedException {
      this.showPage(chatId, BotPage.notice(text));
   }

   private void showPage(long chatId, BotPage page) throws IOException, InterruptedException {
      this.showPage(chatId, page, null);
   }

   private void showPage(long chatId, BotPage page, List<List<String>> controls) throws IOException, InterruptedException {
      Long id = this.menus.get(chatId);
      boolean controlsChanged = controls != null && !controls.equals(this.shownControls.get(chatId));
      if (id == null || this.freshMenus.containsKey(chatId) || controlsChanged || !this.telegram.editPage(chatId, id, page)) {
         long next = controls == null ? this.telegram.sendPage(chatId, page) : this.telegram.sendPageWithKeyboard(chatId, page, controls);
         this.menus.put(chatId, next);
         if (controls != null) {
            this.shownControls.put(chatId, controls);
         }

         this.freshMenus.remove(chatId);
         if (id != null && id != next) {
            try {
               this.telegram.clearKeyboard(chatId, id);
            } catch (IOException var12) {
            }
         }
      }
   }

   private void renderConfirmation(long chatId, long id, BotPage page) throws IOException, InterruptedException {
      if (id > 0L) {
         this.menus.putIfAbsent(chatId, id);
      }

      this.showPage(chatId, page);
   }

   private static void checkService(int status) throws IOException {
      if (status >= 500) {
         throw new IOException("Backend temporarily unavailable");
      } else if (status == 401 || status == 403) {
         throw new IOException("Backend service authentication failed");
      }
   }
}

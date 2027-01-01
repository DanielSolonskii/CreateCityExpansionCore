package dev.createserver.bot;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

public final class ReportAdminPanel {
   private final Set<Long> admins;
   private final BackendClient backend;
   private final TelegramClient telegram;

   public ReportAdminPanel(Set<Long> admins, BackendClient backend, TelegramClient telegram) {
      this.admins = Set.copyOf(admins);
      this.backend = backend;
      this.telegram = telegram;
   }

   public boolean admin(long id) {
      return this.admins.contains(id);
   }

   public static Set<Long> configured(Map<String, String> env) {
      String value = env.getOrDefault("REPORT_ADMIN_TELEGRAM_IDS", "");
      if (value.isBlank()) {
         return Set.of();
      } else {
         Set<Long> ids = new TreeSet<>();

         try {
            for (String id : value.split(",", -1)) {
               if (!id.trim().matches("[1-9][0-9]{0,18}")) {
                  throw new IllegalArgumentException();
               }

               ids.add(Long.parseLong(id.trim()));
            }

            if (ids.size() > 20) {
               throw new IllegalArgumentException();
            }
         } catch (RuntimeException var7) {
            throw new IllegalArgumentException("Invalid REPORT_ADMIN_TELEGRAM_IDS");
         }

         return Set.copyOf(ids);
      }
   }

   public BotPage page(long user, String data, String callbackId) throws IOException, InterruptedException {
      if (!this.admin(user)) {
         throw new IOException("Admin required");
      } else if (data.equals("admin:newsroom")) {
         JsonNode link = this.backend.deviceRequest("/api/internal/newsroom/link", Map.of("telegramUserId", user));
         String url = link.path("url").asText();

         try {
            URI parsed = URI.create(url);
            if (!"https".equals(parsed.getScheme())
               || !"api.recreated.ru".equals(parsed.getHost())
               || parsed.getRawUserInfo() != null
               || !"/newsroom/".equals(parsed.getPath())
               || parsed.getRawQuery() != null
               || parsed.getRawFragment() == null
               || !parsed.getRawFragment().matches("ticket=[A-Za-z0-9_-]{43}")) {
               throw new IllegalArgumentException();
            }
         } catch (IllegalArgumentException var13) {
            throw new IOException("Invalid newsroom link");
         }

         return new BotPage(
            "\ud83d\udcf0 Редакция RE:CREATED\n\nПишите новости в браузере: заголовок, текст, изображение, предпросмотр и выбор каналов. Черновики общие с ботом и лаунчером.\n\nСсылка одноразовая и действует 10 минут. Откройте её на своём компьютере и не пересылайте. Публикация требует отдельного подтверждения.",
            List.of(
               List.of(Map.of("text", "\ud83c\udf10 Открыть редактор новостей", "url", url)),
               List.of(Map.of("text", "Черновики и доставка", "callback_data", "broadcast:home")),
               List.of(ServerPanel.adminButton("← Администрирование", "home"))
            )
         );
      } else if (data.equals("admin:home")) {
         String count;
         try {
            JsonNode summary = this.backend.deviceRequest("/api/internal/reports/summary?telegramUserId=" + user, null);
            if (!summary.path("openReports").isIntegralNumber() || summary.path("openReports").asLong() < 0L) {
               throw new IOException("Invalid report count");
            }

            count = Long.toString(summary.path("openReports").asLong());
         } catch (IOException var14) {
            count = "временно недоступно";
         }

         String status;
         try {
            status = ServerPanel.summary(this.backend);
         } catch (IOException var12) {
            status = "⚪ Статус сервера временно недоступен";
         }

         return new BotPage(
            "\ud83d\udee0 Администрирование\n\n" + status + "\nОткрытых репортов: " + count,
            List.of(
               List.of(list("\ud83d\udea8 Репорты", 0)),
               List.of(Map.of("text", "\ud83d\udcca Аналитика игроков", "callback_data", "admin:telemetry:online")),
               List.of(ServerPanel.adminButton("\ud83d\udc65 Игроки", "players"), ServerPanel.adminButton("\ud83d\udcca Статистика", "stats")),
               List.of(Map.of("text", "\ud83d\udcf0 Редактор новостей", "callback_data", "admin:newsroom")),
               List.of(Map.of("text", "\ud83c\udd98 Обращения в поддержку", "callback_data", "support:admin")),
               List.of(ServerPanel.adminButton("↻ Обновить", "home"), BotPage.button("← Главное меню", "home"))
            )
         );
      } else if (data.startsWith("admin:telemetry:") || data.startsWith("admin:timeline:")) {
         return TelemetryPanel.page(this.backend, user, data);
      } else if (data.equals("admin:stats")) {
         return ServerPanel.page(this.backend, user);
      } else if (data.equals("admin:players")) {
         return ServerPanel.players(this.backend, user);
      } else {
         try {
            if (data.matches("admin:list:[0-9]{1,5}")) {
               int offset = Integer.parseInt(data.substring(11));
               if (offset > 10000) {
                  throw new IllegalArgumentException();
               } else {
                  JsonNode rows = this.backend.deviceRequest("/api/internal/reports?telegramUserId=" + user + "&offset=" + offset, null);
                  if (rows.isArray() && rows.size() <= 10) {
                     List<List<Map<String, String>>> keys = new ArrayList<>();

                     for (JsonNode row : rows) {
                        String id = uuid(row.path("id"));
                        keys.add(List.of(button(row.path("username").asText() + " · " + reportStatus(row), "report", id)));
                     }

                     if (offset > 0) {
                        keys.add(List.of(list("← Назад", Math.max(0, offset - 10))));
                     }

                     if (rows.size() == 10 && offset < 10000) {
                        keys.add(List.of(list("Далее →", offset + 10)));
                     }

                     keys.add(List.of(ServerPanel.adminButton("← Администрирование", "home")));
                     return new BotPage(
                        "\ud83d\udea8 Репорты\n\n" + (rows.isEmpty() ? "Открытых репортов нет." : "Выберите репорт · страница " + (offset / 10 + 1)), keys
                     );
                  } else {
                     throw new IOException("Invalid report list");
                  }
               }
            } else {
               String[] parts = data.split(":", 3);
               if (parts.length == 3 && parts[0].equals("admin")) {
                  String id = UUID.fromString(parts[2]).toString();
                  if (parts[1].equals("player")) {
                     JsonNode p = this.backend.deviceRequest("/api/internal/reports/" + id + "/player?telegramUserId=" + user, null);
                     return new BotPage(
                        "\ud83d\udc64 Игрок\n\nНик: "
                           + p.path("username").asText()
                           + "\nСтатус: "
                           + switch (p.path("status").asText()) {
                              case "ACTIVE" -> "Активен";
                              case "DISABLED" -> "Отключён";
                              case "PENDING_VERIFICATION" -> "Ждёт подтверждения";
                              default -> "Нет данных";
                           }
                           + "\nPlatform UUID: "
                           + uuid(p.path("platformUserId"))
                           + "\nMinecraft UUID: "
                           + uuid(p.path("minecraftUuid"))
                           + "\nTelegram: "
                           + (p.path("telegramBound").asBoolean() ? "привязан" : "не привязан"),
                        List.of(List.of(button("← Репорт", "report", id)))
                     );
                  } else {
                     JsonNode report;
                     if (Set.of("take", "close", "reject").contains(parts[1])) {
                        UUID command = UUID.nameUUIDFromBytes(("report-action-v1:" + callbackId).getBytes(StandardCharsets.UTF_8));
                        String requestedAction = parts[1];

                        String action = switch (requestedAction) {
                           case "take" -> "TAKE";
                           case "close" -> "CLOSE";
                           default -> "REJECT";
                        };
                        report = this.backend
                           .deviceRequest("/api/internal/reports/" + id + "/actions", Map.of("commandId", command, "telegramUserId", user, "action", action));
                     } else {
                        if (!parts[1].equals("report")) {
                           throw new IllegalArgumentException();
                        }

                        report = this.backend.deviceRequest("/api/internal/reports/" + id + "?telegramUserId=" + user, null);
                     }

                     return detail(report);
                  }
               } else {
                  throw new IllegalArgumentException();
               }
            }
         } catch (IllegalArgumentException var15) {
            return new BotPage("Кнопка устарела. Обновите список репортов.", List.of(List.of(list("↻ Репорты", 0))));
         }
      }
   }

   private static String reportStatus(JsonNode report) {
      return switch (report.path("status").asText()) {
         case "OPEN" -> "Открыт";
         case "IN_PROGRESS" -> "В работе";
         case "CLOSED" -> "Закрыт";
         case "REJECTED" -> "Отклонён";
         default -> "Статус недоступен";
      };
   }

   static BotPage detail(JsonNode r) throws IOException {
      String id = uuid(r.path("id"));
      String text = r.path("text").asText();
      if (text.length() > 1000) {
         throw new IOException("Invalid report");
      } else {
         ArrayList<List<Map<String, String>>> keys = new ArrayList<>();
         if (Set.of("OPEN", "IN_PROGRESS").contains(r.path("status").asText())) {
            if (r.path("status").asText().equals("OPEN")) {
               keys.add(List.of(button("Взять", "take", id)));
            }

            keys.add(List.of(button("Закрыть", "close", id), button("Отклонить", "reject", id)));
         }

         keys.add(List.of(button("Игрок", "player", id), list("← Репорты", 0)));
         String time;
         try {
            time = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm 'UTC+3'").withZone(ZoneOffset.ofHours(3))
               .format(Instant.parse(r.path("createdAt").asText()));
         } catch (DateTimeException invalid) {
            time = "Дата недоступна";
         }

         return new BotPage(
            "\ud83d\udea8 Репорт #"
               + id.substring(0, 8)
               + "\n\n"
               + r.path("username").asText()
               + " · "
               + reportStatus(r)
               + "\n"
               + time
               + "\n"
               + r.path("dimension").asText()
               + " · "
               + r.path("x").asText()
               + ", "
               + r.path("y").asText()
               + ", "
               + r.path("z").asText()
               + "\n\n"
               + text,
            keys
         );
      }
   }

   public void notifyPending() throws InterruptedException {
      for (long admin : this.admins) {
         try {
            JsonNode deliveries = this.backend.deviceRequest("/api/internal/reports/notifications/claim", Map.of("telegramUserId", admin));
            if (!deliveries.isArray() || deliveries.size() > 5) {
               throw new IOException("Invalid notifications");
            }

            for (JsonNode d : deliveries) {
               String id = uuid(d.path("reportId"));
               String token = uuid(d.path("leaseToken"));
               this.telegram.sendPage(admin, detail(d.path("report")));
               this.backend.deviceRequest("/api/internal/reports/notifications/" + id + "/ack", Map.of("telegramUserId", admin, "leaseToken", token));
            }
         } catch (RuntimeException | IOException var9) {
            System.err.println("Report notification deferred; retrying later.");
         }
      }
   }

   private static String uuid(JsonNode n) throws IOException {
      try {
         return UUID.fromString(n.asText()).toString();
      } catch (RuntimeException var2) {
         throw new IOException("Invalid report identity");
      }
   }

   private static Map<String, String> button(String text, String action, String id) {
      return Map.of("text", text, "callback_data", "admin:" + action + ":" + id);
   }

   private static Map<String, String> list(String text, int offset) {
      return Map.of("text", text, "callback_data", "admin:list:" + offset);
   }
}

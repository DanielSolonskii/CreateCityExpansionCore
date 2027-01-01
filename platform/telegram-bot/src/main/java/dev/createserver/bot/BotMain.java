package dev.createserver.bot;

import java.io.IOException;
import java.net.URI;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import tools.jackson.databind.JsonNode;

public final class BotMain {
   private BotMain() {
   }

   public static void main(String[] args) throws InterruptedException {
      Map<String, String> env = System.getenv();
      String token = required(env, "TELEGRAM_BOT_TOKEN");
      String username = required(env, "TELEGRAM_BOT_USERNAME");
      String secret = required(env, "BOT_BACKEND_SECRET");
      if (token.matches("[0-9]+:[A-Za-z0-9_-]+") && username.matches("[A-Za-z0-9_]{5,32}") && secret.length() >= 32) {
         URI backendUri = URI.create(env.getOrDefault("BACKEND_URL", "http://127.0.0.1:8080"));
         String launcher = launcherUrl(env);
         String macLauncher = downloadUrl(env, "LAUNCHER_MACOS_DOWNLOAD_URL");
         String appUrl = MiniAppMenu.url(env);
         requireSafeTransport(backendUri);
         ProxyConfiguration proxy = ProxyConfiguration.fromEnvironment(env);

         try {
            MiniAppMenu.configure(env, token, BotHttpClients.telegram(proxy));
         } catch (IOException var19) {
            System.err.println("Mini App menu setup deferred; existing bot remains available.");
         }

         TelegramClient telegram = new TelegramClient(token, BotHttpClients.telegram(proxy));
         BackendClient backend = new BackendClient(backendUri, secret, BotHttpClients.backend());
         Set<Long> admins = ReportAdminPanel.configured(env);
         BotHandler handler = new BotHandler(username, launcher, macLauncher, backend, telegram, admins, appUrl);
         long offset = 0L;
         ScheduledExecutorService broadcasts = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "broadcast-delivery");
            t.setDaemon(true);
            return t;
         });
         broadcasts.scheduleWithFixedDelay(() -> {
            try {
               handler.notifyBroadcasts();
               handler.notifySupport();
               CommunityBot.deliver(backend, telegram);
               MayorNotifications.deliver(backend, telegram, appUrl);
               CompanionNotifications.deliver(admins, backend, telegram);
               CompanionMediaCache.refresh(env.get("COMPANION_MEDIA_DIR"), backend, telegram);
            } catch (InterruptedException var6x) {
               Thread.currentThread().interrupt();
            } catch (RuntimeException var7x) {
               System.err.println("Broadcast worker deferred.");
            }
         }, 5L, 5L, TimeUnit.SECONDS);
         Runtime.getRuntime().addShutdownHook(new Thread(broadcasts::shutdownNow));
         System.out.println("Create Server Telegram bot started (long polling).");

         ReportTopicRuntime.start(handler);
         while (!Thread.currentThread().isInterrupted()) {
            try {
               offset = pollOnce(telegram, offset, update -> ReportTopicRuntime.handle(handler, update));
            } catch (RuntimeException | IOException failure) {
               int delay = pollDelay(failure);
               System.err.println("Telegram polling unavailable. Retrying in " + delay + " seconds.");
               TimeUnit.SECONDS.sleep(delay);
            }
         }
      } else {
         throw new IllegalArgumentException("Invalid bot configuration");
      }
   }

   @FunctionalInterface
   interface UpdateHandler {
      void handle(JsonNode update) throws IOException, InterruptedException;
   }

   static int pollDelay(Exception failure) {
      return failure instanceof TelegramClient.Rejected rejected && rejected.status() == 429
         ? rejected.retryAfter() : 3;
   }

   static long pollOnce(TelegramClient telegram, long offset, UpdateHandler handler) throws IOException, InterruptedException {
      JsonNode updates = telegram.updates(offset);
      if (!updates.isArray()) throw new IOException("Invalid Telegram update batch");
      for (JsonNode update : updates) {
         JsonNode id = update.path("update_id");
         if (!id.isIntegralNumber() || !id.canConvertToLong() || id.asLong() < offset || id.asLong() == Long.MAX_VALUE) {
            continue;
         }
         try {
            handler.handle(update);
         } catch (RuntimeException | IOException failure) {
            // A write may already have completed. Replaying this update can duplicate it or stall every chat.
            System.err.println("Telegram update failed. Skipping this update.");
         }
         offset = id.asLong() + 1L;
      }
      return offset;
   }

   private static String required(Map<String, String> env, String name) {
      String value = env.get(name);
      if (value != null && !value.isBlank()) {
         return value;
      } else {
         throw new IllegalArgumentException("Required environment variable: " + name);
      }
   }

   static String launcherUrl(Map<String, String> env) {
      return downloadUrl(env, env.containsKey("LAUNCHER_WINDOWS_DOWNLOAD_URL") ? "LAUNCHER_WINDOWS_DOWNLOAD_URL" : "LAUNCHER_DOWNLOAD_URL");
   }

   static String downloadUrl(Map<String, String> env, String key) {
      String value = env.get(key);
      if (value != null && !value.isBlank()) {
         try {
            URI uri = URI.create(value);
            if ("https".equals(uri.getScheme()) && uri.getHost() != null && uri.getRawUserInfo() == null && uri.getFragment() == null) {
               return value;
            } else {
               throw new IllegalArgumentException();
            }
         } catch (IllegalArgumentException var4) {
            throw new IllegalArgumentException("Invalid Launcher download URL: HTTPS without credentials required");
         }
      } else {
         return null;
      }
   }

   private static void requireSafeTransport(URI uri) {
      boolean local = "127.0.0.1".equals(uri.getHost()) || "localhost".equals(uri.getHost());
      if (!"https".equals(uri.getScheme()) && (!"http".equals(uri.getScheme()) || !local)) {
         throw new IllegalArgumentException("Backend URL must use HTTPS or loopback HTTP");
      }
   }
}

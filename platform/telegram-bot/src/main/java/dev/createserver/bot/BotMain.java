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

         while (!Thread.currentThread().isInterrupted()) {
            ReportTopicRuntime.start(handler);

            try {
               for (JsonNode update : telegram.updates(offset)) {
                  ReportTopicRuntime.handle(handler, update);
                  offset = update.path("update_id").asLong() + 1L;
               }
            } catch (RuntimeException | IOException var20) {
               System.err.println("Communication failed; retrying.");
               Thread.sleep(3000L);
            }
         }
      } else {
         throw new IllegalArgumentException("Invalid bot configuration");
      }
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

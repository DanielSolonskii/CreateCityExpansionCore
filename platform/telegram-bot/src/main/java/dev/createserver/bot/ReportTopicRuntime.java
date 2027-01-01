package dev.createserver.bot;
import java.io.IOException;
import java.net.URI;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import tools.jackson.databind.JsonNode;

final class ReportTopicRuntime {
    private static ReportTopic reports;
    static void start(BotHandler unused) {
        if (reports != null) return;
        var env = System.getenv();
        var backend = new BackendClient(URI.create(env.getOrDefault("BACKEND_URL", "http://127.0.0.1:8080")),
            env.get("BOT_BACKEND_SECRET"), BotHttpClients.backend());
        var telegram = new TopicTelegram(env.get("TELEGRAM_BOT_TOKEN"),
            BotHttpClients.telegram(ProxyConfiguration.fromEnvironment(env)));
        reports = new ReportTopic(env.get("TELEGRAM_BOT_USERNAME"), backend, telegram, ReportAdminPanel.configured(env));
        var worker = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "report-topic-delivery");
            thread.setDaemon(true);
            return thread;
        });
        worker.scheduleWithFixedDelay(() -> {
            try { reports.deliver(); }
            catch (InterruptedException stopped) { Thread.currentThread().interrupt(); }
        }, 0, 4, TimeUnit.SECONDS);
        Runtime.getRuntime().addShutdownHook(new Thread(worker::shutdownNow));
    }
    static void handle(BotHandler handler, JsonNode update) throws IOException, InterruptedException {
        if (!reports.handle(handler, update)) handler.handle(update);
    }
}

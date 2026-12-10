package dev.createserver.bot;

import java.io.IOException;
import java.util.Map;
import java.util.regex.Pattern;

final class PasswordResetTelegram {
    private PasswordResetTelegram() {}

    static String notice(String text, String botUsername, long userId, BackendClient backend) throws InterruptedException {
        if (!text.matches("(?i)/start(?:@" + Pattern.quote(botUsername) + ")?\\s+pw_[A-Za-z0-9_-]{43}")) return null;
        String token = text.split("\\s+", 2)[1].substring(3);
        try {
            var proof = backend.deviceRequest("/api/internal/telegram/password-reset/code",
                    Map.of("token", token, "telegramUserId", userId));
            String login = proof.path("username").asText();
            String code = proof.path("code").asText();
            if (!login.matches("[a-z][a-z0-9_]{2,31}") || !code.matches("[0-9A-F]{5}-[0-9A-F]{5}")) {
                throw new IOException("Invalid password reset response");
            }
            return "🔐 Восстановление пароля RE:CREATED\n\nАккаунт: " + login + "\nКод: " + code
                    + "\n\nВведите код в окне восстановления лаунчера, если сами открыли запрос. Никому не пересылайте код.";
        } catch (IOException exception) {
            return "Запрос истёк или относится к другому аккаунту. Откройте свежую ссылку в лаунчере и используйте привязанный Telegram.";
        }
    }
}

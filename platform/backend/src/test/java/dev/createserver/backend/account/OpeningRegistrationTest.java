package dev.createserver.backend.account;

import dev.createserver.backend.identity.*;
import java.time.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.*;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:opening;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "platform.accounts.telegram-bot-username=create_test_bot",
        "platform.accounts.bot-backend-secret=test-only-service-secret-at-least-32-characters"
})
@Transactional
class OpeningRegistrationTest {
    @Autowired ApplicationContext context;
    private AccountService at(Instant time) {
        return new AccountService(context.getBean(PlatformUserRepository.class),context.getBean(AccountCredentialsRepository.class),
            context.getBean(TelegramIdentityRepository.class),context.getBean(RegistrationSessionRepository.class),
            context.getBean(PasswordEncoder.class),context.getBean(AccountSettings.class),Clock.fixed(time,ZoneOffset.UTC),
            context.getBean(RateLimits.class));
    }
    @Test void publicRegistrationAlwaysRequiresTelegram() {
        var service = at(Instant.parse("2025-01-01T00:00:00Z"));
        var started = service.register("OpeningPlayer", "test-password-long");
        assertThat(service.status(started.registrationId(), started.pollingToken()).state())
                .isEqualTo(RegistrationSession.State.PENDING);
        assertThatThrownBy(() -> service.login("OpeningPlayer", "test-password-long"))
                .isInstanceOf(AccountFailure.class).hasMessage("INVALID_LOGIN");
    }
}

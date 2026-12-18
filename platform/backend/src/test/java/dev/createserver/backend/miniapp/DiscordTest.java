package dev.createserver.backend.miniapp;

import dev.createserver.backend.account.AccountFailure;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "MINI_APP_BOT_TOKEN=test-only-miniapp-key","GAME_SERVER_ID=mini-test",
    "CCEC_BACKEND_SECRET=test-only-game-service-independent-secret-32",
    "DISCORD_SYNC_SECRET=" + DiscordTest.KEY,
    "spring.datasource.url=jdbc:h2:mem:discord;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa","spring.datasource.password=","spring.datasource.driver-class-name=org.h2.Driver"})
class DiscordTest extends MiniAppContract {
    static final String KEY = "discord-test-key-12345678901234567890";
    @Autowired DiscordController discord;
    @Autowired CompanionService companion;

    @Test void linkAndRevoke() {
        String id = "123456789012345678";
        var expired = new DiscordController.Claim(id, discord.issue(telegram).code());
        db.update("UPDATE discord_link SET expires_at=0 WHERE platform_user_id=?", owner);
        assertThatThrownBy(() -> discord.claim(KEY, expired)).isInstanceOf(AccountFailure.class);
        var claim = new DiscordController.Claim(id, discord.issue(telegram).code());
        assertThatThrownBy(() -> discord.claim("bad", claim)).isInstanceOf(AccountFailure.class);
        discord.claim(KEY, claim);
        assertThatThrownBy(() -> discord.claim(KEY, claim)).isInstanceOf(AccountFailure.class);
        assertThat(discord.status(telegram).discordId()).isEqualTo(id);
        assertThat(discord.roster(KEY).current()).isFalse();
        var city = new CompanionService.City(UUID.randomUUID(),"Город",1,1,1,
            List.of(new CompanionService.Member(mc,"OWNER")));
        companion.receive(new CompanionService.Snapshot("mini-test",boot,Instant.now(),List.of(city),List.of()));
        assertThat(discord.roster(KEY).cities().getFirst().residents())
            .containsExactly(new DiscordController.Resident(id,true));
        discord.unlink(telegram);
        assertThat(discord.roster(KEY).cities().getFirst().residents()).isEmpty();
    }
}

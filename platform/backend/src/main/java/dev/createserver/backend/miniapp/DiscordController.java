package dev.createserver.backend.miniapp;

import dev.createserver.backend.account.AccountFailure;
import dev.createserver.backend.account.Secrets;
import java.time.Clock;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
public class DiscordController {
    private final JdbcTemplate db;
    private final CompanionService companion;
    private final Clock clock;
    private final String secret;

    public DiscordController(JdbcTemplate db, CompanionService companion, Clock clock,
                             @Value("${DISCORD_SYNC_SECRET:}") String secret) {
        this.db = db;
        this.companion = companion;
        this.clock = clock;
        this.secret = secret;
    }

    public record Link(boolean enabled, String discordId, String code) {}
    public record Claim(String discordId, String code) {
        @Override public String toString() { return "Claim[redacted]"; }
    }
    public record Resident(String discordId, boolean owner) {}
    public record City(UUID id, String name, List<Resident> residents) {}
    public record Roster(boolean current, List<City> cities) {}

    private UUID lock(long actor) {
        UUID id = companion.owner(actor);
        return db.queryForObject("SELECT id FROM platform_user WHERE id=? FOR UPDATE", UUID.class, id);
    }

    @PostMapping("/api/mini-app/discord/status")
    public Link status(@RequestAttribute(MiniAppGuard.ACTOR) long actor) {
        var ids = db.query("SELECT discord_id FROM discord_link WHERE platform_user_id=? AND discord_id IS NOT NULL",
            (r,i) -> r.getString(1), companion.owner(actor));
        return new Link(secret.length() >= 32, ids.isEmpty() ? null : ids.getFirst(), null);
    }

    @Transactional
    @PostMapping("/api/mini-app/discord/code")
    public Link issue(@RequestAttribute(MiniAppGuard.ACTOR) long actor) {
        UUID id = lock(actor);
        String code = Secrets.code();
        String hash = Secrets.keyedHash("discord", Secrets.normalizeCode(code), secret);
        db.update("DELETE FROM discord_link WHERE platform_user_id=? AND discord_id IS NULL", id);
        try {
            db.update("INSERT INTO discord_link(platform_user_id,code_hash,expires_at) VALUES(?,?,?)",
                id, hash, clock.millis() + 300_000);
        } catch (DuplicateKeyException e) {
            throw new AccountFailure(409, "DISCORD_ALREADY_LINKED");
        }
        return new Link(true, null, code);
    }

    @Transactional
    @PostMapping("/api/mini-app/discord/unlink")
    public Link unlink(@RequestAttribute(MiniAppGuard.ACTOR) long actor) {
        db.update("DELETE FROM discord_link WHERE platform_user_id=?", lock(actor));
        return new Link(secret.length() >= 32, null, null);
    }

    private void authorize(String token) {
        if (secret.length() < 32 || !Secrets.equal(secret, token))
            throw new AccountFailure(401, "UNAUTHORIZED");
    }

    @Transactional
    @PostMapping("/api/discord-bot/claim")
    public Map<String,Boolean> claim(@RequestHeader("X-Discord-Secret") String token, @RequestBody Claim claim) {
        authorize(token);
        String code = Secrets.normalizeCode(claim.code());
        if (code == null || claim.discordId() == null || !claim.discordId().matches("[1-9][0-9]{16,19}"))
            throw new AccountFailure(400, "INVALID_DISCORD_CODE");
        try {
            int count = db.update("""
                UPDATE discord_link SET discord_id=?, code_hash=NULL, expires_at=NULL
                WHERE code_hash=? AND expires_at>? AND discord_id IS NULL
                AND platform_user_id IN (SELECT id FROM platform_user WHERE status='ACTIVE')
                """, claim.discordId(), Secrets.keyedHash("discord", code, secret), clock.millis());
            if (count != 1) throw new AccountFailure(400, "INVALID_DISCORD_CODE");
        } catch (DuplicateKeyException e) {
            throw new AccountFailure(409, "DISCORD_ALREADY_LINKED");
        }
        return Map.of("linked", true);
    }

    @Transactional(readOnly=true)
    @PostMapping("/api/discord-bot/roster")
    public Roster roster(@RequestHeader("X-Discord-Secret") String token) {
        authorize(token);
        // worldProfile only evaluates snapshot freshness for a non-null player.
        var world = companion.worldProfile(new UUID(0, 0));
        if (!"CURRENT".equals(world.cityState())) return new Roster(false, List.of());
        Map<UUID,String> links = new HashMap<>();
        db.query("""
            SELECT m.minecraft_uuid, d.discord_id FROM discord_link d
            JOIN platform_user u ON u.id=d.platform_user_id
            JOIN minecraft_identity m ON m.platform_user_id=u.id
            WHERE u.status='ACTIVE' AND d.discord_id IS NOT NULL
            """, r -> { links.put(r.getObject(1, UUID.class), r.getString(2)); });
        return new Roster(true, world.snapshot().cities().stream().map(c ->
            new City(c.id(), c.name(), c.members().stream()
                .filter(m -> links.containsKey(m.minecraftUuid()))
                .map(m -> new Resident(links.get(m.minecraftUuid()), "OWNER".equals(m.role())))
                .toList())).toList());
    }
}

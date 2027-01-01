package dev.createserver.backend.miniapp;

import com.fasterxml.jackson.annotation.JsonInclude;
import dev.createserver.backend.account.AccountFailure;
import dev.createserver.backend.account.DeviceService;
import java.time.Clock;
import java.util.*;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** Public cards contain city data only. Applications and recruitment changes require a trusted device. */
@RestController
public class CityRecruitmentController {
    private static final String DIRECTORY = "/api/auth/devices/{id}/cities";
    public record Card(UUID id, String name, int level, int residents, Integer colorRgb,
                       String specialty, long expiresAt) {}
    public record Membership(UUID id, String name, int level, int residents, Integer colorRgb, String role,
                             @JsonInclude(JsonInclude.Include.NON_NULL) String specialty,
                             @JsonInclude(JsonInclude.Include.NON_NULL) Long expiresAt) {}
    public record Listings(boolean current, List<Card> cities) {}
    public record Directory(boolean current, List<Card> cities, List<Membership> mine,
                            List<UUID> applied, UUID starterCity, boolean hasCharacter) {}
    private record Player(long telegram, UUID character, UUID starterCity) {}

    private final DeviceService devices;
    private final JdbcTemplate db;
    private final CompanionService companion;
    private final MayorService mayor;
    private final Clock clock;

    public CityRecruitmentController(DeviceService devices, JdbcTemplate db, CompanionService companion,
                                     MayorService mayor, Clock clock) {
        this.devices = devices;
        this.db = db;
        this.companion = companion;
        this.mayor = mayor;
        this.clock = clock;
    }

    @ExceptionHandler(AccountFailure.class)
    public ResponseEntity<Map<String,String>> failure(AccountFailure error) {
        return ResponseEntity.status(error.status()).cacheControl(CacheControl.noStore())
                .body(Map.of("code", error.getMessage()));
    }

    private Player player(UUID device, String auth) {
        UUID owner = devices.authenticate(device, auth.startsWith("Bearer ") ? auth.substring(7) : "").platformUserId();
        return db.queryForObject("""
                SELECT t.telegram_user_id,m.minecraft_uuid,u.starter_city FROM platform_user u
                JOIN telegram_identity t ON t.platform_user_id=u.id
                LEFT JOIN minecraft_identity m ON m.platform_user_id=u.id WHERE u.id=?
                """, (r,i) -> new Player(r.getLong(1), r.getObject(2, UUID.class), r.getObject(3, UUID.class)), owner);
    }

    private Listings listings(UUID character, List<Membership> mine) {
        var world = companion.cityDirectory();
        if (!"CURRENT".equals(world.cityState())) return new Listings(false, List.of());
        var cards = new ArrayList<Card>();
        long now = clock.millis();
        for (var city : world.snapshot().cities()) {
            var opening = city.opening(now, world.snapshot().observedAt());
            if (opening == null && character == null) continue;
            int residents = 0;
            String role = null;
            for (var member : city.members()) {
                if ("OPERATOR_MANAGER".equals(member.role())) continue;
                residents++;
                if (member.minecraftUuid().equals(character)) role = member.role();
            }
            if (opening != null) {
                cards.add(new Card(city.id(), city.name(), city.level(), residents, city.colorRgb(),
                        opening.specialty(), opening.expiresAt()));
            }
            if (role != null && city.displayableName()) {
                mine.add(new Membership(city.id(), city.name(), city.level(), residents, city.colorRgb(), role,
                        opening == null ? null : opening.specialty(), opening == null ? null : opening.expiresAt()));
            }
        }
        cards.sort(Comparator.comparing(Card::name, String.CASE_INSENSITIVE_ORDER).thenComparing(Card::id));
        return new Listings(true, cards);
    }

    @GetMapping("/api/website/cities")
    public Listings website() {
        return listings(null, List.of());
    }

    @GetMapping(DIRECTORY)
    @Transactional
    public Directory directory(@PathVariable UUID id, @RequestHeader(value="Authorization", defaultValue="") String auth) {
        var player = player(id, auth);
        var mine = new ArrayList<Membership>();
        var publicCards = listings(player.character(), mine);
        List<UUID> applied = publicCards.current() && player.character() != null
                ? mayor.applied(player.character()) : List.of();
        return new Directory(publicCards.current(), publicCards.cities(), mine, applied, player.starterCity(),
                player.character() != null);
    }

    private static String field(Map<String,Object> body, String key) {
        if (body == null || body.size() != 1 || !(body.get(key) instanceof String value)) throw MayorActions.invalid();
        return value;
    }

    @PostMapping(DIRECTORY + "/{city}/apply")
    @Transactional
    public Map<String,String> apply(@PathVariable UUID id, @PathVariable UUID city,
            @RequestHeader(value="Authorization", defaultValue="") String auth, @RequestBody Map<String,Object> body) {
        var actor = player(id, auth);
        mayor.applyToOpening(actor.telegram(), city, field(body, "text"));
        return Map.of("status", "OK");
    }

    @PostMapping(DIRECTORY + "/{city}/recruit")
    @Transactional
    public Map<String,String> recruit(@PathVariable UUID id, @PathVariable UUID city,
            @RequestHeader(value="Authorization", defaultValue="") String auth, @RequestBody Map<String,Object> body) {
        var actor = player(id, auth);
        mayor.recruit(actor.telegram(), city, field(body, "specialty"));
        return Map.of("status", "PENDING");
    }
}

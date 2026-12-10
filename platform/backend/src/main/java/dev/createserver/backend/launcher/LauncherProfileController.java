package dev.createserver.backend.launcher;
import dev.createserver.backend.account.*;
import dev.createserver.backend.miniapp.CompanionService;
import java.time.*;import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
/** Device-owner projection. Never accepts a target player or exposes social/private data. */
@RestController public class LauncherProfileController {
    public record Profile(UUID minecraftUuid,String username,Instant registeredAt,String city,String role,String cityState,Instant cityObservedAt,Long playTicks,Instant statsObservedAt,String skinUrl,String about,Instant profileObservedAt,
        List<Membership> cities, String onlineState, Instant onlineObservedAt, UUID platformUserId, Instant nextRenameAt, LauncherSkinController.Skin customSkin, List<String> achievements) {}
    public record Membership(String name, String role, int level, int plots, long blocks, int residents, Integer colorRgb) {}
    private record CommunityProfile(String about, Instant observedAt, Long playTicks, Instant statsObservedAt, String skinUrl) {}
    private final DeviceService devices;
    private final JdbcTemplate db;
    private final CompanionService companion;
    public LauncherProfileController(DeviceService devices, JdbcTemplate db, CompanionService companion) {
        this.devices = devices;
        this.db = db;
        this.companion = companion;
    }
    @ExceptionHandler(AccountFailure.class)
    public ResponseEntity<Map<String,String>> denied(AccountFailure failure){return ResponseEntity.status(failure.status()).cacheControl(CacheControl.noStore()).body(Map.of("code",failure.getMessage()));}
    @GetMapping("/api/auth/devices/{id}/profile") @Transactional
    public ResponseEntity<Profile> profile(@PathVariable UUID id,@RequestHeader(value="Authorization",defaultValue="")String auth){
        var account=devices.authenticate(id,auth.startsWith("Bearer ")?auth.substring(7):"");UUID owner=account.platformUserId();
        var identities=db.query("SELECT minecraft_uuid,current_name,next_rename_at FROM minecraft_identity WHERE platform_user_id=?",(r,i)->new Object[]{r.getObject(1,UUID.class),r.getString(2),r.getTimestamp(3)},owner);
        UUID mc=identities.isEmpty()?null:(UUID)identities.getFirst()[0];String username=identities.isEmpty()?account.username():(String)identities.getFirst()[1];
        Instant registered=db.queryForObject("SELECT created_at FROM platform_user WHERE id=?",(r,i)->r.getTimestamp(1).toInstant(),owner);
        var nextRename = identities.isEmpty() ? null : (java.sql.Timestamp) identities.getFirst()[2];
        var world = companion.worldProfile(mc);
        var snapshot = world.snapshot();
        var cities = new ArrayList<Membership>();
        if (mc != null && snapshot != null) {
            for (var city : snapshot.cities()) {
                for (var member : city.members()) {
                    if (mc.equals(member.minecraftUuid())) {
                        cities.add(new Membership(city.name(), member.role(), city.level(), city.plots(),
                                city.blocks(), city.members().size(), city.colorRgb()));
                        break;
                    }
                }
            }
        }
        // Keep the legacy single-city selection for older launchers.
        var primary = cities.isEmpty() ? null : cities.getLast();
        var rows = mc == null ? List.<CommunityProfile>of() : db.query("""
                SELECT about, observed_at, play_ticks, stats_observed_at, skin_url
                FROM companion_profile WHERE minecraft_uuid=?
                """, (r, i) -> new CommunityProfile(r.getString(1), r.getTimestamp(2).toInstant(),
                r.getObject(3, Long.class), r.getTimestamp(4) == null ? null : r.getTimestamp(4).toInstant(),
                r.getString(5)), mc);
        var row = rows.isEmpty() ? new CommunityProfile(null, null, null, null, null) : rows.getFirst();
        String skin = row.skinUrl();
        if (skin != null && !skin.matches("https://textures\\.minecraft\\.net/texture/[0-9a-f]{32,64}")) skin = null;
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Profile(mc, username, registered,
                primary == null ? "" : primary.name(), primary == null ? "" : primary.role(),
                world.cityState(), snapshot == null ? null : snapshot.observedAt(), row.playTicks(),
                row.statsObservedAt(), skin, row.about(), row.observedAt(), List.copyOf(cities),
                world.onlineState(), world.onlineObservedAt(), owner, nextRename == null ? null : nextRename.toInstant(),
                LauncherSkinController.find(db, mc), ProfileAchievements.forRegistration(registered)));
    }
}

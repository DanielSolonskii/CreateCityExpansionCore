package dev.createserver.backend.launcher;

import dev.createserver.backend.account.*;
import dev.createserver.backend.bridge.BridgeService;
import dev.createserver.backend.game.GameSettings;
import dev.createserver.backend.miniapp.CompanionService;
import java.util.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;

@RestController
public class OnlinePlayersController {
    public record Town(String name, Integer colorRgb, String role, int level, int residents) {}
    public record Player(UUID id, String name, List<Town> cities) {}
    public record Directory(String state, List<Player> players, String skinUrl, LauncherSkinController.Skin customSkin, List<String> achievements) {}

    private final DeviceService devices;
    private final JdbcTemplate db;
    private final BridgeService bridge;
    private final GameSettings game;
    private final CompanionService companion;

    public OnlinePlayersController(DeviceService devices, JdbcTemplate db, BridgeService bridge,
                                   GameSettings game, CompanionService companion) {
        this.devices = devices;
        this.db = db;
        this.bridge = bridge;
        this.game = game;
        this.companion = companion;
    }

    @ExceptionHandler(AccountFailure.class)
    public ResponseEntity<Void> denied(AccountFailure failure) {
        return ResponseEntity.status(failure.status()).cacheControl(CacheControl.noStore()).build();
    }

    @GetMapping({"/api/auth/devices/{id}/players/profile", "/api/auth/devices/{id}/players/{target}/profile"})
    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public ResponseEntity<Directory> players(@PathVariable UUID id, @PathVariable(required=false) UUID target,
            @RequestHeader(value="Authorization", defaultValue="") String auth) {
        devices.authenticate(id, auth.startsWith("Bearer ") ? auth.substring(7) : "");
        var state = bridge.status().state();
        var response = ResponseEntity.ok().cacheControl(CacheControl.noStore());
        if (!"ONLINE".equals(state)) return response.body(new Directory(state, List.of(), null, null, List.of()));
        var raw = db.queryForObject("""
            SELECT players FROM server_bridge_boot WHERE server_id=?
            ORDER BY started_at DESC, boot_id DESC LIMIT 1
            """, String.class, game.serverId());
        var ids = Arrays.stream(raw.split(",")).filter(s -> !s.isBlank()).map(UUID::fromString)
                .filter(uuid -> target == null || target.equals(uuid)).toList();
        if (ids.isEmpty()) return response.body(new Directory(state, List.of(), null, null, List.of()));

        var world = companion.worldProfile(ids.getFirst());
        Map<UUID,List<Town>> towns = new HashMap<>();
        if ("CURRENT".equals(world.cityState())) {
            for (var city : world.snapshot().cities()) {
                for (var member : city.members()) {
                    towns.computeIfAbsent(member.minecraftUuid(), ignored -> new ArrayList<>())
                         .add(new Town(city.name(), city.colorRgb(), member.role(), city.level(), city.members().size()));
                }
            }
        }
        var placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
        var players = db.query("SELECT minecraft_uuid,current_name FROM minecraft_identity WHERE minecraft_uuid IN ("
                + placeholders + ") ORDER BY LOWER(current_name)", (r,i) -> {
            var uuid = r.getObject(1, UUID.class);
            return new Player(uuid, r.getString(2), towns.getOrDefault(uuid, List.of()));
        }, ids.toArray());
        String skin = null;
        if (target != null && !players.isEmpty()) {
            skin = db.query("SELECT skin_url FROM companion_profile WHERE minecraft_uuid=?",
                    (r,i) -> r.getString(1), target).stream().filter(Objects::nonNull)
                    .filter(url -> url.matches("https://textures\\.minecraft\\.net/texture/[a-fA-F0-9]{64}"))
                    .findFirst().orElse(null);
        }
        return response.body(new Directory(state, players, skin,
                players.isEmpty() ? null : LauncherSkinController.find(db, target),
                target == null || players.isEmpty() ? List.of() : ProfileAchievements.forCharacter(db, target)));
    }
}

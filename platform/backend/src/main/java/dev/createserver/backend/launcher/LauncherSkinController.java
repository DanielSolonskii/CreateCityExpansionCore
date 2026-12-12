package dev.createserver.backend.launcher;

import dev.createserver.backend.account.AccountFailure;
import dev.createserver.backend.account.DeviceService;
import dev.createserver.backend.game.GameSettings;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.*;
import javax.imageio.ImageIO;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class LauncherSkinController {
    public record Skin(String png, boolean slim) {}
    public record Change(UUID owner, UUID character, String pixels, boolean slim, boolean reset) {}
    public record Lookup(String serverId, UUID character) {}
    private final DeviceService devices;
    private final JdbcTemplate db;
    private final GameSettings game;

    public LauncherSkinController(DeviceService devices, JdbcTemplate db, GameSettings game) {
        this.devices = devices;
        this.db = db;
        this.game = game;
    }

    static Skin find(JdbcTemplate db, UUID character) {
        if (character == null) return null;
        return db.query("SELECT png, slim FROM launcher_skin WHERE minecraft_uuid=?",
            (r,i) -> new Skin(r.getString(1),r.getBoolean(2)),character).stream().findFirst().orElse(null);
    }

    @ExceptionHandler(AccountFailure.class)
    public ResponseEntity<Void> denied(AccountFailure failure) {
        return ResponseEntity.status(failure.status()).cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/api/auth/devices/{id}/skin")
    @Transactional
    public ResponseEntity<Void> change(@PathVariable UUID id,
            @RequestHeader(value="Authorization",defaultValue="") String auth, @RequestBody Change body) throws IOException {
        var owner = devices.authenticate(id,auth.startsWith("Bearer ") ? auth.substring(7) : "").platformUserId();
        if (!owner.equals(body.owner()) || body.character()==null) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var ids = db.query("SELECT minecraft_uuid FROM minecraft_identity WHERE platform_user_id=? FOR UPDATE",
                (r,i) -> r.getObject(1,UUID.class),owner);
        if (!ids.contains(body.character())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if (body.reset() && body.pixels()!=null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        String png = body.reset() ? null : encode(body.pixels());
        db.update("DELETE FROM launcher_skin WHERE minecraft_uuid=?",body.character());
        if (png!=null) db.update("INSERT INTO launcher_skin(minecraft_uuid,png,slim) VALUES(?,?,?)",
                body.character(),png,body.slim());
        return ResponseEntity.noContent().build();
    }

    // Only fixed-size RGBA crosses the trust boundary. No file metadata or image decoder on the server.
    static String encode(String pixels) throws IOException {
        if (pixels==null || pixels.length()!=21848) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        byte[] raw;
        try { raw=Base64.getDecoder().decode(pixels); }
        catch (IllegalArgumentException ex) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST); }
        if (raw.length!=64*64*4) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var image=new BufferedImage(64,64,BufferedImage.TYPE_INT_ARGB);
        boolean visible=false;
        for (int i=0;i<raw.length;i+=4) {
            int x=i/4%64, y=i/256;
            int alpha=raw[i+3]&255;
            boolean base=y<16 && x<32 || y>=16 && y<32 || y>=48 && x>=16 && x<48;
            if (base && alpha>0) visible=true;
            image.setRGB(x,y,((base?255:alpha)<<24) | ((raw[i]&255)<<16) | ((raw[i+1]&255)<<8) | (raw[i+2]&255));
        }
        if (!visible) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var out=new ByteArrayOutputStream();
        ImageIO.write(image,"png",out);
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }

    @PostMapping("/api/internal/game/launcher-skin")
    public Map<String,Skin> lookup(@RequestBody Lookup request) {
        if (!game.serverId().equals(request.serverId())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var skin=find(db,request.character());
        return skin==null ? Map.of() : Map.of("skin",skin);
    }
}

package dev.createserver.backend.miniapp;

import dev.createserver.backend.account.AccountFailure;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@RestController
@RequestMapping("/api/mini-app/city-map/{id}")
public class InteractiveAtlasController {
    private final CityMapController maps;
    private final JsonMapper json;
    private final JdbcTemplate db;
    private final Path directory, liveFile;
    public InteractiveAtlasController(CityMapController maps, JsonMapper json, JdbcTemplate db,
        @Value("${platform.map-dir:/var/lib/recreated-city-maps}") Path directory,
        @Value("${platform.live-map:/opt/create-server/minecraft/cabinet-atlas-live.json}") Path liveFile){
        this.maps=maps;this.json=json;this.db=db;this.directory=directory;this.liveFile=liveFile;
    }
    private static String hash(String dim){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(dim.getBytes(StandardCharsets.UTF_8)));}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private static AccountFailure unavailable(){return new AccountFailure(503,"CITY_MAP_UNAVAILABLE");}
    @GetMapping("/view")
    public Object view(@RequestAttribute(MiniAppGuard.ACTOR) long actor,@PathVariable UUID id,
        @RequestParam int x,@RequestParam int z,@RequestParam int radius) throws IOException {
        String dim=maps.map(actor,id).path("dimension").asText();
        if(Math.abs((long)x)>30000000 || Math.abs((long)z)>30000000 || radius<16 || radius>8192)throw new AccountFailure(400,"INVALID_VIEW");
        Path root=directory.resolve("atlas-"+hash(dim)).resolve("current").toRealPath();
        int level=radius<=512?0:radius<=2048?1:2;
        int tileSpan=256<<(2*level);
        var tiles=new ArrayList<Object>();
        for(int i=Math.floorDiv(x-radius,tileSpan);i<=Math.floorDiv(x+radius,tileSpan);i++)
            for(int j=Math.floorDiv(z-radius,tileSpan);j<=Math.floorDiv(z+radius,tileSpan);j++){
                var file=root.resolve(level+"_"+i+"_"+j+".png");
                if(Files.isRegularFile(file))tiles.add(Map.of("x",i*tileSpan,"z",j*tileSpan,"span",tileSpan,"png",Base64.getEncoder().encodeToString(Files.readAllBytes(file))));
            }
        var cities=new ArrayList<JsonNode>();json.readTree(Files.readAllBytes(root.resolve("cities.json"))).forEach(cities::add);
        cities.sort(Comparator.comparingInt((JsonNode c)->id.toString().equals(c.path("id").asText())?0:1)
            .thenComparingDouble(c->Math.hypot(c.path("x").asDouble()-x,c.path("z").asDouble()-z)));
        var visible=new ArrayList<Object>();int peers=0;
        for(var c:cities){
            int px=c.path("x").asInt(),pz=c.path("z").asInt();
            boolean inRange=id.toString().equals(c.path("id").asText())||Math.max(Math.abs(px-x),Math.abs(pz-z))<=Math.max(128,radius);
            for(var plot:c.path("plots")){
                long ax=plot.get(0).asLong()*50,az=plot.get(1).asLong()*50;int r=Math.max(128,radius);
                if(ax<=x+r&&ax+49>=x-r&&az<=z+r&&az+49>=z-r){inRange=true;break;}
            }
            visible.add(Map.of("id",c.path("id"),"name",c.path("name"),"color",c.path("color"),"x",px,"z",pz,
                "plots",inRange&&peers++<16?c.path("plots"):List.of()));
        }
        return Map.of("tiles",tiles,"cities",visible);
    }
    @GetMapping("/live")
    public Object live(@RequestAttribute(MiniAppGuard.ACTOR) long actor,@PathVariable UUID id) throws IOException {
        String dim=maps.map(actor,id).path("dimension").asText();
        var ids=db.query("SELECT m.minecraft_uuid FROM telegram_identity t JOIN minecraft_identity m USING(platform_user_id) WHERE t.telegram_user_id=?",
            (rs,n)->rs.getObject(1,UUID.class),actor);
        if(ids.size()!=1)throw new AccountFailure(404,"CITY_MAP_NOT_FOUND");
        if(!Files.isRegularFile(liveFile))throw unavailable();
        var data=json.readTree(Files.readAllBytes(liveFile));long ts=data.path("time").asLong();
        if(Math.abs(Instant.now().toEpochMilli()-ts)>8000)throw unavailable();
        var marks=new ArrayList<JsonNode>();var rails=new ArrayList<JsonNode>();
        for(var m:data.path("viewers").path(ids.getFirst().toString()))if(dim.equals(m.path("dim").asText()))marks.add(m);
        for(var r:data.path("rails"))if(dim.equals(r.path("dim").asText()))rails.add(r);
        return Map.of("time",ts,"markers",marks,"rails",rails);
    }
}

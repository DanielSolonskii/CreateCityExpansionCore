package ru.recreated.companion;

import com.example.examplemod.auth.PlayerNames;
import com.example.examplemod.city.CityGazette;
import com.example.examplemod.city.CityManager;
import com.example.examplemod.community.CityRecruitment;
import com.example.examplemod.profile.ProfileSavedData;
import com.example.examplemod.auth.AuthenticationServerConfig;
import com.google.gson.Gson;
import com.google.gson.JsonParser;
import net.minecraft.stats.Stats;
import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import net.neoforged.fml.common.*;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Read-only bounded captures on the game thread; JSON and HTTP only on worker. */
@Mod("recreated_companion_bridge")
@EventBusSubscriber(modid="recreated_companion_bridge")
public final class CompanionBridge {
    private static final Pattern GAZETTE_ID = Pattern.compile("(?i)[0-9a-f]{8}(?:-?[0-9a-f]{4}){3}-?[0-9a-f]{12}|^cs[a-z0-9]{14}$");
    private static ScheduledExecutorService worker;
    private static final AtomicReference<Map<String,Object>> latest=new AtomicReference<>();
    private static UUID boot;private static int ticks;
    public CompanionBridge(){}
    @SubscribeEvent public static void started(ServerStartedEvent e){
        try{
            String secret=System.getenv("CCEC_BACKEND_SECRET");
            URI base=URI.create(AuthenticationServerConfig.BACKEND.get());
            if(secret==null||secret.length()<32||base.getUserInfo()!=null||base.getQuery()!=null||base.getFragment()!=null||!"/".equals(base.getPath())&& !base.getPath().isEmpty()
                ||!("https".equals(base.getScheme())||"http".equals(base.getScheme())&&Set.of("127.0.0.1","localhost","[::1]").contains(base.getHost())))return;
            HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).followRedirects(HttpClient.Redirect.NEVER).build();
            boot=UUID.randomUUID();ticks=0;
            worker=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"RECREATED companion bridge");t.setDaemon(true);return t;});
            worker.scheduleWithFixedDelay(()->{
                var capture=latest.getAndSet(null);if(capture==null)return;
                try{
                    var request=HttpRequest.newBuilder(base.resolve("/api/internal/game/companion")).timeout(Duration.ofSeconds(5)).header("X-Game-Service-Secret",secret).header("Content-Type","application/json");
                    var json = new Gson();
                    var response=http.send(request.POST(HttpRequest.BodyPublishers.ofString(json.toJson(capture))).build(),HttpResponse.BodyHandlers.discarding());
                    // A strict older backend or a full request must not block profile and city updates.
                    if ((response.statusCode() == 400 || response.statusCode() == 413) && capture.containsKey("gazette")) {
                        var legacy = new HashMap<>(capture);
                        legacy.remove("gazette");
                        response = http.send(request.POST(HttpRequest.BodyPublishers.ofString(json.toJson(legacy))).build(),HttpResponse.BodyHandlers.discarding());
                    }
                    if(response.statusCode()!=200)System.err.println("RECREATED companion: snapshot deferred; next capture will retry.");
                }catch(Exception unavailable){if(unavailable instanceof InterruptedException)Thread.currentThread().interrupt();}
            },5,5,TimeUnit.SECONDS);
        }catch(RuntimeException optional){worker=null;}
    }
    @SubscribeEvent public static void tick(ServerTickEvent.Post e){
        if(worker==null||++ticks%600!=0)return;
        try{
            var manager=CityManager.get(e.getServer().overworld());
            var cities=manager.getCities();
            if(cities.size()>1000)return;
            long now=System.currentTimeMillis();
            var recruitment=CityRecruitment.get(e.getServer());
            recruitment.prune(manager,now);
            List<Map<String,Object>> rows=new ArrayList<>();Set<UUID> players=new HashSet<>();
            for(var c:cities){
                if(c.getMembers().size()>1000)return;
                var members=c.getMembers().stream().map(m->{players.add(m.getPlayerId());return Map.of("minecraftUuid",m.getPlayerId(),"role",m.getRole().name());}).toList();
                if(players.size()>1000)return;
                Map<String,Object> row=new HashMap<>(Map.of("id",c.getId(),"name",c.getName(),"colorRgb",c.getColorRgb() & 0xFFFFFF,"level",c.getLevel(),"plots",c.getClaimedPlotCount(),"blocks",c.getTerritoryBlockCount(),"members",members));
                var listing=recruitment.active(c,now);
                if(listing!=null)row.put("recruitment",Map.of("specialty",listing.specialty(),"expiresAt",listing.expiresAt(),"actor",listing.actor()));
                rows.add(Map.copyOf(row));
            }
            e.getServer().getPlayerList().getPlayers().forEach(p->players.add(p.getUUID()));
            if(players.size()>1000)return;
            var profiles=ProfileSavedData.get(e.getServer());
            var about=players.stream().map(id->{
                Map<String,Object> row=new HashMap<>();row.put("minecraftUuid",id);row.put("about",profiles.settings(id).about());
                var online=e.getServer().getPlayerList().getPlayer(id);
                if(online!=null)row.put("playTicks",Math.max(0,online.getStats().getValue(Stats.CUSTOM.get(Stats.PLAY_TIME))));
                // SkinRestorer can update textures after the login event. Read the
                // current online GameProfile; preserve the last Backend snapshot offline.
                String texture="";
                if(online!=null){
                    var property=online.getGameProfile().getProperties().get("textures").stream().findFirst().orElse(null);
                    texture=property==null?"":property.value();
                    row.put("skinUrl",""); // Explicit reset/default skin, not a missing offline update.
                }
                if(!texture.isEmpty()&&texture.length()<=16384)try{
                    var json=JsonParser.parseString(new String(Base64.getDecoder().decode(texture),java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
                    String url=json.getAsJsonObject("textures").getAsJsonObject("SKIN").get("url").getAsString();
                    if(url.startsWith("http://textures.minecraft.net/"))url="https://"+url.substring(7);
                    if(url.matches("https://textures\\.minecraft\\.net/texture/[0-9a-f]{32,64}"))row.put("skinUrl",url);
                }catch(RuntimeException unavailable){}
                return row;
            }).toList();
            Map<String,Object> capture = new HashMap<>(Map.of("serverId",AuthenticationServerConfig.SERVER_ID.get(),"bootId",boot,"observedAt",Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS).toString(),"cities",List.copyOf(rows),"profiles",about));
            try {
                capture.put("gazette", publicGazette(CityGazette.get(e.getServer())));
            } catch (RuntimeException | LinkageError unavailable) {
                // Missing or unreadable paper: still publish the rest of the snapshot.
            }
            latest.set(Map.copyOf(capture));
        }catch(RuntimeException optional){/* Projection must never interrupt a server tick. */}
    }

    // The guest edition has no city scope. Keep an explicit allowlist even if new kinds become public in game.
    static List<Map<String,Object>> publicGazette(CityGazette paper) {
        List<Map<String,Object>> stories = new ArrayList<>();
        for (var story : paper.edition(null)) {
            if (stories.size() == 24) break;
            if (story.time() <= 0 || !gazetteText(story.subject())) continue;
            String place = story.place(), detail = story.detail();
            switch (story.kind()) {
                case NEWCOMER -> {
                    if (!PlayerNames.usable(story.subject())) continue;
                    place = detail = "";
                }
                case FOUNDED, ALLIANCE -> {
                    if (story.kind() == CityGazette.Kind.FOUNDED && !"Игрок".equals(story.subject())
                            && !PlayerNames.usable(story.subject())) continue;
                    if (!gazetteText(place)) continue;
                    detail = "";
                }
                case ALLY -> {
                    if (!gazetteText(place) || !detail.matches("[1-9][0-9]{0,5}")) continue;
                }
                case FIRST_SERVICE -> {
                    if (!gazetteText(place) || !gazetteText(detail)) continue;
                }
                default -> { continue; }
            }
            stories.add(Map.of("kind", story.kind().name(), "subject", story.subject(),
                    "place", place, "detail", detail, "time", story.time()));
        }
        return List.copyOf(stories);
    }

    private static boolean gazetteText(String text) {
        return text.length() <= 128 && text.codePoints().anyMatch(c -> !Character.isSpaceChar(c))
                && !GAZETTE_ID.matcher(text).find()
                && text.codePoints().noneMatch(c -> c == '§' || c == '<' || c == '>' || Character.isISOControl(c)
                || Character.getType(c) == Character.FORMAT || Character.getType(c) == Character.SURROGATE);
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent e){if(worker!=null)worker.shutdownNow();worker=null;latest.set(null);}
}

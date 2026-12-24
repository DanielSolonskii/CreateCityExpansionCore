package com.example.examplemod.client.screen;

import com.example.examplemod.city.CityPlot;
import com.example.examplemod.city.CityGazette;
import com.example.examplemod.city.CityGazette.Article;
import com.example.examplemod.city.CityGazette.Story;
import com.example.examplemod.city.CityGazette.Seal;
import com.example.examplemod.network.NewsNetwork;
import com.example.examplemod.city.WarView;
import com.example.examplemod.city.WarDominance;
import com.example.examplemod.city.WarView.*;
import com.example.examplemod.client.WarClient;
import java.nio.file.*;
import java.util.*;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent;

/** Real client and renderer, fixed packets for reproducible states, no production server. */
@EventBusSubscriber(modid="createcityexpansioncore",value=Dist.CLIENT)
public final class WarVisualProbe {
    private static final UUID A=UUID.randomUUID(), B=UUID.randomUUID(), C=UUID.randomUUID(), WAR=UUID.randomUUID();
    private static final String DEFAULT="desk,declare,offer,accept,decline,withdraw,prepare,border,attack,contested,resident,paused,peace,peace_offer,peace_accept,peace_reject,peace_withdraw,surrender,rules,rules2,rules3,rules4,wars,history,triumph,settled,alliance,treasury,map-ready,map,map-contested,map-paused,map-occupied,map-politics-peace,map-politics-far,map-politics-mid,map-politics-close,map-politics-front,map-politics-battle,map-politics-guide,map-politics-victory,map-politics-calm,hud,hud-disputed";
    private static final String[] VIEWS=Optional.ofNullable(System.getProperty("ccec.qa.war.views")).filter(s->!s.isBlank()).orElse(DEFAULT).split(",");
    private static Path directory;
    private static int stage,ticks,frames,index,scale=2;
    private static long deadline;
    private static String id;
    private static String fixtureId;
    private static PolishedWorldMapScreen testAtlas;
    private static WarView view;
    private static boolean map;
    private static CityPlot center;
    private static BattleClipProbe clip;
    private static int motionStep;
    private static int wireCount;
    private static long nextShot;
    private static volatile String audioScene;
    private static final Queue<String> audioRows=new java.util.concurrent.ConcurrentLinkedQueue<>();

    /** Use actual channel starts, not requests. A muted client can validly produce a header-only log. */
    @SubscribeEvent public static void recordBattleAudio(PlaySoundSourceEvent event) {
        String context=audioScene;
        if (context==null) return;
        var sound=event.getSound();
        var key=sound.getLocation();
        if (!key.getNamespace().equals("createcityexpansioncore") || !key.getPath().startsWith("battle.")) return;
        audioRows.add(WarClient.now()+","+key+","+sound.getVolume()+","+sound.getPitch()+","+context);
    }

    private static WarView fixture(String id) {
        if(id.startsWith("state-") && !id.equals("state-raid"))return fixture("alliance");
        long now=System.currentTimeMillis();
        if (id.startsWith("map-politics-")) return PoliticsMapProbe.fixture(id,center,now);
        if(id.equals("city-war") || id.equals("state-raid")){
            boolean town=id.equals("city-war");
            var me=new Side(A,town?"Медногорск":"Медная республика",0xDC8544,6,2,true,false,
                    town?0:4,false,0,0,0,0,0,false,town,town?C:null);
            var rival=new Side(B,"Северная гавань",0x64A880,2,2,true,false,0,false,1,0,now-30000,0,0,false,true,C);
            return new WarView(center.dimension(),A,true,List.of(me,rival),List.of(),1,"view",now,List.of(),0,
                    new WarView.CityPolicy(town?A:C,"Медногорск",true,false,0,false));
        }
        Phase phase=switch (id) {
            case "desk","declare","alliance","treasury","neutralize","mobilize","small","reparations","forced","retry","recovery" -> null;
            case "offer","accept","decline","withdraw" -> Phase.OFFER;
            case "prepare" -> Phase.PREPARE;
            case "map-ready","border","ultimatum" -> Phase.READY;
            case "link","map-link","quiet","quiet-file","quiet-close","map-quiet","paused","map-paused" -> Phase.PAUSED;
            case "truce","wars","history","triumph","map-occupied","settled","campaign-final","campaign-final-peace",
                    "campaign-final-loss","campaign-final-neutral","campaign-final-pending","campaign-choose","campaign-review",
                    "campaign-border","campaign-land" -> Phase.FINISHED;
            default -> Phase.ATTACK;
        };
        boolean done=phase==Phase.FINISHED, live=phase!=null && !done, offer=phase==Phase.OFFER;
        boolean contested=id.contains("contested") || id.equals("resident");
        boolean pressing=contested || id.equals("map") || id.equals("paused");
        boolean superior=pressing || id.equals("border") || id.equals("ultimatum");
        boolean defending=id.equals("defend-bill") || id.equals("contested");
        boolean pause=phase==Phase.PAUSED;
        boolean peace=id.startsWith("peace") && !id.equals("peace_offer");
        boolean treaty=id.equals("map-occupied") || id.equals("settled") || id.equals("campaign-final-peace");
        boolean quiet=id.contains("quiet");
        boolean attacking=phase==Phase.ATTACK || pause && !quiet;
        var field=quiet?new WarView.Field("quiet",0,B,now-(id.equals("quiet-close")?8:4)*86_400_000L,id.equals("quiet-close"))
                :id.endsWith("link")?new WarView.Field("link",18_000,B,now-12000,false)
                :id.equals("alone")?new WarView.Field("alone",0,B,now-60000,false)
                :id.equals("return")?new WarView.Field("return",8_000,A,now-7000,false):WarView.Field.NONE;
        var sides=List.of(new Side(A,"Медная республика",0xDC8544,15,3,true,live),
                new Side(B,"Северный союз",0x64A880,15,pause || id.equals("alone")?0:2,true,live,
                        id.equals("small")?2:12,false,id.equals("forced")?2:id.equals("retry")?1:0,0,
                        id.equals("retry")?now+63_000_000:0,done?now+601_000_000L:0,
                        id.equals("recovery") || done && !treaty?now+255_400_000L:0),
                new Side(C,"Озёрный край",0xA588C7,9,1,false,false));
        var cells=new ArrayList<Cell>();
        var occupied=new ArrayList<Cell>();
        for (int z=-2;z<=2;z++) for (int x=-3;x<=2;x++) {
            var owner=x<0?A:B;
            boolean retained=done && (!treaty || x==0 || x==1 && z==-2);
            boolean taken=owner.equals(B) && (retained || !done && phase!=Phase.PREPARE
                    && (x==0 && z<0 || superior && x==1 && z<0 || pressing && x==0 && z==0));
            var controller=taken?A:owner;
            var kind=z==-2 && (x==0 || x==1) ? Kind.ESTATE : x<-1 || x>0 ? Kind.CITY : Kind.STATE;
            int edge=z<0 ? (superior?2:1):pressing && z==0?1:0;
            var cell=new Cell(center.offset(x,z),owner,controller,kind,!done && (x==edge || x==edge-1));
            if (done && taken) occupied.add(cell);
            if (!done && !offer) cells.add(cell);
        }
        var wars=new ArrayList<Battle>();
        if (phase!=null) {
            var log=new ArrayList<Log>();
            if (done) log.add(new Log(now-15000,treaty?"PEACE":"TRIUMPH",A,center));
            if (peace) log.add(new Log(now-5000,"PEACE_OFFER",B,null));
            if (pause) log.add(new Log(now-10000,"PAUSE",null,center));
            if (contested) log.add(new Log(now-5000,"CONTEST",pressing?A:B,center));
            if (attacking) log.add(new Log(now-113000,"TARGET",pressing?B:A,center));
            if (pressing) log.add(new Log(now-192000,"ULTIMATUM",A,null));
            if (!offer && phase!=Phase.PREPARE) {
                log.add(new Log(now-122000,"CAPTURE",A,center.offset(0,-1)));
                log.add(new Log(now-334000,"CAPTURE",A,center.offset(0,-2)));
                log.add(new Log(now-585000,"READY",null,null));
            }
            if (!offer) log.add(new Log(now-705000,"ACCEPT",B,null));
            log.add(new Log(now-900000,"DECLARE",A,null));
            boolean won=done && !treaty;
            int first=15+(done ? occupied.size():offer || phase==Phase.PREPARE ? 0:pressing?5:superior?4:2);
            var capital=center.offset(1,-1);
            var balance=!live || offer?null:new WarDominance(
                    new WarDominance.Side(A,15,center.offset(-2,0),Set.of(center.offset(-2,0)),0,0,0,false),
                    new WarDominance.Side(B,15,capital,Set.of(capital,center.offset(2,2)),first-15,
                            pressing?22:superior?20:first==15?0:6,superior?1:0,superior),pressing?A:null,pressing?192000:0);
            wars.add(new Battle(WAR,A,B,phase,13,pressing?B:A,attacking?center:null,attacking?113000:0,first-15,
                    offer?now+55600000:phase==Phase.PREPARE?now+92000:done?now-15000:0,0,
                    attacking && !id.equals("return")?2:0,contested?1:0,log,won?A:null,peace?(id.equals("peace_withdraw")?A:B):null,first,30-first,cells,
                    won?3000:0,won?1000:0,won?1100:0,id.equals("campaign-final-loss")?1800:0,null,false,false,field,balance).withQuote(
                    defending?new WarView.Quote(1100,5500,0,17000):!done && !offer?new WarView.Quote(17000,5500,11500):null,false));
            if (done) wars.add(new Battle(UUID.randomUUID(),C,A,Phase.FINISHED,11,C,null,0,1,now-97000000,0,
                    0,0,List.of(new Log(now-97000000,"PEACE",C,null)),null,null,10,14,List.of(),0,0,0,0));
        }
        boolean peaceful=id.equals("mobilize");
        var policy=new WarView.CityPolicy(C,"Медногорск",!id.equals("resident"),peaceful,peaceful?now+86_400_000:0,live);
        return new WarView(center.dimension(),peaceful || id.equals("campaign-final-neutral")?null:
                defending || id.equals("campaign-final-loss") || offer && !id.equals("withdraw")?B:A,!id.equals("resident")&&!peaceful,sides,wars,0,"view",now,occupied,
                id.equals("alliance") || id.equals("desk")?13000:0,policy);
    }
    private static void set(String name,Object value) throws Exception {
        var f=WarClient.class.getDeclaredField(name);
        f.setAccessible(true);
        f.set(null,value);
    }
    private static void mark(String message) throws Exception {
        Files.writeString(directory.resolve("war-visual.txt"),message+System.lineSeparator(),StandardOpenOption.CREATE,StandardOpenOption.APPEND);
    }
    private static void enter(int next) { stage=next; ticks=frames=0; }

    @SubscribeEvent public static void frame(RenderFrameEvent.Post event) {
        frames++;
        if (stage==5 && clip!=null) clip.frame();
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        if (stage<0 || System.getProperty("ccec.qa.war")==null) return;
        var mc=Minecraft.getInstance();
        try {
            if (directory==null) {
                directory=mc.gameDirectory.getCanonicalFile().toPath();
                if (!directory.equals(Path.of(System.getProperty("ccec.qa.war"))) || Files.exists(directory.resolve("saves/WarQA")))
                    throw new IllegalStateException("Expected a fresh isolated client");
                Files.createDirectories(directory.resolve("screenshots"));
                Files.writeString(directory.resolve("battle-audio.csv"),"server_ms,sound_id,volume,pitch,scale,scene\n");
                mark("Renderer "+org.lwjgl.opengl.GL11.glGetString(org.lwjgl.opengl.GL11.GL_RENDERER));
                deadline=Util.getMillis()+480000;
            }
            for (String line;(line=audioRows.poll())!=null;)
                Files.writeString(directory.resolve("battle-audio.csv"),line+"\n",StandardOpenOption.APPEND);
            if (Util.getMillis()>deadline) throw new IllegalStateException("Timeout "+stage+" "+id+" "+mc.screen);
            if (mc.screen instanceof DailyRewardsScreen rewards) { rewards.onClose(); return; }
            ticks++;
            switch(stage) {
                case 0 -> {
                    if (mc.screen instanceof TitleScreen title && mc.getOverlay()==null && ticks>25) {
                        mark("Local world");
                        mc.createWorldOpenFlows().createFreshLevel("WarQA",MinecraftServer.DEMO_SETTINGS,
                                WorldOptions.DEMO_OPTIONS,WorldPresets::createNormalWorldDimensions,title);
                        enter(1);
                    }
                }
                case 1 -> {
                    if (mc.player==null || mc.level==null || mc.getOverlay()!=null || ticks<30 || !mc.player.onGround()) return;
                    if (mc.screen!=null) { mc.setScreen(null); return; }
                    center=CityPlot.at(mc.level.dimension().location(),mc.player.blockPosition());
                    mark("Spawn "+center);
                    enter(2);
                }
                case 2 -> {
                    if (index==VIEWS.length) {
                        com.example.examplemod.client.WarHudFixtures.restore();
                        audioScene=null;
                        PoliticsMapProbe.restore();
                        mc.setScreen(null);
                        if (scale==3) { enter(6); return; }
                        scale++;
                        mc.options.guiScale().set(scale);
                        mc.resizeDisplay();
                        index=0;
                        enter(2); return;
                    }
                    if (ticks<3 || mc.getOverlay()!=null) return;
                    id=VIEWS[index];
                    if (InterfaceAcceptance.begin(mc,id,scale)) {
                        map=false;
                        enter(4);
                        return;
                    }
                    if (id.equals("gazette-wire")) {
                        if (scale!=2) { index++; return; }
                        if (ticks>160) throw new AssertionError("No initial server issue");
                        if (!ReleaseNewsClient.available()) return;
                        wireCount=ReleaseNewsClient.unread();
                        publishNews(mc);
                        enter(7);
                        return;
                    }
                    if (id.startsWith("hud")) {
                        mc.setScreen(null);
                        if (!com.example.examplemod.client.WarHudFixtures.position()) return;
                    } else com.example.examplemod.client.WarHudFixtures.restore();
                    if (scale!=2 && id.equals("map-politics-clip")) {
                        index++;
                        return;
                    }
                    map=id.startsWith("map");
                    // Keep the previous scene's motion preferences until the very last render.
                    PoliticsMapProbe.restore();
                    fixtureId=id.startsWith("map-politics-scout") || id.equals("map-politics-return")
                            ? "map-politics-front" : id;
                    view=fixture(id.equals("map-train-selection") ? "map" : fixtureId);
                    set("dimension",view.dimension()); set("data",view);
                    set("changing",false); set("refresh",Long.MAX_VALUE); set("timeout",0L);
                    set("received",Util.getMillis());
                    audioScene=scale+","+id;
                    com.example.examplemod.client.WarHud.clear();
                    if (id.equals("gazette-hub") || id.equals("gazette-feed")) {
                        long stamp=System.currentTimeMillis();
                        var issue=new NewsNetwork.Issue(2,List.of(
                                new Article(5,new Story(CityGazette.Kind.MANIFESTO,"Медная республика","Северная гавань",
                                        "Требуем вернуть груз, задержанный на станции Литейная. Оставляем время для переговоров.",stamp),
                                        new Seal(WAR,"Alex",true,false)),
                                new Article(4,new Story(CityGazette.Kind.FIRST_SERVICE,"Приморская","Литейск","Северная гавань",stamp-720000),null),
                                new Article(3,new Story(CityGazette.Kind.ANNOUNCE,"Sam","Литейск","Сегодня открываем речной порт у старого моста.",stamp-920000),null),
                                new Article(2,new Story(CityGazette.Kind.MANIFESTO,"Речной край","Северный союз","",stamp-86400000),
                                        new Seal(C,"Sam",false,true)),
                                new Article(1,new Story(CityGazette.Kind.FOUNDED,"Alex","Медногорск","",stamp-172800000),null)));
                        ReleaseNewsClient.receive(issue);
                        if(id.equals("gazette-hub")) CommunityDashboard.open(null);
                        else mc.setScreen(new CommunityNewsScreen(null,issue,ReleaseNews.load(),false));
                        enter(4);
                        return;
                    }
                    if (id.equals("offer")) {
                        ReleaseNewsClient.receive(new NewsNetwork.Issue(0,List.of(
                                new Article(1,new Story(CityGazette.Kind.MANIFESTO,view.side(A).name(),view.side(B).name(),
                                        "Откройте торговый путь через перевал. Мы готовы к переговорам.",System.currentTimeMillis()),
                                        new Seal(WAR,"Alex",view.mine().reparations(),false)))));
                    }
                    if (id.equals("declare")) {
                        WarDeskProbe.open(id,view);
                        var slot=WarScreen.class.getDeclaredField("address");
                        slot.setAccessible(true);
                        var input=(net.minecraft.client.gui.components.EditBox)slot.get(mc.screen);
                        if(input==null) throw new AssertionError("Missing declaration field");
                        input.setFocused(true);
                        for(char ch:"Откройте торговый путь через перевал.".toCharArray())
                            if(!mc.screen.charTyped(ch,0)) throw new AssertionError("Cannot type declaration");
                        input.setFocused(false);
                        enter(4);
                        return;
                    }
                    if(id.equals("release-news")){
                        mc.setScreen(new ReleaseNewsScreen(ReleaseNews.load(),()->{}));
                        enter(4);
                        return;
                    }
                    if(id.equals("city-war") || id.equals("state-raid")){
                        mc.setScreen(new WarScreen(null,B));
                        enter(4);
                        return;
                    }
                    if(id.equals("hud-finale")) {
                        mc.setScreen(null);
                        WarCeremony.accept(new com.example.examplemod.network.CampaignNetwork.Bulletin(
                                new UUID(scale,11),com.example.examplemod.city.WarEpilogue.Tone.VICTORY,
                                "Медная республика","Северный союз",0,true,3));
                        enter(4);
                        return;
                    }
                    if(id.startsWith("gazette")) {
                        WarChronicleScenes.open(id);
                        enter(4);
                        return;
                    }
                    if(id.startsWith("campaign-")) {
                        CampaignScreens.open(id,view,center);
                        enter(4);
                        return;
                    }
                    if (id.startsWith("hud")) {
                        mc.setScreen(null);
                        com.example.examplemod.client.map.MinimapClient.settings().enabled=id.startsWith("hud-map-");
                        com.example.examplemod.client.WarHudFixtures.preview(id.replace("hud-map-","hud-"));
                        enter(4);
                        return;
                    }
                    if (map) WarMapProbe.open(fixtureId,view);
                    else WarDeskProbe.open(id.equals("contested-clip")?"contested":id,view);
                    enter(3);
                }
                case 3 -> {
                    if (ticks<(map?15:8) || frames<4 || mc.getOverlay()!=null) return;
                    if (map) {
                        if (!WarMapProbe.ready(fixtureId,view)) {
                            if (ticks>220) throw new AssertionError("Atlas not ready: "+id);
                            return;
                        }
                        testAtlas=(PolishedWorldMapScreen)mc.screen;
                    } else WarDeskProbe.ready(id.equals("contested-clip")?"contested":id,view);
                    if (id.equals("map-politics-victory")) {
                        // Finish a real front update after loading the terrain, keeping the clock continuous.
                        view=PoliticsMapProbe.captured(view,WarClient.now());
                        set("received",Util.getMillis());
                        set("data",view);
                    }
                    enter(4);
                }
                case 4 -> {
                    if (id.equals("map-train-selection")
                            && !com.example.examplemod.client.logistics.TrainSelectionAcceptance.step(testAtlas,ticks)) return;
                    if (id.equals("map-politics-return") && !ChronicleAcceptance.step(testAtlas,ticks)) return;
                    if (mc.getOverlay()!=null) return;
                    if (!InterfaceAcceptance.ready(mc,ticks)) return;
                    // Send the simulated report after loading the terrain, like a live server.
                    if(id.startsWith("map-politics-scout") && (ticks==1 || ticks%10==0)) {
                        var b=view.mine();
                        var fog=id.endsWith("fog");
                        var intel=fog?com.example.examplemod.city.WarIntel.NONE:
                                new com.example.examplemod.city.WarIntel(2,2,6,id.endsWith("old")?16:0,6,3,7,5);
                        var s=new com.example.examplemod.network.WarSignal(b.id(),b.phase(),true,
                                view.side(b.a()).name(),view.side(b.b()).name(),b.target(),
                                new net.minecraft.core.BlockPos(center.centerX(),70,center.centerZ()),"",
                                b.attackers(),1,113,0,"fight",-1,0,"",intel);
                        com.example.examplemod.client.WarHud.accept(s);
                    }
                    // This scene lasts longer than a server heartbeat on slow renderers.
                    if(id.equals("hud-map-scout") && ticks%20==0)
                        com.example.examplemod.client.WarHudFixtures.preview("hud-scout");
                    if(id.startsWith("gazette") && ticks<15)return;
                    if(id.startsWith("campaign-") && !(mc.screen instanceof WarCampaignScreen))
                        throw new AssertionError("Campaign screen lost "+id);
                    if (id.equals("map-politics-calm") && ticks<70) return;
                    if (id.startsWith("campaign-final") && ticks<20) return;
                    if(id.equals("hud-finale")){
                        var timer=WarCeremony.class.getDeclaredField("start");
                        timer.setAccessible(true);
                        long since=timer.getLong(null);
                        if(since==0 || Util.getMillis()-since<2550)return;
                        if(Util.getMillis()-since>=6000)throw new AssertionError("Missed medal animation");
                    }
                    if (id.equals("map-politics-victory")) {
                        if (WarClient.now()-view.updated()<600 || frames<3) return;
                        if (view.mine().target()!=null || !view.mine().log().getFirst().kind().equals("CAPTURE"))
                            throw new AssertionError("Capture did not complete");
                    } else if (ticks<(id.startsWith("hud-map-")?65:map?14:6) || frames<6) return;
                    if(id.startsWith("map-politics-scout")) {
                        var report=com.example.examplemod.client.WarIntelClient.get(view,view.mine());
                        boolean fresh=report.seen() && report.age()<com.example.examplemod.city.WarIntel.FRESH;
                        if(report.empty()!=id.endsWith("fog") || fresh!=id.equals("map-politics-scout"))
                            throw new AssertionError("Unexpected map intel "+id+" "+report);
                    }
                    if(id.equals("hud-map-scout") && com.example.examplemod.client.WarIntelClient.estimate(
                            com.example.examplemod.client.WarHud.intelligence(com.example.examplemod.client.WarHud.current())).equals("?"))
                        throw new AssertionError("Scout HUD lost the live estimate");
                    if (id.equals("map-politics-battle")) {
                        long phase=Math.floorMod(WarClient.now(),3000L);
                        if (phase<55 || phase>325) return;
                    }
                    if (scale==2 && id.equals("contested-clip") && motionStep<48) {
                        if (Util.getMillis()<nextShot) return;
                        var folder=directory.resolve("motion");
                        if (motionStep==0) Files.createDirectories(folder);
                        try (var pixels=Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                            pixels.writeToFile(folder.resolve("frame-"+motionStep+".png"));
                        }
                        motionStep++;
                        nextShot=Util.getMillis()+55;
                        return;
                    }
                    if (id.equals("map-politics-clip")) {
                        long phase=Math.floorMod(WarClient.now(),3000L);
                        if (phase>150 && phase<2850) return;
                        clip=new BattleClipProbe(directory,view);
                        enter(5);
                        return;
                    }
                    if (mc.screen==null && !id.startsWith("hud")) throw new AssertionError("Closed screen "+id);
                    String image=scale+"-"+id;
                    try (var pixels=Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                        pixels.writeToFile(directory.resolve("screenshots/"+image+".png"));
                    }
                    mark(image+" "+(mc.screen==null ? "HUD" : mc.screen.getClass().getSimpleName())+" "
                            +mc.getWindow().getGuiScaledWidth()+"x"+mc.getWindow().getGuiScaledHeight());
                    InterfaceAcceptance.finish(mc,scale);
                    testAtlas=null;
                    if(id.equals("hud-finale")) WarCeremony.read(new UUID(scale,11));
                    if(id.startsWith("campaign-final")) CampaignScreens.verify((WarCampaignScreen)mc.screen,id);
                    index++;
                    enter(2);
                }
                case 5 -> {
                    var update=clip.advance();
                    if (update!=view) {
                        view=update;
                        set("received",Util.getMillis());
                        set("data",view);
                    }
                    if (!clip.finished()) return;
                    mark("Clip "+clip.count()+" frames in clip/times.csv");
                    clip.close();
                    clip=null;
                    index++;
                    enter(2);
                }
                case 6 -> {
                    if (ticks>35) { mark("PASS"); stage=-1; mc.stop(); }
                }
                case 7 -> {
                    if (ticks>160) throw new AssertionError("Server publication did not reach the badge");
                    if (ReleaseNewsClient.unread()<=wireCount) return;
                    if (mc.screen instanceof CommunityNewsScreen) throw new AssertionError("Mid-session pop-up");
                    CommunityDashboard.open(null);
                    enter(8);
                }
                case 8 -> {
                    if (frames<4 || ticks<8) return;
                    var home=SocialHubScreen.active(CommunityDashboard.class);
                    var tab=home.layout.screen(home.layout.tab(2,3));
                    mc.screen.mouseClicked(tab.x()+tab.width()/2,tab.y()+tab.height()/2,0);
                    if (!(mc.screen instanceof CommunityNewsScreen)) throw new AssertionError("Dashboard newspaper link");
                    wireCount=ReleaseNewsClient.unread();
                    publishNews(mc);
                    enter(9);
                }
                case 9 -> {
                    if (ticks>160) throw new AssertionError("No delivery during reading");
                    if (frames<4 || ReleaseNewsClient.unread()<=wireCount) return;
                    mc.screen.onClose();
                    if (SocialHubScreen.active(CommunityDashboard.class)==null || ReleaseNewsClient.unread()!=1)
                        throw new AssertionError("Returning to the hub lost the late publication");
                    enter(10);
                }
                case 10 -> {
                    if (ticks==10) publishNews(mc);
                    if (ticks>160) throw new AssertionError("No issue after sending the receipt");
                    if (ticks<11 || ReleaseNewsClient.unread()<2) return;
                    if (ReleaseNewsClient.unread()!=2) throw new AssertionError("Server did not retain the receipt");
                    mark("PASS: live news delivery, dashboard click, late article and server receipt");
                    mc.setScreen(null);
                    index++;
                    enter(2);
                }
            }
        } catch (Throwable problem) {
            if (clip!=null) { clip.close(); clip=null; }
            try { PoliticsMapProbe.restore(); } catch (Exception e) { problem.addSuppressed(e); }
            try { mark("FAIL "+stage+" "+id+" "+problem); } catch(Exception ignored) {}
            problem.printStackTrace();
            stage=-1;
            mc.stop();
        }
    }

    private static void publishNews(Minecraft mc) {
        var server=mc.getSingleplayerServer();
        server.execute(()->CityGazette.get(server).newcomer(UUID.randomUUID(),"Reporter",System.currentTimeMillis()));
    }
}
